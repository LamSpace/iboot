/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.iboot.ai.application.service.skill;

import com.iboot.ai.domain.skill.SkillDefinition;
import com.iboot.ai.domain.skill.SkillIds;
import com.iboot.ai.domain.skill.SkillSnapshot;
import com.iboot.ai.domain.skill.SkillStatus;
import com.iboot.ai.domain.skill.SkillVisibility;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.persistence.AiSkillRepository;
import com.iboot.ai.infrastructure.skill.BuiltinSkillCatalog;
import com.iboot.ai.interfaces.dto.SkillRequest;
import io.agentscope.core.skill.util.MarkdownSkillParser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 技能库应用服务。
 *
 * <p>集中实现技能的生命周期、四眼原则、内容校验与运行期解析。状态变更一律通过仓储的
 * 条件更新完成，受影响行数为 0 时转换为 409，避免并发审核或发布互相覆盖。
 * 技能只用于拼接系统提示词，不注册工具、不执行代码。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Service
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = "enabled", havingValue = "true")
public class SkillApplicationService {

    private static final int MAX_NAME_LENGTH = 64;

    private static final int MAX_DESCRIPTION_LENGTH = 512;

    private static final int MAX_COMMENT_LENGTH = 500;

    private final AiSkillRepository repository;

    private final BuiltinSkillCatalog builtins;

    private final SkillPromptRenderer renderer;

    private final AiProperties properties;

    /**
     * 创建服务。
     *
     * @param repository 技能仓储
     * @param builtins   内置技能目录
     * @param renderer   技能提示词渲染器
     * @param properties AI 配置
     */
    public SkillApplicationService(AiSkillRepository repository, BuiltinSkillCatalog builtins,
                                   SkillPromptRenderer renderer, AiProperties properties) {
        this.repository = repository;
        this.builtins = builtins;
        this.renderer = renderer;
        this.properties = properties;
    }

    /**
     * 查询运行可用技能：内置技能、已发布全局技能与本人私有技能。
     *
     * @param userId 调用者用户 ID
     * @return 可用技能
     */
    public List<SkillDefinition> available(long userId) {
        List<SkillDefinition> all = new ArrayList<>(builtins.list());
        all.addAll(repository.findAvailable(userId));
        return List.copyOf(all);
    }

    /**
     * 查询本人创建的技能。
     *
     * @param ownerId 所有者用户 ID
     * @return 本人技能
     */
    public List<SkillDefinition> mine(long ownerId) {
        return repository.findByOwner(ownerId);
    }

    /**
     * 查询待审核队列。
     *
     * @return 待审核技能
     */
    public List<SkillDefinition> pending() {
        return repository.findByStatus(SkillStatus.PENDING);
    }

    /**
     * 查询全部用户技能。
     *
     * @return 全部用户技能
     */
    public List<SkillDefinition> all() {
        return repository.findAll();
    }

    /**
     * 查询单个技能。
     *
     * @param id        技能 ID
     * @param userId    调用者用户 ID
     * @param canManage 是否具备管理权限
     * @return 技能定义
     * @throws SkillNotFoundException 不存在或私有技能不属于调用者时抛出
     */
    public SkillDefinition get(long id, long userId, boolean canManage) {
        SkillDefinition skill = find(id);
        if (skill.isPrivate() && !skill.ownerId().equals(userId) && !canManage) {
            throw new SkillNotFoundException("技能不存在");
        }
        return skill;
    }

    /**
     * 创建技能。
     *
     * <p>私有技能创建即为已发布，仅所有者可用；全局技能从草稿开始，必须经过审核与发布。
     *
     * @param request 创建请求
     * @param ownerId 所有者用户 ID
     * @return 创建后的技能
     * @throws SkillLimitExceededException 私有技能数量超限时抛出
     * @throws SkillInvalidContentException 内容不合法时抛出
     */
    public SkillDefinition create(SkillRequest request, long ownerId) {
        ParsedSkill parsed = parseContent(request.content());
        SkillStatus status = SkillStatus.DRAFT;
        if (request.visibility() == SkillVisibility.PRIVATE) {
            if (repository.countPrivate(ownerId) >= properties.getSkill().getPrivateLimit()) {
                throw new SkillLimitExceededException("私有技能数量已达上限");
            }
            status = SkillStatus.PUBLISHED;
        }
        long id = repository.insert(request.content(), parsed.name(), parsed.description(),
                request.visibility(), ownerId, status);
        return find(id);
    }

