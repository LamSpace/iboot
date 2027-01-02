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

package com.iboot.ai.domain.wiki;

/**
 * Wiki 编译任务状态。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum WikiCompileJobStatus {
    /**
     * 等待处理。
     */
    PENDING,
    /**
     * 处理中。
     */
    RUNNING,
    /**
     * 编译完成。
     */
    COMPLETED,
    /**
     * 编译失败，可在退避或修复后重试。
     */
    FAILED
}
