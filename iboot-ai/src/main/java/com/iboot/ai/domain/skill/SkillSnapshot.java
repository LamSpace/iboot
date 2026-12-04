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
 * 一次运行固定的技能快照。
 *
 * <p>运行开始时生成，运行期间技能被编辑或下架不会改变已固定的内容。技能只用于拼接系统提示词，
 * 不携带任何工具或代码执行能力。
 *
 * @param skillId 技能标识
 * @param name    技能名称
 * @param content SKILL.md 正文
 * @author iBoot Team
 * @since 1.0.0
 */
public record SkillSnapshot(String skillId,
                            String name,
                            String content) {
}
