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

package com.iboot.ai.infrastructure.tool.admin;

import com.iboot.ai.domain.agent.AgentContext;
import com.iboot.ai.domain.agent.ToolOutcome;
import com.iboot.ai.infrastructure.config.AiProperties;
import com.iboot.ai.infrastructure.tool.JobApiClient;
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link QueryJobsTool} 的单元测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class QueryJobsToolTest {

    private final JobApiClient client = mock(JobApiClient.class);

    private final QueryJobsTool tool = new QueryJobsTool(client,
            new ToolResultTrimmer(new AiProperties()));

    /**
     * 查询参数传给下游，身份只取上下文。
     */
    @Test
    void queriesJobsWithArguments() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("jobName", "backup");
        arguments.put("status", 1);
        arguments.put("pageSize", 5);
        when(client.jobs("tk-1", "backup", 1, 1, 5)).thenReturn("{\"code\":200,\"data\":[]}");

        ToolOutcome outcome = tool.execute(context(), arguments);

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.OK);
        verify(client).jobs("tk-1", "backup", 1, 1, 5);
    }

    /**
     * 缺少权限：不调用下游。
     */
    @Test
    void deniesWithoutPermission() {
        ToolOutcome outcome = tool.execute(new AgentContext(1L, "tk-1", Set.of(), null, null,
                action -> { }), Map.of());

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.DENIED);
        verifyNoInteractions(client);
    }

    private AgentContext context() {
        return new AgentContext(1L, "tk-1", Set.of("job:list"), null, null, action -> { });
    }
}