    /**
     * 编辑技能内容。
     *
     * <p>只有所有者可以编辑。全局技能编辑后回到待审核并立即退出他人的可用技能集；
     * 私有技能编辑后仍为已发布；已下架技能不允许编辑。
     *
     * @param id       技能 ID
     * @param request  编辑请求
     * @param callerId 调用者用户 ID
     * @return 编辑后的技能
     * @throws SkillNotFoundException     技能不存在时抛出
     * @throws SkillAccessDeniedException 非所有者调用时抛出
     * @throws SkillConflictException     状态不允许编辑或并发冲突时抛出
     * @throws SkillInvalidContentException 内容不合法时抛出
     */
    public SkillDefinition update(long id, SkillRequest request, long callerId) {
        SkillDefinition current = find(id);
        if (!current.ownerId().equals(callerId)) {
            throw new SkillAccessDeniedException("只能修改自己的技能");
        }
        if (current.status() == SkillStatus.SUSPENDED) {
            throw new SkillConflictException("已下架技能不能编辑");
        }
        ParsedSkill parsed = parseContent(request.content());
        SkillStatus newStatus = current.isPrivate()
                ? SkillStatus.PUBLISHED
                : current.status().afterOwnerEdit();
        int affected = repository.updateContent(id, callerId, current.status(), newStatus,
                request.content(), parsed.name(), parsed.description());
        if (affected == 0) {
            throw new SkillConflictException("技能状态已变化，请刷新后重试");
        }
        return find(id);
    }

    /**
     * 删除技能。
     *
     * <p>所有者可删除自己的技能；具备管理权限的用户可删除任意用户技能。已下架技能只有
     * 管理权限可以删除。
     *
     * @param id        技能 ID
     * @param callerId  调用者用户 ID
     * @param canManage 是否具备管理权限
     * @throws SkillNotFoundException     技能不存在时抛出
     * @throws SkillAccessDeniedException 无权删除时抛出
     * @throws SkillConflictException     已下架但无管理权限时抛出
     */
    public void delete(long id, long callerId, boolean canManage) {
        SkillDefinition current = find(id);
        boolean owner = current.ownerId().equals(callerId);
        if (!owner && !canManage) {
            throw new SkillAccessDeniedException("只能删除自己的技能");
        }
        if (current.status() == SkillStatus.SUSPENDED && !canManage) {
            throw new SkillConflictException("已下架技能仅管理权限可删除");
        }
        if (repository.softDelete(id) == 0) {
            throw new SkillNotFoundException("技能不存在");
        }
    }

    /**
     * 提交全局技能审核。
     *
     * <p>提交前确认存在除提交者外的审核人；不存在时拒绝提交，四眼原则不降级。
     *
     * @param id       技能 ID
     * @param callerId 调用者用户 ID
     * @return 提交后的技能
     * @throws SkillNotFoundException             技能不存在时抛出
     * @throws SkillAccessDeniedException         非所有者调用时抛出
     * @throws SkillConflictException             私有技能或状态不允许提交时抛出
     * @throws SkillReviewerUnavailableException  没有其他审核人时抛出
     */
    public SkillDefinition submit(long id, long callerId) {
        SkillDefinition current = find(id);
        if (!current.ownerId().equals(callerId)) {
            throw new SkillAccessDeniedException("只能提交自己的技能");
        }
        if (!current.isGlobal()) {
            throw new SkillConflictException("私有技能无需提交审核");
        }
        if (!current.status().canSubmit()) {
            throw new SkillConflictException("当前状态不能提交审核");
        }
        if (!hasOtherReviewer(callerId)) {
            throw new SkillReviewerUnavailableException("需要至少一名其他审核人");
        }
        if (repository.markPending(id, current.status()) == 0) {
            throw new SkillConflictException("技能状态已变化，请刷新后重试");
        }
        return find(id);
    }

