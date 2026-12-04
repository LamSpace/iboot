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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link SkillStatus} 状态机测试。
 *
 * <p>覆盖允许与禁止的生命周期转换，以及所有者编辑导致的状态回退。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class SkillStatusTest {

    /**
     * 允许的状态转换。
     */
    @Test
    void allowsLifecycleTransitions() {
        assertThat(SkillStatus.DRAFT.canTransitionTo(SkillStatus.PENDING)).isTrue();
        assertThat(SkillStatus.PENDING.canTransitionTo(SkillStatus.APPROVED)).isTrue();
        assertThat(SkillStatus.PENDING.canTransitionTo(SkillStatus.REJECTED)).isTrue();
        assertThat(SkillStatus.APPROVED.canTransitionTo(SkillStatus.PUBLISHED)).isTrue();
        assertThat(SkillStatus.APPROVED.canTransitionTo(SkillStatus.SUSPENDED)).isTrue();
        assertThat(SkillStatus.PUBLISHED.canTransitionTo(SkillStatus.SUSPENDED)).isTrue();
        assertThat(SkillStatus.SUSPENDED.canTransitionTo(SkillStatus.PUBLISHED)).isTrue();
    }

    /**
     * 跳过审核或重复发布的转换被拒绝。
     */
    @Test
    void rejectsIllegalTransitions() {
        assertThat(SkillStatus.DRAFT.canTransitionTo(SkillStatus.PUBLISHED)).isFalse();
        assertThat(SkillStatus.PENDING.canTransitionTo(SkillStatus.PUBLISHED)).isFalse();
        assertThat(SkillStatus.REJECTED.canTransitionTo(SkillStatus.PENDING)).isFalse();
        assertThat(SkillStatus.PUBLISHED.canTransitionTo(SkillStatus.PENDING)).isFalse();
        assertThat(SkillStatus.PENDING.canTransitionTo(SkillStatus.DRAFT)).isFalse();
    }

    /**
     * 所有者编辑后的状态回退。
     */
    @Test
    void ownerEditReturnsToReviewQueue() {
        assertThat(SkillStatus.DRAFT.afterOwnerEdit()).isEqualTo(SkillStatus.DRAFT);
        assertThat(SkillStatus.PENDING.afterOwnerEdit()).isEqualTo(SkillStatus.PENDING);
        assertThat(SkillStatus.APPROVED.afterOwnerEdit()).isEqualTo(SkillStatus.PENDING);
        assertThat(SkillStatus.REJECTED.afterOwnerEdit()).isEqualTo(SkillStatus.PENDING);
        assertThat(SkillStatus.PUBLISHED.afterOwnerEdit()).isEqualTo(SkillStatus.PENDING);
        assertThatThrownBy(SkillStatus.SUSPENDED::afterOwnerEdit).isInstanceOf(IllegalStateException.class);
    }

    /**
     * 只有草稿可以提交。
     */
    @Test
    void onlyDraftCanBeSubmitted() {
        assertThat(SkillStatus.DRAFT.canSubmit()).isTrue();
        assertThat(SkillStatus.PENDING.canSubmit()).isFalse();
        assertThat(SkillStatus.REJECTED.canSubmit()).isFalse();
        assertThat(SkillStatus.PUBLISHED.canSubmit()).isFalse();
    }
}
