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

/**
 * 全局技能状态。
 *
 * <p>状态转换集中在这里，服务层只按允许的转换发起条件更新。私有技能创建即为
 * {@link #PUBLISHED}，不经过审核队列；全局技能从 {@link #DRAFT} 开始。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum SkillStatus {

    /**
     * 草稿，仅所有者可见，可编辑与提交。
     */
    DRAFT,

    /**
     * 待审核，已提交且等待审核人处理。
     */
    PENDING,

    /**
     * 审核通过，等待发布。
     */
    APPROVED,

    /**
     * 审核驳回，所有者可修改后重新提交。
     */
    REJECTED,

    /**
     * 已发布，可被具备使用权限的用户选择。
     */
    PUBLISHED,

    /**
     * 已下架，仅管理权限可恢复或删除。
     */
    SUSPENDED;

    /**
     * 判断当前状态是否允许直接转换到目标状态。
     *
     * <p>只覆盖审核、发布、下架与提交等生命周期动作；所有者编辑导致的状态回退由
     * {@link #afterOwnerEdit()} 单独表达。
     *
     * @param target 目标状态
     * @return 允许转换时返回 {@code true}
     */
    public boolean canTransitionTo(SkillStatus target) {
        return switch (this) {
            case DRAFT -> target == PENDING;
            case PENDING -> target == APPROVED || target == REJECTED;
            case APPROVED -> target == PUBLISHED || target == SUSPENDED;
            case REJECTED -> false;
            case PUBLISHED -> target == SUSPENDED;
            case SUSPENDED -> target == PUBLISHED;
        };
    }

    /**
     * 计算所有者编辑内容后的状态。
     *
     * <p>草稿保持草稿；待审核、已通过、已驳回与已发布的技能编辑后都回到待审核，
     * 已发布技能因此立即退出他人的可用技能集。已下架技能不允许编辑。
     *
     * @return 编辑后的状态
     * @throws IllegalStateException 当前状态不允许编辑时抛出
     */
    public SkillStatus afterOwnerEdit() {
        return switch (this) {
            case DRAFT -> DRAFT;
            case PENDING, APPROVED, REJECTED, PUBLISHED -> PENDING;
            case SUSPENDED -> throw new IllegalStateException("已下架技能不能编辑");
        };
    }

    /**
     * 判断所有者是否可以提交审核。
     *
     * @return 草稿状态返回 {@code true}
     */
    public boolean canSubmit() {
        return this == DRAFT;
    }
}
