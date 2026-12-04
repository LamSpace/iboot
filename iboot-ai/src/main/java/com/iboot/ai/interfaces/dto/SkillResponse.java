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

package com.iboot.ai.interfaces.dto;

import com.iboot.ai.domain.skill.SkillDefinition;
import com.iboot.ai.domain.skill.SkillStatus;
import com.iboot.ai.domain.skill.SkillVisibility;

import java.time.LocalDateTime;

/**
 * 技能视图。
 *
 * <p>列表与详情共用同一视图，包含 SKILL.md 全文；治理接口的响应不做操作日志记录，
 * 避免技能正文进入审计表。
 *
 * @param id           数据库主键；内置技能为空
 * @param skillId      对外技能标识
 * @param name         技能名称
 * @param description  技能描述
 * @param content      SKILL.md 全文
 * @param visibility   可见性
 * @param ownerId      所有者用户 ID
 * @param status       状态
 * @param builtin      是否为内置技能
 * @param reviewerId   审核人用户 ID
 * @param reviewedAt   审核时间
 * @param reviewComment 审核结论
 * @param publisherId  发布人用户 ID
 * @param publishedAt  发布时间
 * @param suspendedBy  下架操作人用户 ID
 * @param suspendedAt  下架时间
 * @param createTime   创建时间
 * @param updateTime   更新时间
 * @author iBoot Team
 * @since 1.0.0
 */
public record SkillResponse(Long id,
                            String skillId,
                            String name,
                            String description,
                            String content,
                            SkillVisibility visibility,
                            Long ownerId,
                            SkillStatus status,
                            boolean builtin,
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
     * 从领域对象生成视图。
     *
     * @param skill 技能定义
     * @return 技能视图
     */
    public static SkillResponse from(SkillDefinition skill) {
        return new SkillResponse(skill.id(), skill.skillId(), skill.name(), skill.description(), skill.content(),
                skill.visibility(), skill.ownerId(), skill.status(), skill.isBuiltin(), skill.reviewerId(),
                skill.reviewedAt(), skill.reviewComment(), skill.publisherId(), skill.publishedAt(),
                skill.suspendedBy(), skill.suspendedAt(), skill.createTime(), skill.updateTime());
    }
}
