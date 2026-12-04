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

package com.iboot.ai.interfaces.dto;

/**
 * 审核人可用性视图。
 *
 * <p>只返回布尔值与原因，不暴露其他用户信息。
 *
 * @param available 是否存在除提交者外的审核人
 * @param reason    不可用时的原因；可用时为空
 * @author iBoot Team
 * @since 1.0.0
 */
public record ReviewerAvailabilityResponse(boolean available,
                                           String reason) {
}
