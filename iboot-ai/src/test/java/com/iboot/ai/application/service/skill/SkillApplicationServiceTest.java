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
import com.iboot.ai.domain.skill.SkillSnapshot;
import com.iboot.ai.domain.skill.SkillStatus;
import com.iboot.ai.domain.skill.SkillVisibility;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.persistence.AiSkillRepository;
import com.iboot.ai.infrastructure.skill.BuiltinSkillCatalog;
import com.iboot.ai.interfaces.dto.SkillRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SkillApplicationService} 的单元测试。
 *
 * <p>覆盖状态机、四眼原则、内容与配额校验，以及运行期技能解析。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class SkillApplicationServiceTest {

    private static final String CONTENT = """
            ---
            name: ops
            description: 运维技能
            ---
            正文
            """;

    private AiSkillRepository repository;

    private AiProperties properties;

    private SkillApplicationService service;

    @BeforeEach
    void setUp() {
        repository = mock(AiSkillRepository.class);
        properties = new AiProperties();
        properties.getSkill().setPrivateLimit(2);
        properties.getSkill().setMaxContentBytes(10_000);
        properties.getSkill().setMaxPromptChars(10_000);
        service = new SkillApplicationService(repository, new BuiltinSkillCatalog(),
                new SkillPromptRenderer(), properties);
    }

    /**
     * 私有技能创建即发布，仅所有者可用。
     */
    @Test
    void createsPrivateSkillAsPublished() {
        SkillDefinition created = definition(10L, SkillVisibility.PRIVATE, 1L, SkillStatus.PUBLISHED);
        when(repository.countPrivate(1L)).thenReturn(0);
        when(repository.insert(eq(CONTENT), eq("ops"), eq("运维技能"), eq(SkillVisibility.PRIVATE),
                eq(1L), eq(SkillStatus.PUBLISHED))).thenReturn(10L);
        when(repository.findById(10L)).thenReturn(Optional.of(created));

        SkillDefinition result = service.create(new SkillRequest(CONTENT, SkillVisibility.PRIVATE), 1L);

        assertThat(result.status()).isEqualTo(SkillStatus.PUBLISHED);
        assertThat(result.skillId()).isEqualTo("user.1.10");
    }

    /**
     * 全局技能从草稿开始。
     */
    @Test
    void createsGlobalSkillAsDraft() {
        SkillDefinition created = definition(11L, SkillVisibility.GLOBAL, 1L, SkillStatus.DRAFT);
        when(repository.insert(eq(CONTENT), eq("ops"), eq("运维技能"), eq(SkillVisibility.GLOBAL),
                eq(1L), eq(SkillStatus.DRAFT))).thenReturn(11L);
        when(repository.findById(11L)).thenReturn(Optional.of(created));

        SkillDefinition result = service.create(new SkillRequest(CONTENT, SkillVisibility.GLOBAL), 1L);

        assertThat(result.status()).isEqualTo(SkillStatus.DRAFT);
        assertThat(result.skillId()).isEqualTo("global.11");
    }

    /**
     * 私有技能数量达到上限后拒绝创建。
     */
    @Test
    void rejectsWhenPrivateLimitReached() {
        when(repository.countPrivate(1L)).thenReturn(2);

        assertThatThrownBy(() -> service.create(new SkillRequest(CONTENT, SkillVisibility.PRIVATE), 1L))
                .isInstanceOf(SkillLimitExceededException.class);
        verify(repository, never()).insert(anyString(), anyString(), anyString(), any(), anyLong(), any());
    }

    /**
     * 缺少 frontmatter、包含二进制内容或超过大小上限都被拒绝。
     */
    @Test
    void rejectsInvalidContent() {
        assertThatThrownBy(() -> service.create(new SkillRequest("没有 frontmatter", SkillVisibility.PRIVATE), 1L))
                .isInstanceOf(SkillInvalidContentException.class);

        assertThatThrownBy(() -> service.create(new SkillRequest(CONTENT + "\0", SkillVisibility.PRIVATE), 1L))
                .isInstanceOf(SkillInvalidContentException.class);

        properties.getSkill().setMaxContentBytes(5);
        assertThatThrownBy(() -> service.create(new SkillRequest(CONTENT, SkillVisibility.PRIVATE), 1L))
                .isInstanceOf(SkillInvalidContentException.class);
    }

    /**
     * 已发布全局技能被所有者编辑后回到待审核。
     */
    @Test
    void ownerEditReturnsPublishedGlobalToPending() {
        SkillDefinition published = definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.PUBLISHED);
        SkillDefinition pending = definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.PENDING);
        when(repository.findById(10L)).thenReturn(Optional.of(published), Optional.of(pending));
        when(repository.updateContent(eq(10L), eq(1L), eq(SkillStatus.PUBLISHED), eq(SkillStatus.PENDING),
                eq(CONTENT), eq("ops"), eq("运维技能"))).thenReturn(1);

        SkillDefinition result = service.update(10L, new SkillRequest(CONTENT, SkillVisibility.GLOBAL), 1L);

        assertThat(result.status()).isEqualTo(SkillStatus.PENDING);
    }

    /**
     * 非所有者不能编辑。
     */
    @Test
    void rejectsEditByNonOwner() {
        when(repository.findById(10L))
                .thenReturn(Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.DRAFT)));

        assertThatThrownBy(() -> service.update(10L, new SkillRequest(CONTENT, SkillVisibility.GLOBAL), 2L))
                .isInstanceOf(SkillAccessDeniedException.class);
    }

    /**
     * 没有其他审核人时拒绝提交全局技能。
     */
    @Test
    void rejectsSubmitWithoutOtherReviewer() {
        when(repository.findById(10L))
                .thenReturn(Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.DRAFT)));
        when(repository.countOtherReviewers(1L)).thenReturn(0);

        assertThatThrownBy(() -> service.submit(10L, 1L))
                .isInstanceOf(SkillReviewerUnavailableException.class);
    }

    /**
     * 存在其他审核人时提交进入待审核。
     */
    @Test
    void submitsWhenReviewerExists() {
        when(repository.findById(10L)).thenReturn(
                Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.DRAFT)),
                Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.PENDING)));
        when(repository.countOtherReviewers(1L)).thenReturn(1);
        when(repository.markPending(10L, SkillStatus.DRAFT)).thenReturn(1);

        assertThat(service.submit(10L, 1L).status()).isEqualTo(SkillStatus.PENDING);
    }

    /**
     * 自审被拒绝且不写入审核字段。
     */
    @Test
    void rejectsSelfReview() {
        when(repository.findById(10L))
                .thenReturn(Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.PENDING)));

        assertThatThrownBy(() -> service.review(10L, 1L, true, "ok"))
                .isInstanceOf(SkillSelfReviewException.class);
        verify(repository, never()).markReviewed(anyLong(), any(), any(), anyLong(), any());
    }

    /**
     * 第二账号审核通过进入 APPROVED。
     */
    @Test
    void reviewsAsSecondAccount() {
        when(repository.findById(10L)).thenReturn(
                Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.PENDING)),
                Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.APPROVED)));
        when(repository.markReviewed(10L, SkillStatus.PENDING, SkillStatus.APPROVED, 2L, "ok")).thenReturn(1);

        assertThat(service.review(10L, 2L, true, "ok").status()).isEqualTo(SkillStatus.APPROVED);
    }

    /**
     * 未经审核的技能不能直接发布。
     */
    @Test
    void rejectsPublishBeforeApproval() {
        when(repository.findById(10L))
                .thenReturn(Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.DRAFT)));

        assertThatThrownBy(() -> service.publish(10L, 2L)).isInstanceOf(SkillConflictException.class);
    }

    /**
     * 已下架技能只有管理权限可删除。
     */
    @Test
    void suspendedSkillCanOnlyBeDeletedByManage() {
        when(repository.findById(10L))
                .thenReturn(Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.SUSPENDED)));

        assertThatThrownBy(() -> service.delete(10L, 1L, false))
                .isInstanceOf(SkillConflictException.class);
        when(repository.softDelete(10L)).thenReturn(1);

        service.delete(10L, 1L, true);

        verify(repository).softDelete(10L);
    }

    /**
     * 私有技能不支持管理端下架。
     */
    @Test
    void rejectsSuspendingPrivateSkill() {
        when(repository.findById(11L))
                .thenReturn(Optional.of(definition(11L, SkillVisibility.PRIVATE, 1L, SkillStatus.PUBLISHED)));

        assertThatThrownBy(() -> service.suspend(11L, 1L)).isInstanceOf(SkillConflictException.class);
    }

    /**
     * 运行可用集包含内置、已发布全局与本人私有技能。
     */
    @Test
    void resolvesBuiltinGlobalAndOwnPrivateSkills() {
        when(repository.findById(10L))
                .thenReturn(Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.PUBLISHED)));
        when(repository.findById(11L))
                .thenReturn(Optional.of(definition(11L, SkillVisibility.PRIVATE, 1L, SkillStatus.PUBLISHED)));

        List<SkillSnapshot> snapshots = service.resolveForRun(
                List.of("builtin.user-directory", "global.10", "user.1.11"), 1L);

        assertThat(snapshots).extracting(SkillSnapshot::skillId)
                .containsExactly("builtin.user-directory", "global.10", "user.1.11");
    }

    /**
     * 重复标识只保留首次出现。
     */
    @Test
    void deduplicatesSkillIds() {
        List<SkillSnapshot> snapshots = service.resolveForRun(
                List.of("builtin.user-directory", "builtin.user-directory"), 1L);

        assertThat(snapshots).hasSize(1);
    }

    /**
     * 未发布全局技能不可选。
     */
    @Test
    void rejectsUnpublishedGlobalSkill() {
        when(repository.findById(10L))
                .thenReturn(Optional.of(definition(10L, SkillVisibility.GLOBAL, 1L, SkillStatus.PENDING)));

        assertThatThrownBy(() -> service.resolveForRun(List.of("global.10"), 1L))
                .isInstanceOf(SkillUnavailableException.class);
    }

    /**
     * 他人的私有技能不可选。
     */
    @Test
    void rejectsOtherUsersPrivateSkill() {
        assertThatThrownBy(() -> service.resolveForRun(List.of("user.2.11"), 1L))
                .isInstanceOf(SkillUnavailableException.class);
        verify(repository, never()).findById(11L);
    }

    /**
     * 技能正文总长度超限时拒绝运行。
     */
    @Test
    void rejectsSkillPromptOverLimit() {
        properties.getSkill().setMaxPromptChars(5);

        assertThatThrownBy(() -> service.resolveForRun(List.of("builtin.user-directory"), 1L))
                .isInstanceOf(SkillPromptTooLongException.class);
    }

    /**
     * 审核人可用性查询委托给仓储。
     */
    @Test
    void reportsReviewerAvailability() {
        when(repository.countOtherReviewers(1L)).thenReturn(1);

        assertThat(service.hasOtherReviewer(1L)).isTrue();
    }

    private SkillDefinition definition(long id, SkillVisibility visibility, long ownerId, SkillStatus status) {
        String skillId = visibility == SkillVisibility.GLOBAL
                ? "global." + id
                : "user." + ownerId + "." + id;
        return new SkillDefinition(skillId, id, "ops", "运维技能", CONTENT, visibility, ownerId, status,
                null, null, null, null, null, null, null, null, null);
    }
}
