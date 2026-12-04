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

package com.iboot.ai.domain.skill;

import java.time.LocalDateTime;

/**
 * 技能定义快照。
 *
 * <p>内置技能从 classpath 解析，用户技能从 {@code ai_skill} 读取；两者共用同一视图，
 * 通过 {@link #skillId()} 的来源前缀区分。{@code id} 对内置技能为 {@code null}。
 *
 * @param skillId       对外技能标识
 * @param id            数据库主键；内置技能为 {@code null}
 * @param name          技能名称，取自 frontmatter
 * @param description   技能描述，取自 frontmatter
 * @param content       SKILL.md 全文
 * @param visibility    可见性
 * @param ownerId       所有者用户 ID；内置技能为 {@code null}
 * @param status        状态
 * @param reviewerId    审核人用户 ID
 * @param reviewedAt    审核时间
 * @param reviewComment 审核结论
 * @param publisherId   发布人用户 ID
 * @param publishedAt   发布时间
 * @param suspendedBy   下架操作人用户 ID
 * @param suspendedAt   下架时间
 * @param createTime    创建时间
 * @param updateTime    更新时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record SkillDefinition(String skillId,
                              Long id,
                              String name,
                              String description,
                              String content,
                              SkillVisibility visibility,
                              Long ownerId,
                              SkillStatus status,
                              Long reviewerId,
                              LocalDateTime reviewedAt,
                              String reviewComment,
                              Long publisherId,
                              LocalDateTime publishedAt,
                              Long suspendedBy,
                              LocalDateTime suspendedAt,
                              LocalDateTime createTime,
                              LocalDateTime updateTime) {

    /**
     * 构造内置技能定义。
     *
     * @param key         内置技能目录名
     * @param name        技能名称
     * @param description 技能描述
     * @param content     SKILL.md 全文
     * @return 只读的内置技能定义
     */
    public static SkillDefinition builtin(String key, String name, String description, String content) {
        return new SkillDefinition(SkillIds.builtin(key), null, name, description, content,
                SkillVisibility.GLOBAL, null, SkillStatus.PUBLISHED, null, null, null, null, null,
                null, null, null, null);
    }

    /**
     * 判断是否为内置技能。
     *
     * @return 内置技能返回 {@code true}
     */
    public boolean isBuiltin() {
        return SkillIds.isBuiltin(skillId);
    }

    /**
     * 判断是否为全局技能。
     *
     * @return 全局技能返回 {@code true}
     */
    public boolean isGlobal() {
        return visibility == SkillVisibility.GLOBAL;
    }

    /**
     * 判断是否为私有技能。
     *
     * @return 私有技能返回 {@code true}
     */
    public boolean isPrivate() {
        return visibility == SkillVisibility.PRIVATE;
    }

    /**
     * 生成运行期使用的技能快照。
     *
     * @return 只含标识、名称与正文的快照
     */
    public SkillSnapshot toSnapshot() {
        return new SkillSnapshot(skillId, name, content);
    }
}
