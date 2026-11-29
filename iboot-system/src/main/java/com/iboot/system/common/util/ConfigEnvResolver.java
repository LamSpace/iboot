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

package com.iboot.system.common.util;

import org.springframework.core.env.Environment;

/**
 * 配置键环境变量覆盖解析器。
 *
 * <p>系统配置支持同名环境变量覆盖：配置键转大写并把 {@code .}、{@code -} 替换为
 * {@code _}，例如 {@code sys.console.nacos.password} 对应
 * {@code SYS_CONSOLE_NACOS_PASSWORD}。环境变量未设置或为空白时返回 {@code null}，
 * 由调用方回退到数据库配置。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class ConfigEnvResolver {

    private ConfigEnvResolver() {
        // 工具类不允许实例化
    }

    /**
     * 把配置键转换为环境变量名。
     *
     * @param configKey 配置键
     * @return 大写、以下划线分隔的环境变量名
     */
    public static String envName(String configKey) {
        return configKey.toUpperCase(java.util.Locale.ROOT).replace('.', '_').replace('-', '_');
    }

    /**
     * 读取配置键对应的环境变量覆盖值。
     *
     * @param environment Spring 环境
     * @param configKey   配置键
     * @return 覆盖值；未设置或为空白时返回 {@code null}
     */
    public static String override(Environment environment, String configKey) {
        String value = environment.getProperty(envName(configKey));
        return value == null || value.isBlank() ? null : value;
    }

}
