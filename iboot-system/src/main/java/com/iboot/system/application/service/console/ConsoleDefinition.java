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

import java.util.Arrays;
import java.util.Optional;

/**
 * 门户控制台定义。
 *
 * <p>把控制台 id、访问权限码和是否需要登录集中在一处，供凭据接口做权限校验与配置键
 * 推导。新增控制台时只需扩展本枚举并在 {@code sys_config} 中补充对应键。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum ConsoleDefinition {

    /**
     * Nacos 注册与配置中心控制台。
     */
    NACOS("nacos", "governance:nacos", true),

    /**
     * Sentinel 流控与熔断控制台。
     */
    SENTINEL("sentinel", "governance:sentinel", true),

    /**
     * Kibana 日志检索控制台。
     */
    KIBANA("kibana", "monitor:kibana", true),

    /**
     * Grafana 看板控制台。
     */
    GRAFANA("grafana", "monitor:grafana", true),

    /**
     * Prometheus 指标查询控制台。
     */
    PROMETHEUS("prometheus", "monitor:prometheus", false),

    /**
     * Alertmanager 告警控制台。
     */
    ALERTMANAGER("alertmanager", "monitor:alertmanager", false),

    /**
     * Thanos 查询控制台。
     */
    THANOS("thanos", "monitor:thanos", false),

    /**
     * Tempo 链路追踪入口（经 Grafana Explore 打开）。
     */
    TEMPO("tempo", "monitor:tempo", false),

    /**
     * Druid 数据库监控控制台。
     */
    DRUID("druid", "monitor:sql", false),

    /**
     * Swagger UI 接口文档。
     */
    SWAGGER("swagger", "monitor:swagger", false),

    /**
     * Spring Boot Admin 运维控制台。
     */
    SBA("sba", "server:list", true),

    /**
     * Silo 对象存储控制台。
     */
    SILO("silo", "monitor:silo", true);

    /**
     * 控制台 id，与前端注册表和 URL 配置键保持一致。
     */
    private final String id;

    /**
     * 访问该控制台页面所需的权限码。
     */
    private final String permission;

    /**
     * 控制台是否需要登录。
     */
    private final boolean loginRequired;

    ConsoleDefinition(String id, String permission, boolean loginRequired) {
        this.id = id;
        this.permission = permission;
        this.loginRequired = loginRequired;
    }

    /**
     * 控制台 id。
     *
     * @return 控制台 id
     */
    public String getId() {
        return id;
    }

    /**
     * 访问该控制台所需的权限码。
     *
     * @return 权限码
     */
    public String getPermission() {
        return permission;
    }

    /**
     * 控制台是否需要登录。
     *
     * @return 需要登录时返回 {@code true}
     */
    public boolean isLoginRequired() {
        return loginRequired;
    }

    /**
     * 用户名配置键。
     *
     * @return sys_config 键
     */
    public String usernameKey() {
        return "sys.console." + id + ".username";
    }

    /**
     * 用户名来源配置键。
     *
     * @return sys_config 键
     */
    public String usernameSourceKey() {
        return "sys.console." + id + ".username-source";
    }

    /**
     * 密码配置键。
     *
     * @return sys_config 键
     */
    public String passwordKey() {
        return "sys.console." + id + ".password";
    }

    /**
     * 密码来源配置键。
     *
     * @return sys_config 键
     */
    public String passwordSourceKey() {
        return "sys.console." + id + ".password-source";
    }

    /**
     * 按 id 查找控制台定义，忽略大小写。
     *
     * @param consoleId 控制台 id
     * @return 匹配的定义；未找到时为空
     */
    public static Optional<ConsoleDefinition> fromId(String consoleId) {
        if (consoleId == null || consoleId.isBlank()) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(definition -> definition.id.equalsIgnoreCase(consoleId))
                .findFirst();
    }

}
