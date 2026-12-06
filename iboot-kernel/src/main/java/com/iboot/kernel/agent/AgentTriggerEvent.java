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

package com.iboot.kernel.agent;

/**
 * 业务服务可上报的智能体触发事件。
 *
 * <p>事件名是跨服务契约：审批准入在 {@code iboot-workflow}，任务分析入口在 {@code iboot-job}，
 * 声明式定义与来源匹配由 {@code iboot-ai} 维护。事件不携带用户身份或权限，身份只来自请求令牌。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum AgentTriggerEvent {

    /** 请假申请已提交。 */
    APPROVAL_SUBMITTED("workflow"),

    /** 请假申请已通过。 */
    APPROVAL_APPROVED("workflow"),

    /** 请假申请已驳回。 */
    APPROVAL_REJECTED("workflow"),

    /** 请求分析任务最近一次执行。 */
    JOB_ANALYZE_REQUESTED("job"),

    /** 任务执行失败，需要自动分析。 */
    JOB_FAILED("job");

    private final String source;

    AgentTriggerEvent(final String source) {
        this.source = source;
    }

    /**
     * 返回事件的业务来源。
     *
     * @return 来源标识
     */
    public String source() {
        return source;
    }

    /**
     * 按名称解析事件。
     *
     * @param value 事件名
     * @return 事件
     * @throws IllegalArgumentException 名称未知时抛出
     */
    public static AgentTriggerEvent parse(final String value) {
        return AgentTriggerEvent.valueOf(value);
    }
}
