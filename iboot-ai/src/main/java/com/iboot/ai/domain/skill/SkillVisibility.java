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
 * 技能可见性。
 *
 * <p>全局技能对所有具备使用权限的用户可见，但必须经过审核与发布；私有技能仅创建者可见，
 * 不入审核队列。可见性在创建后不再变化。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum SkillVisibility {

    /**
     * 全局技能，按治理状态决定是否可被他人使用。
     */
    GLOBAL,

    /**
     * 私有技能，仅所有者可见可用。
     */
    PRIVATE
}
