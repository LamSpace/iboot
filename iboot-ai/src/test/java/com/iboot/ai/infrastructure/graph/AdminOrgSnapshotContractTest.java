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

package com.iboot.ai.infrastructure.graph;

import com.iboot.ai.domain.graph.GraphSnapshot;
import com.iboot.ai.infrastructure.config.GraphProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.cloud.contract.stubrunner.junit.StubRunnerExtension;
import org.springframework.cloud.contract.stubrunner.spring.StubRunnerProperties;
import org.springframework.web.client.RestClient;

import java.net.URL;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 组织快照客户端的消费者驱动契约测试。
 *
 * <p>从本地仓库加载系统服务的契约桩，调用真实的 {@link AdminOrgSnapshotClient}，
 * 验证客户端能解析部门层级、菜单权限、角色关联与用户角色。不启动 Spring 上下文、
 * 注册中心或数据库。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class AdminOrgSnapshotContractTest {

    /**
     * 从本地仓库加载系统服务的契约桩。
     */
    @RegisterExtension
    static final StubRunnerExtension STUBS = new StubRunnerExtension()
            .downloadStubs("com.iboot:iboot-system:1.0.0:stubs")
            .stubsMode(StubRunnerProperties.StubsMode.LOCAL);

    /**
     * 验证客户端从契约响应构建组织快照。
     *
     * @throws Exception 解析桩地址失败时抛出
     */
    @Test
    void parsesOrganizationSnapshotFromProviderContract() throws Exception {
        GraphSnapshot snapshot = client().fetch("test-token");

        assertThat(snapshot.departments()).hasSize(2);
        assertThat(snapshot.departments().get(1).parentId()).isEqualTo(1L);
        assertThat(snapshot.menus()).singleElement()
                .satisfies(menu -> assertThat(menu.permission()).isEqualTo("user:list"));
        assertThat(snapshot.roles()).singleElement()
                .satisfies(role -> {
                    assertThat(role.menuIds()).containsExactly(100L);
                    assertThat(role.deptIds()).containsExactly(2L);
                });
        assertThat(snapshot.users()).singleElement()
                .satisfies(user -> {
                    assertThat(user.deptId()).isEqualTo(2L);
                    assertThat(user.roleIds()).containsExactly(5L);
                });
    }

    private AdminOrgSnapshotClient client() throws Exception {
        URL stubUrl = STUBS.findStubUrl("iboot-system");
        GraphProperties properties = new GraphProperties();
        properties.getSync().setPageSize(200);
        properties.getSync().setMaxPages(50);
        return new AdminOrgSnapshotClient(
                RestClient.builder().baseUrl(stubUrl.toString()).build(), properties,
                new com.iboot.ai.testsupport.StubTokenExchangeClient(true));
    }
}
