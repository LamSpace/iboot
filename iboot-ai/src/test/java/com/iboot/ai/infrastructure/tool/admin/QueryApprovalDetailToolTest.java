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
import com.iboot.ai.infrastructure.tool.ToolResultTrimmer;
import com.iboot.ai.infrastructure.tool.WorkflowApiClient;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link QueryApprovalDetailTool} 的单元测试。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
class QueryApprovalDetailToolTest {

    private final WorkflowApiClient client = mock(WorkflowApiClient.class);

    private final QueryApprovalDetailTool tool = new QueryApprovalDetailTool(client,
            new ToolResultTrimmer(new AiProperties()));

    /**
     * 申请 ID 传给下游。
     */
    @Test
    void queriesDetailWithId() {
        when(client.detail("tk-1", 10L)).thenReturn("{\"code\":200,\"data\":{}}");

        ToolOutcome outcome = tool.execute(context(), Map.of("id", 10L));

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.OK);
        verify(client).detail("tk-1", 10L);
    }

    /**
     * 缺少申请 ID：失败且不调用下游。
     */
    @Test
    void failsWithoutId() {
        ToolOutcome outcome = tool.execute(context(), Map.of());

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.FAILED);
        verifyNoInteractions(client);
    }

    /**
     * 缺少权限：不调用下游。
     */
    @Test
    void deniesWithoutPermission() {
        ToolOutcome outcome = tool.execute(new AgentContext(1L, "tk-1", Set.of(), null, null,
                action -> { }), Map.of("id", 10L));

        assertThat(outcome.status()).isEqualTo(ToolOutcome.Status.DENIED);
        verifyNoInteractions(client);
    }

    private AgentContext context() {
        return new AgentContext(1L, "tk-1", Set.of("approval:approve"), null, null, action -> { });
    }
}
