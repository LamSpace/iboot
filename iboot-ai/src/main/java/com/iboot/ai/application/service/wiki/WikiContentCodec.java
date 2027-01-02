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

import com.iboot.ai.domain.wiki.WikiClaim;
import com.iboot.ai.domain.wiki.WikiClaimSource;
import com.iboot.ai.domain.wiki.WikiPageLink;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Wiki 内容序列化与正文渲染。
 *
 * <p>主张与链接使用固定 JSON 结构持久化；正文只由已校验主张渲染，按来源文档分组展示，
 * 不接收自由文本，保证页面内容可逐条回溯到源文档与分块。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Component
public class WikiContentCodec {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * 序列化主张列表。
     *
     * @param claims 主张列表
     * @return claims JSON
     */
    public String claimsToJson(List<WikiClaim> claims) {
        ArrayNode array = MAPPER.createArrayNode();
        for (WikiClaim claim : claims) {
            ObjectNode node = array.addObject();
            node.put("key", claim.key());
            node.put("text", claim.text());
            ArrayNode sources = node.putArray("sources");
            for (WikiClaimSource source : claim.sources()) {
                ObjectNode sourceNode = sources.addObject();
                sourceNode.put("docId", source.docId());
                sourceNode.put("chunkId", source.chunkId());
                sourceNode.put("chunkIndex", source.chunkIndex());
                if (source.pageNo() == null) {
                    sourceNode.putNull("pageNo");
                } else {
                    sourceNode.put("pageNo", source.pageNo());
                }
                if (source.headingPath() == null) {
                    sourceNode.putNull("headingPath");
                } else {
                    sourceNode.put("headingPath", source.headingPath());
                }
            }
        }
        return MAPPER.writeValueAsString(array);
    }

    /**
     * 反序列化主张列表。
     *
     * @param json claims JSON
     * @return 主张列表
     */
    public List<WikiClaim> claimsFromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        JsonNode root = MAPPER.readTree(json);
        List<WikiClaim> claims = new ArrayList<>();
        if (!root.isArray()) {
            return List.of();
        }
        for (JsonNode node : root) {
            List<WikiClaimSource> sources = new ArrayList<>();
            for (JsonNode sourceNode : node.path("sources")) {
                sources.add(new WikiClaimSource(
                        sourceNode.path("docId").asLong(),
                        sourceNode.path("chunkId").asLong(),
                        sourceNode.path("chunkIndex").asInt(),
                        sourceNode.hasNonNull("pageNo") ? sourceNode.path("pageNo").asInt() : null,
                        sourceNode.hasNonNull("headingPath") ? sourceNode.path("headingPath").asString() : null));
            }
            claims.add(new WikiClaim(node.path("key").asString(), node.path("text").asString(), sources));
        }
        return claims;
    }

    /**
     * 序列化页面链接。
     *
     * @param links 链接列表
     * @return links JSON
     */
    public String linksToJson(List<WikiPageLink> links) {
        ArrayNode array = MAPPER.createArrayNode();
        for (WikiPageLink link : links) {
            ObjectNode node = array.addObject();
            node.put("targetSlug", link.targetSlug());
            node.put("relation", link.relation());
        }
        return MAPPER.writeValueAsString(array);
    }

    /**
     * 反序列化页面链接。
     *
     * @param json links JSON
     * @return 链接列表
     */
    public List<WikiPageLink> linksFromJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        JsonNode root = MAPPER.readTree(json);
        if (!root.isArray()) {
            return List.of();
        }
        List<WikiPageLink> links = new ArrayList<>();
        for (JsonNode node : root) {
            links.add(new WikiPageLink(node.path("targetSlug").asString(), node.path("relation").asString()));
        }
        return links;
    }

    /**
     * 由已校验主张渲染正文。
     *
     * @param claims        主张列表
     * @param titleResolver 文档标题解析函数
     * @return Markdown 正文
     */
    public String renderBody(List<WikiClaim> claims, Function<Long, String> titleResolver) {
        Map<Long, List<WikiClaim>> byDoc = new LinkedHashMap<>();
        for (WikiClaim claim : claims) {
            long docId = claim.sources().isEmpty() ? 0L : claim.sources().getFirst().docId();
            byDoc.computeIfAbsent(docId, key -> new ArrayList<>()).add(claim);
        }
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Long, List<WikiClaim>> entry : byDoc.entrySet()) {
            String title = titleResolver == null ? null : titleResolver.apply(entry.getKey());
            if (title == null || title.isBlank()) {
                title = "文档 " + entry.getKey();
            }
            builder.append("## ").append(title).append('\n');
            for (WikiClaim claim : entry.getValue()) {
                builder.append("- ").append(claim.text());
                if (!claim.sources().isEmpty()) {
                    WikiClaimSource source = claim.sources().getFirst();
                    builder.append(" [").append(source.docId()).append(':').append(source.chunkIndex()).append(']');
                }
                builder.append('\n');
            }
            builder.append('\n');
        }
        return builder.toString().trim();
    }
}
