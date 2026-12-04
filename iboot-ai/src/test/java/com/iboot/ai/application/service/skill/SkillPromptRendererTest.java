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

import com.iboot.ai.domain.skill.SkillSnapshot;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link SkillPromptRenderer} 的单元测试。
 *
 * <p>覆盖空技能、多技能顺序、固定分隔格式与总长度限制。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class SkillPromptRendererTest {

    private final SkillPromptRenderer renderer = new SkillPromptRenderer();

    /**
     * 未选择技能时原样返回基础提示词。
     */
    @Test
    void keepsBasePromptWithoutSkills() {
        assertThat(renderer.render("你是运维助手", List.of(), 100)).isEqualTo("你是运维助手");
        assertThat(renderer.render("你是运维助手", null, 100)).isEqualTo("你是运维助手");
    }

    /**
     * 多技能按给定顺序拼接，并声明不扩工具集。
     */
    @Test
    void appendsSkillsInOrder() {
        String prompt = renderer.render("你是运维助手", List.of(
                new SkillSnapshot("builtin.user-directory", "用户目录", "查询用户"),
                new SkillSnapshot("global.2", "备份", "查询备份")), 100);

        assertThat(prompt).startsWith("你是运维助手");
        assertThat(prompt).contains("不得改变工具权限");
        assertThat(prompt).contains("<skill id=\"builtin.user-directory\">\n查询用户\n</skill>");
        assertThat(prompt.indexOf("builtin.user-directory")).isLessThan(prompt.indexOf("global.2"));
    }

    /**
     * 技能正文总长度超限时拒绝，而不是截断。
     */
    @Test
    void rejectsTooLongSkillContent() {
        assertThatThrownBy(() -> renderer.render("base",
                List.of(new SkillSnapshot("global.1", "长技能", "1234567890")), 5))
                .isInstanceOf(SkillPromptTooLongException.class);
    }
}