    /**
     * 审核技能。
     *
     * @param id         技能 ID
     * @param reviewerId 审核人用户 ID
     * @param approve    是否通过
     * @param comment    审核结论
     * @return 审核后的技能
     * @throws SkillNotFoundException       技能不存在时抛出
     * @throws SkillSelfReviewException     审核自己的技能时抛出
     * @throws SkillConflictException       状态不允许审核或并发冲突时抛出
     */
    public SkillDefinition review(long id, long reviewerId, boolean approve, String comment) {
        SkillDefinition current = find(id);
        if (current.ownerId().equals(reviewerId)) {
            throw new SkillSelfReviewException("不能审核自己提交的技能");
        }
        SkillStatus target = approve ? SkillStatus.APPROVED : SkillStatus.REJECTED;
        if (!current.status().canTransitionTo(target)) {
            throw new SkillConflictException("当前状态不能审核");
        }
        if (repository.markReviewed(id, current.status(), target, reviewerId, truncate(comment)) == 0) {
            throw new SkillConflictException("技能状态已变化，请刷新后重试");
        }
        return find(id);
    }

    /**
     * 发布已审核技能。
     *
     * @param id          技能 ID
     * @param publisherId 发布人用户 ID
     * @return 发布后的技能
     * @throws SkillNotFoundException 技能不存在时抛出
     * @throws SkillConflictException 状态不允许发布或并发冲突时抛出
     */
    public SkillDefinition publish(long id, long publisherId) {
        SkillDefinition current = find(id);
        if (!current.status().canTransitionTo(SkillStatus.PUBLISHED)) {
            throw new SkillConflictException("当前状态不能发布");
        }
        if (repository.markPublished(id, current.status(), publisherId) == 0) {
            throw new SkillConflictException("技能状态已变化，请刷新后重试");
        }
        return find(id);
    }

    /**
     * 下架技能。
     *
     * @param id      技能 ID
     * @param adminId 操作人用户 ID
     * @return 下架后的技能
     * @throws SkillNotFoundException 技能不存在时抛出
     * @throws SkillConflictException 状态不允许下架或并发冲突时抛出
     */
    public SkillDefinition suspend(long id, long adminId) {
        SkillDefinition current = find(id);
        if (!current.isGlobal()) {
            throw new SkillConflictException("私有技能不支持下架");
        }
        if (!current.status().canTransitionTo(SkillStatus.SUSPENDED)) {
            throw new SkillConflictException("当前状态不能下架");
        }
        if (repository.markSuspended(id, current.status(), adminId) == 0) {
            throw new SkillConflictException("技能状态已变化，请刷新后重试");
        }
        return find(id);
    }

    /**
     * 恢复已下架技能。
     *
     * @param id      技能 ID
     * @param adminId 操作人用户 ID
     * @return 恢复后的技能
     * @throws SkillNotFoundException 技能不存在时抛出
     * @throws SkillConflictException 状态不允许恢复或并发冲突时抛出
     */
    public SkillDefinition restore(long id, long adminId) {
        SkillDefinition current = find(id);
        if (!current.isGlobal()) {
            throw new SkillConflictException("私有技能不支持恢复");
        }
        if (!current.status().canTransitionTo(SkillStatus.PUBLISHED)) {
            throw new SkillConflictException("当前状态不能恢复");
        }
        if (repository.restore(id, current.status()) == 0) {
            throw new SkillConflictException("技能状态已变化，请刷新后重试");
        }
        return find(id);
    }

    /**
     * 判断除指定用户外是否存在具备审核权限的用户。
     *
     * @param ownerId 提交者用户 ID
     * @return 存在其他审核人时返回 {@code true}
     */
    public boolean hasOtherReviewer(long ownerId) {
        return repository.countOtherReviewers(ownerId) > 0;
    }

