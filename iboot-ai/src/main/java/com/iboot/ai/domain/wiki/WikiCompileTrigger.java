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
 * Wiki 编译任务触发来源。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public enum WikiCompileTrigger {
    /**
     * 文档入库就绪后自动触发。
     */
    DOCUMENT_READY,
    /**
     * 文档重建索引后触发。
     */
    REINDEX,
    /**
     * 管理员手动按文档重编译。
     */
    MANUAL
}
