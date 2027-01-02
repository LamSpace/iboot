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

package com.iboot.ai.application.service.wiki;

import com.iboot.ai.domain.knowledge.DocumentChunk;
import com.iboot.ai.infrastructure.config.WikiProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Wiki 编译提示词构造器。
 *
 * <p>固定提示词版本并约束模型只输出结构化 JSON；文档分块以 {@code [chunkIndex]} 标注，
 * 输出中的每条主张必须引用这些分块序号，便于落库前确定性校验。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class WikiCompilePromptBuilder {

    /**
     * 当前提示词版本。
     */
    public static final String PROMPT_VERSION = "wiki-v1";

    /**
     * 构造系统提示词。
     *
     * @param properties 配置限制
     * @return 系统提示词
     */
    public String systemPrompt(WikiProperties properties) {
        return """
                你是 iBoot 知识库的知识编译引擎。只依据用户消息中的文档分块抽取实体、概念或主题页面，不得引入资料外知识。
                输出必须是单个 JSON 对象，不要输出 Markdown 代码块或解释文字。格式：
                {"pages":[{"slug":"kebab-case","title":"页面标题","summary":"一句话摘要","claims":[{"text":"可独立理解的事实主张","sources":[0]}],"links":[{"targetSlug":"其他页面的slug","relation":"related"}]}]}
                规则：
                1. 同一主题跨部门文档必须归入相同主题页面：title 使用去掉部门名后的主题名称，严禁包含“研发部/财务部/人力资源部/运营部”等部门名、年份或文档名；slug 必须根据主题 title 稳定生成，同一主题的不同部门文档输出完全相同的 slug，禁止按部门拆分页面。
                   主题 slug 示例：差旅报销标准 -> travel-reimbursement；年假与请假规则 -> annual-leave-rules；采购审批权限 -> procurement-approval；培训认证资助 -> training-certification-subsidy；远程办公与设备管理 -> remote-work-device-management；客户投诉升级响应 -> customer-complaint-escalation。
                2. 每条主张必须至少引用一个来源分块序号，序号只能取自下方列出的分块；不得编造来源。
                3. 摘要与主张必须简洁、可独立阅读，不写“本文”“该文档”等指代。
                4. links 只能指向同知识库内的其他页面 slug，无法确定时可留空数组。
                5. 最多输出 %d 个页面、每页最多 %d 条主张与 %d 个链接，每条主张不超过 %d 字；只输出 JSON。
                """.formatted(properties.getMaxPagesPerDocument(), properties.getMaxClaimsPerPage(),
                properties.getMaxLinksPerPage(), properties.getMaxClaimChars());
    }

    /**
     * 构造用户消息，包含文档标题与分块列表。
     *
     * @param documentTitle 文档标题
     * @param chunks        文档分块
     * @param properties    配置限制
     * @return 用户消息
     */
    public String userPrompt(String documentTitle, List<DocumentChunk> chunks, WikiProperties properties) {
        StringBuilder builder = new StringBuilder();
        builder.append("文档标题：").append(documentTitle == null ? "" : documentTitle).append('\n');
        builder.append("请编译以下分块：\n");
        int used = 0;
        int maxChars = properties.getMaxInputChars();
        for (DocumentChunk chunk : chunks) {
            String content = chunk.content() == null ? "" : chunk.content();
            String block = "[" + chunk.chunkIndex() + "] "
                    + (chunk.headingPath() == null || chunk.headingPath().isBlank() ? "" : chunk.headingPath() + "\n")
                    + content + "\n\n";
            if (used + block.length() > maxChars) {
                throw new WikiCompileException("COMPILE_INPUT_TOO_LARGE",
                        "编译输入超过最大字符数：" + maxChars);
            }
            builder.append(block);
            used += block.length();
        }
        return builder.toString();
    }
}
