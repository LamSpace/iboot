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

package com.iboot.ai.infrastructure.skill;

import com.iboot.ai.domain.skill.SkillDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link BuiltinSkillCatalog} 的单元测试。
 *
 * <p>验证两个内置技能被解析为 {@code builtin.*} 标识、正文可读，并且重复构造不会重复注册。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class BuiltinSkillCatalogTest {

    /**
     * 内置技能带 builtin 前缀且正文包含工具提示。
     */
    @Test
    void loadsBuiltinSkills() {
        List<SkillDefinition> skills = new BuiltinSkillCatalog().list();

        assertThat(skills).extracting(SkillDefinition::skillId)
                .containsExactly("builtin.backup-status", "builtin.user-directory");
        assertThat(skills).allMatch(SkillDefinition::isBuiltin);
        assertThat(skills).allMatch(skill -> skill.content().contains("工具") || skill.content().contains("调用"));
        assertThat(skills).extracting(SkillDefinition::name)
                .containsExactly("backup-status", "user-directory");
    }

    /**
     * 重复构造得到同样数量的技能，不产生重复注册。
     */
    @Test
    void repeatedConstructionIsIdempotent() {
        int first = new BuiltinSkillCatalog().list().size();
        int second = new BuiltinSkillCatalog().list().size();

        assertThat(second).isEqualTo(first);
    }

    /**
     * 未命中的标识返回空。
     */
    @Test
    void unknownSkillIsMissing() {
        BuiltinSkillCatalog catalog = new BuiltinSkillCatalog();

        assertThat(catalog.find("builtin.not-exists")).isEmpty();
        assertThat(catalog.find("global.1")).isEmpty();
    }
}
