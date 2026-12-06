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

package com.iboot.ai.domain.agentgraph;

/**
 * 图节点状态。
 *
 * <p>节点状态写入图运行检查点，用于跨实例判断已完成、待确认、执行中与失败节点。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum AgentGraphNodeStatus {

    /** 尚未执行。 */
    PENDING,

    /** 正在执行。 */
    RUNNING,

    /** 等待写操作确认。 */
    PENDING_APPROVAL,

    /** 已认领，正在执行写操作。 */
    EXECUTING,

    /** 已完成。 */
    COMPLETED,

    /** 执行失败。 */
    FAILED,

    /** 被跳过（例如拒绝或过期）。 */
    SKIPPED
}
