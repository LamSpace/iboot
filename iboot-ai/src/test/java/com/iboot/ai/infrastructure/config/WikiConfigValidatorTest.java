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

package com.iboot.ai.infrastructure.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link WikiConfigValidator} 的单元测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class WikiConfigValidatorTest {

    /**
     * 默认配置关闭 Wiki 且校验通过。
     */
    @Test
    void defaultsAreDisabledAndValid() {
        WikiProperties properties = new WikiProperties();
        assertThat(properties.isEnabled()).isFalse();
        assertThat(properties.getIndexName()).isEqualTo("iboot-wiki-page-v1");
        assertThatCode(() -> new WikiConfigValidator(properties).afterPropertiesSet()).doesNotThrowAnyException();
    }

    /**
     * 非法索引名与限制值阻止启动。
     */
    @Test
    void invalidConfigFails() {
        WikiProperties invalidLimit = new WikiProperties();
        invalidLimit.setTopK(0);
        assertThatThrownBy(() -> new WikiConfigValidator(invalidLimit).afterPropertiesSet())
                .hasMessageContaining("iboot.ai.wiki");

        WikiProperties invalidIndex = new WikiProperties();
        invalidIndex.setIndexName(" ");
        assertThatThrownBy(() -> new WikiConfigValidator(invalidIndex).afterPropertiesSet())
                .hasMessageContaining("index-name");
    }
}
