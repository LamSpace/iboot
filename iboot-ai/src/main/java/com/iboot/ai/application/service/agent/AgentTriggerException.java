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

package com.iboot.ai.application.service.agent;

/**
 * 声明式触发被拒绝。
 *
 * <p>携带 HTTP 状态与稳定错误码，由接口层原样返回；触发失败不会回滚调用方的业务事务。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public class AgentTriggerException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int status;

    private final String code;

    /**
     * 创建触发异常。
     *
     * @param status  HTTP 状态码
     * @param code    稳定错误码
     * @param message 可读说明
     */
    public AgentTriggerException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    /**
     * 返回 HTTP 状态码。
     *
     * @return 状态码
     */
    public int getStatus() {
        return status;
    }

    /**
     * 返回稳定错误码。
     *
     * @return 错误码
     */
    public String getCode() {
        return code;
    }
}
