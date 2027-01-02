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

package com.iboot.ai.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * LLM Wiki 知识编译与检索配置。
 *
 * <p>绑定 {@code iboot.ai.wiki.*}；默认关闭时不影响既有 RAG 行为。编译任务按文档增量执行，
 * 输入输出与页面数量均有上限，避免单次编译 token 与耗时不可控。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = "iboot.ai.wiki")
public class WikiProperties {

    /**
     * 是否启用 Wiki 编译与检索。
     */
    private boolean enabled = false;

    /**
     * Wiki 页面索引名称。
     */
    private String indexName = "iboot-wiki-page-v1";

    /**
     * Wiki 页面检索返回数量。
     */
    private int topK = 3;

    /**
     * Wiki 单路检索候选数量。
     */
    private int candidateK = 20;

    /**
     * Wiki 检索 RRF 排名常数。
     */
    private int rankConstant = 60;

    /**
     * 编译任务轮询间隔毫秒数。
     */
    private long pollIntervalMs = 5000L;

    /**
     * 处理中任务失效分钟数。
     */
    private long staleMinutes = 15L;

    /**
     * 编译任务最大尝试次数。
     */
    private int maxAttempts = 3;

    /**
     * 单篇文档编译输入最大字符数。
     */
    private int maxInputChars = 12000;

    /**
     * 单篇文档单次编译最大页面数。
     */
    private int maxPagesPerDocument = 12;

    /**
     * 单页面最大主张数。
     */
    private int maxClaimsPerPage = 30;

    /**
     * 单页面最大链接数。
     */
    private int maxLinksPerPage = 20;

    /**
     * 单条主张最大字符数。
     */
    private int maxClaimChars = 600;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getIndexName() {
        return indexName;
    }

    public void setIndexName(String indexName) {
        this.indexName = indexName;
    }

    public int getTopK() {
        return topK;
    }

    public void setTopK(int topK) {
        this.topK = topK;
    }

    public int getCandidateK() {
        return candidateK;
    }

    public void setCandidateK(int candidateK) {
        this.candidateK = candidateK;
    }

    public int getRankConstant() {
        return rankConstant;
    }

    public void setRankConstant(int rankConstant) {
        this.rankConstant = rankConstant;
    }

    public long getPollIntervalMs() {
        return pollIntervalMs;
    }

    public void setPollIntervalMs(long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs;
    }

    public long getStaleMinutes() {
        return staleMinutes;
    }

    public void setStaleMinutes(long staleMinutes) {
        this.staleMinutes = staleMinutes;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public int getMaxInputChars() {
        return maxInputChars;
    }

    public void setMaxInputChars(int maxInputChars) {
        this.maxInputChars = maxInputChars;
    }

    public int getMaxPagesPerDocument() {
        return maxPagesPerDocument;
    }

    public void setMaxPagesPerDocument(int maxPagesPerDocument) {
        this.maxPagesPerDocument = maxPagesPerDocument;
    }

    public int getMaxClaimsPerPage() {
        return maxClaimsPerPage;
    }

    public void setMaxClaimsPerPage(int maxClaimsPerPage) {
        this.maxClaimsPerPage = maxClaimsPerPage;
    }

    public int getMaxLinksPerPage() {
        return maxLinksPerPage;
    }

    public void setMaxLinksPerPage(int maxLinksPerPage) {
        this.maxLinksPerPage = maxLinksPerPage;
    }

    public int getMaxClaimChars() {
        return maxClaimChars;
    }

    public void setMaxClaimChars(int maxClaimChars) {
        this.maxClaimChars = maxClaimChars;
    }

    /**
     * 数据目录被清空前的配置合法性检查。
     *
     * @throws IllegalStateException 配置非法时抛出
     */
    public void validate() {
        if (indexName == null || indexName.isBlank()) {
            throw new IllegalStateException("iboot.ai.wiki.index-name 不能为空");
        }
        if (topK <= 0 || candidateK <= 0 || rankConstant <= 0 || maxAttempts <= 0
                || maxInputChars <= 0 || maxPagesPerDocument <= 0 || maxClaimsPerPage <= 0
                || maxLinksPerPage <= 0 || maxClaimChars <= 0) {
            throw new IllegalStateException("iboot.ai.wiki 的检索与编译限制必须为正数");
        }
    }
}
