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

package com.iboot.ai.domain.agent;

/**
 * 一次声明式触发的状态。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum AgentTriggerStatus {

    /** 已接收，尚未开始运行。 */
    RECEIVED,

    /** 运行已启动。 */
    RUNNING,

    /** 运行完成。 */
    COMPLETED,

    /** 运行失败。 */
    FAILED,

    /** 触发被拒绝或跳过，没有启动运行。 */
    SKIPPED
}
