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

package com.iboot.system.application.service.console;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 控制台定义枚举测试。
 *
 * <p>验证控制台 id 唯一、权限码完整，并覆盖按 id 查找的成功与失败路径。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class ConsoleDefinitionTest {

    /**
     * 验证 id 唯一且权限码非空。
     */
    @Test
    void definitionsHaveUniqueIdsAndPermissions() {
        ConsoleDefinition[] definitions = ConsoleDefinition.values();

        assertThat(definitions).hasSizeGreaterThanOrEqualTo(11);
        Set<String> ids = Arrays.stream(definitions).map(ConsoleDefinition::getId).collect(Collectors.toSet());
        assertThat(ids).hasSize(definitions.length);
        assertThat(Arrays.stream(definitions).map(ConsoleDefinition::getPermission))
                .allSatisfy(permission -> assertThat(permission).isNotBlank());
    }

    /**
     * 验证按 id 查找忽略大小写。
     */
    @Test
    void fromIdIgnoresCase() {
        assertThat(ConsoleDefinition.fromId("NACOS")).contains(ConsoleDefinition.NACOS);
        assertThat(ConsoleDefinition.fromId("druid")).contains(ConsoleDefinition.DRUID);
    }

    /**
     * 验证未知或空白 id 返回空。
     */
    @Test
    void fromIdRejectsUnknownAndBlank() {
        assertThat(ConsoleDefinition.fromId("unknown")).isEmpty();
        assertThat(ConsoleDefinition.fromId(" ")).isEmpty();
        assertThat(ConsoleDefinition.fromId(null)).isEmpty();
    }

}