    /**
     * 解析并固定本次运行使用的技能快照。
     *
     * <p>只接受内置技能、已发布全局技能与调用者自己的私有技能；任一不可用即拒绝，
     * 由调用方在写入运行记录前中止。重复标识按首次出现去重，顺序保持不变。
     *
     * @param skillIds 技能标识列表，可为空
     * @param userId   调用者用户 ID
     * @return 技能快照
     * @throws SkillUnavailableException   选中不可用技能时抛出
     * @throws SkillPromptTooLongException 技能正文总长度超限时抛出
     */
    public List<SkillSnapshot> resolveForRun(List<String> skillIds, long userId) {
        if (skillIds == null || skillIds.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<String> distinct = new LinkedHashSet<>();
        for (String skillId : skillIds) {
            if (skillId == null || skillId.isBlank()) {
                throw new SkillUnavailableException("技能标识不能为空");
            }
            distinct.add(skillId.trim());
        }
        List<SkillSnapshot> snapshots = new ArrayList<>(distinct.size());
        for (String skillId : distinct) {
            snapshots.add(resolveOne(skillId, userId).toSnapshot());
        }
        renderer.render("", snapshots, properties.getSkill().getMaxPromptChars());
        return List.copyOf(snapshots);
    }

    private SkillDefinition resolveOne(String skillId, long userId) {
        if (SkillIds.isBuiltin(skillId)) {
            return builtins.find(skillId)
                    .orElseThrow(() -> new SkillUnavailableException("技能不可用：" + skillId));
        }
        if (SkillIds.isGlobal(skillId)) {
            long id = parseId(skillId.substring(SkillIds.GLOBAL_PREFIX.length()));
            SkillDefinition skill = repository.findById(id)
                    .orElseThrow(() -> new SkillUnavailableException("技能不可用：" + skillId));
            if (!skill.isGlobal() || skill.status() != SkillStatus.PUBLISHED) {
                throw new SkillUnavailableException("技能不可用：" + skillId);
            }
            return skill;
        }
        if (SkillIds.isPrivate(skillId)) {
            String[] parts = skillId.substring(SkillIds.USER_PREFIX.length()).split("\\.");
            if (parts.length != 2) {
                throw new SkillUnavailableException("技能不可用：" + skillId);
            }
            long ownerId = parseId(parts[0]);
            long id = parseId(parts[1]);
            if (ownerId != userId) {
                throw new SkillUnavailableException("技能不可用：" + skillId);
            }
            SkillDefinition skill = repository.findById(id)
                    .orElseThrow(() -> new SkillUnavailableException("技能不可用：" + skillId));
            if (!skill.isPrivate() || !skill.ownerId().equals(userId)
                    || skill.status() != SkillStatus.PUBLISHED) {
                throw new SkillUnavailableException("技能不可用：" + skillId);
            }
            return skill;
        }
        throw new SkillUnavailableException("技能不可用：" + skillId);
    }

    private long parseId(String raw) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new SkillUnavailableException("技能标识不合法");
        }
    }

    private SkillDefinition find(long id) {
        return repository.findById(id).orElseThrow(() -> new SkillNotFoundException("技能不存在"));
    }

    private ParsedSkill parseContent(String content) {
        if (content == null || content.isBlank()) {
            throw new SkillInvalidContentException("技能内容不能为空");
        }
        if (content.indexOf('\0') >= 0) {
            throw new SkillInvalidContentException("技能内容必须是纯文本");
        }
        int bytes = content.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > properties.getSkill().getMaxContentBytes()) {
            throw new SkillInvalidContentException("技能内容超过大小上限");
        }
        MarkdownSkillParser.ParsedMarkdown parsed;
        try {
            parsed = MarkdownSkillParser.parse(content);
        } catch (RuntimeException e) {
            throw new SkillInvalidContentException("技能内容解析失败");
        }
        if (!parsed.hasFrontmatter()) {
            throw new SkillInvalidContentException("技能缺少 frontmatter");
        }
        Map<String, Object> metadata = parsed.getMetadata();
        String name = text(metadata.get("name"));
        String description = text(metadata.get("description"));
        if (name == null || description == null) {
            throw new SkillInvalidContentException("frontmatter 必须包含 name 与 description");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new SkillInvalidContentException("技能名称过长");
        }
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw new SkillInvalidContentException("技能描述过长");
        }
        return new ParsedSkill(name, description);
    }

    private String text(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private String truncate(String comment) {
        if (comment == null) {
            return null;
        }
        return comment.length() > MAX_COMMENT_LENGTH ? comment.substring(0, MAX_COMMENT_LENGTH) : comment;
    }

    /**
     * 解析后的技能元数据。
     *
     * @param name        技能名称
     * @param description 技能描述
     */
    private record ParsedSkill(String name, String description) {
    }
}
