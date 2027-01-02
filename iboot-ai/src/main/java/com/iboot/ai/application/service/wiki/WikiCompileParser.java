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
import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiPageLink;
import com.iboot.ai.infrastructure.config.WikiProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Wiki 编译输出解析与校验器。
 *
 * <p>对模型输出执行确定性结构与来源校验：每条主张必须引用当前文档真实存在的分块，
 * 任何结构错误或无来源主张都会使整批输出失败（{@code COMPILE_INVALID_OUTPUT}），
 * 不落库部分内容。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class WikiCompileParser {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final Pattern SLUG_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9-]{0,127}$");

    /**
     * 解析并校验模型输出。
     *
     * @param output     模型输出文本
     * @param docId      当前文档 ID
     * @param chunks     当前文档分块列表
     * @param properties 编译限制配置
     * @return 已校验页面草稿
     * @throws WikiCompileException 输出非法或来源无效时抛出
     */
    public WikiCompileDraft parse(String output, long docId, List<DocumentChunk> chunks,
                                  WikiProperties properties) {
        if (output == null || output.isBlank()) {
            throw invalid("模型输出为空");
        }
        JsonNode root;
        try {
            root = MAPPER.readTree(extractJson(output));
        } catch (RuntimeException e) {
            throw new WikiCompileException("COMPILE_INVALID_OUTPUT", "模型输出不是合法 JSON", e);
        }
        if (root == null || !root.isObject()) {
            throw invalid("模型输出必须是 JSON 对象");
        }
        JsonNode pagesNode = root.path("pages");
        if (!pagesNode.isArray() || pagesNode.isEmpty()) {
            throw invalid("模型输出缺少非空 pages 数组");
        }
        if (pagesNode.size() > properties.getMaxPagesPerDocument()) {
            throw invalid("页面数量超过上限：" + properties.getMaxPagesPerDocument());
        }
        Map<Integer, DocumentChunk> chunkByIndex = new LinkedHashMap<>();
        for (DocumentChunk chunk : chunks) {
            if (chunk.chunkIndex() != null) {
                chunkByIndex.put(chunk.chunkIndex(), chunk);
            }
        }
        List<WikiCompileDraftPage> pages = new ArrayList<>();
        Set<String> slugs = new LinkedHashSet<>();
        for (JsonNode pageNode : pagesNode) {
            WikiCompileDraftPage page = parsePage(pageNode, docId, chunkByIndex, properties);
            if (!slugs.add(page.slug())) {
                throw invalid("页面 slug 重复：" + page.slug());
            }
            pages.add(page);
        }
        return new WikiCompileDraft(pages);
    }

    private WikiCompileDraftPage parsePage(JsonNode pageNode, long docId, Map<Integer, DocumentChunk> chunkByIndex,
                                           WikiProperties properties) {
        if (!pageNode.isObject()) {
            throw invalid("页面必须是 JSON 对象");
        }
        String slug = text(pageNode, "slug");
        if (!SLUG_PATTERN.matcher(slug).matches()) {
            throw invalid("页面 slug 非法：" + slug);
        }
        String title = text(pageNode, "title");
        if (title.isBlank() || title.length() > 255) {
            throw invalid("页面标题为空或过长：" + slug);
        }
        String summary = text(pageNode, "summary");
        if (summary.length() > 512) {
            throw invalid("页面摘要过长：" + slug);
        }
        JsonNode claimsNode = pageNode.path("claims");
        if (!claimsNode.isArray() || claimsNode.isEmpty()) {
            throw invalid("页面缺少主张：" + slug);
        }
        if (claimsNode.size() > properties.getMaxClaimsPerPage()) {
            throw invalid("页面主张数量超过上限：" + slug);
        }
        List<WikiClaim> claims = new ArrayList<>();
        Set<String> claimKeys = new LinkedHashSet<>();
        for (JsonNode claimNode : claimsNode) {
            WikiClaim claim = parseClaim(claimNode, docId, slug, chunkByIndex, properties);
            if (!claimKeys.add(claim.key())) {
                continue;
            }
            claims.add(claim);
        }
        List<WikiPageLink> links = parseLinks(pageNode.path("links"), slug, properties);
        return new WikiCompileDraftPage(slug, title, summary, claims, links);
    }

    private WikiClaim parseClaim(JsonNode claimNode, long docId, String slug,
                                 Map<Integer, DocumentChunk> chunkByIndex, WikiProperties properties) {
        if (!claimNode.isObject()) {
            throw invalid("主张必须是 JSON 对象：" + slug);
        }
        String text = text(claimNode, "text");
        if (text.isBlank() || text.length() > properties.getMaxClaimChars()) {
            throw invalid("主张正文为空或过长：" + slug);
        }
        JsonNode sourcesNode = claimNode.path("sources");
        if (!sourcesNode.isArray() || sourcesNode.isEmpty()) {
            throw invalid("主张缺少来源分块：" + slug);
        }
        List<WikiClaimSource> sources = new ArrayList<>();
        Set<Integer> seen = new LinkedHashSet<>();
        for (JsonNode sourceNode : sourcesNode) {
            if (!sourceNode.isNumber()) {
                throw invalid("来源分块序号必须是整数：" + slug);
            }
            int chunkIndex = sourceNode.asInt();
            DocumentChunk chunk = chunkByIndex.get(chunkIndex);
            if (chunk == null) {
                throw invalid("主张引用了不存在的分块 " + chunkIndex + "：" + slug);
            }
            if (seen.add(chunkIndex)) {
                sources.add(new WikiClaimSource(docId, chunk.id() == null ? 0L : chunk.id(), chunkIndex,
                        chunk.pageNo(), chunk.headingPath()));
            }
        }
        String key = claimKey(docId, text, sources);
        return new WikiClaim(key, text, sources);
    }

    private List<WikiPageLink> parseLinks(JsonNode linksNode, String slug, WikiProperties properties) {
        if (linksNode.isMissingNode() || linksNode.isNull()) {
            return List.of();
        }
        if (!linksNode.isArray()) {
            throw invalid("links 必须是数组：" + slug);
        }
        if (linksNode.size() > properties.getMaxLinksPerPage()) {
            throw invalid("页面链接数量超过上限：" + slug);
        }
        List<WikiPageLink> links = new ArrayList<>();
        for (JsonNode linkNode : linksNode) {
            if (!linkNode.isObject()) {
                throw invalid("链接必须是 JSON 对象：" + slug);
            }
            String targetSlug = text(linkNode, "targetSlug");
            if (!SLUG_PATTERN.matcher(targetSlug).matches()) {
                throw invalid("链接目标 slug 非法：" + targetSlug);
            }
            if (targetSlug.equals(slug)) {
                throw invalid("页面不能链接自身：" + slug);
            }
            String relation = text(linkNode, "relation");
            if (relation.isBlank()) {
                relation = "related";
            }
            if (relation.length() > 32) {
                throw invalid("链接关系过长：" + slug);
            }
            links.add(new WikiPageLink(targetSlug, relation));
        }
        return links;
    }

    private String extractJson(String output) {
        String trimmed = output.trim();
        if (trimmed.startsWith("```")) {
            int firstLine = trimmed.indexOf('\n');
            if (firstLine >= 0) {
                trimmed = trimmed.substring(firstLine + 1);
            }
            int fence = trimmed.lastIndexOf("```");
            if (fence >= 0) {
                trimmed = trimmed.substring(0, fence);
            }
            trimmed = trimmed.trim();
        }
        if (!trimmed.startsWith("{")) {
            int start = trimmed.indexOf('{');
            int end = trimmed.lastIndexOf('}');
            if (start >= 0 && end > start) {
                trimmed = trimmed.substring(start, end + 1);
            }
        }
        return trimmed;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return "";
        }
        return value.asString().trim();
    }

    private String claimKey(long docId, String text, List<WikiClaimSource> sources) {
        StringBuilder raw = new StringBuilder();
        raw.append(docId).append('|').append(text);
        for (WikiClaimSource source : sources) {
            raw.append('|').append(source.docId()).append(':').append(source.chunkIndex());
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.toString().getBytes(StandardCharsets.UTF_8));
            return "claim-" + HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private WikiCompileException invalid(String message) {
        return new WikiCompileException("COMPILE_INVALID_OUTPUT", message);
    }
}
