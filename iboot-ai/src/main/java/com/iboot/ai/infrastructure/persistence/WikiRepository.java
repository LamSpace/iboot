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

package com.iboot.ai.infrastructure.persistence;

import com.iboot.ai.domain.wiki.WikiCompileJob;
import com.iboot.ai.domain.wiki.WikiCompileJobStatus;
import com.iboot.ai.domain.wiki.WikiLinkRecord;
import com.iboot.ai.domain.wiki.WikiPage;
import com.iboot.ai.domain.wiki.WikiPageLink;
import com.iboot.ai.domain.wiki.WikiPageRevision;
import com.iboot.ai.domain.wiki.WikiPageSource;
import com.iboot.ai.domain.wiki.WikiPageSourceRow;
import com.iboot.ai.domain.wiki.WikiPageStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Wiki 页面、版本、来源、链接与编译任务仓储。
 *
 * <p>表所有者为 {@code iboot-ai}。页面版本只追加不更新；来源与链接按页面/文档覆盖维护，
 * 编译任务通过行锁认领，保证多实例下同一任务不会并发执行。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Repository
@ConditionalOnProperty(prefix = "iboot.ai.rag", name = "enabled", havingValue = "true", matchIfMissing = true)
public class WikiRepository {

    private static final String PAGE_COLUMNS = "id, kb_id, slug, title, status, latest_revision_no, "
            + "published_revision_no, published_by, published_at, create_time, update_time";

    private static final String REVISION_COLUMNS = "id, page_id, revision_no, title, summary, body, claims_json, "
            + "links_json, model, prompt_version, prompt_tokens, completion_tokens, rollback_from_revision_id, "
            + "created_by, create_time";

    private static final String JOB_COLUMNS = "id, kb_id, doc_id, trigger_type, status, attempts, next_attempt_at, "
            + "error_code, error_message, prompt_tokens, completion_tokens, create_time, update_time";

    private final NamedParameterJdbcTemplate namedJdbc;

    private final JdbcTemplate jdbc;

    /**
     * 创建仓储。
     *
     * @param namedJdbc 命名参数 JDBC 模板
     * @param jdbc      普通 JDBC 模板
     */
    public WikiRepository(NamedParameterJdbcTemplate namedJdbc, JdbcTemplate jdbc) {
        this.namedJdbc = namedJdbc;
        this.jdbc = jdbc;
    }

    /**
     * 新建 Wiki 页面。
     *
     * @param kbId             知识库 ID
     * @param slug             页面 slug
     * @param title            页面标题
     * @param status           初始状态
     * @param latestRevisionNo 最新版本号
     * @return 页面 ID
     */
    public long insertPage(long kbId, String slug, String title, WikiPageStatus status, int latestRevisionNo) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        namedJdbc.update("""
                INSERT INTO ai_wiki_page (kb_id, slug, title, status, latest_revision_no)
                VALUES (:kbId, :slug, :title, :status, :latestRevisionNo)
                """, new MapSqlParameterSource()
                .addValue("kbId", kbId)
                .addValue("slug", slug)
                .addValue("title", title)
                .addValue("status", status.name())
                .addValue("latestRevisionNo", latestRevisionNo), keyHolder, new String[]{"id"});
        return keyHolder.getKey().longValue();
    }

    /**
     * 按 ID 查询未删除页面。
     *
     * @param id 页面 ID
     * @return 页面；不存在或已删除时为空
     */
    public Optional<WikiPage> findPage(long id) {
        return namedJdbc.query("SELECT " + PAGE_COLUMNS + " FROM ai_wiki_page WHERE id = :id AND deleted = 0",
                Map.of("id", id), this::mapPage).stream().findFirst();
    }

    /**
     * 按知识库与 slug 查询未删除页面。
     *
     * @param kbId 知识库 ID
     * @param slug 页面 slug
     * @return 页面；不存在时为空
     */
    public Optional<WikiPage> findActivePageBySlug(long kbId, String slug) {
        return namedJdbc.query("SELECT " + PAGE_COLUMNS
                        + " FROM ai_wiki_page WHERE kb_id = :kbId AND slug = :slug AND deleted = 0",
                Map.of("kbId", kbId, "slug", slug), this::mapPage).stream().findFirst();
    }

    /**
     * 查询知识库下全部未删除页面。
     *
     * @param kbId 知识库 ID
     * @return 页面列表
     */
    public List<WikiPage> findPagesByKb(long kbId) {
        return namedJdbc.query("SELECT " + PAGE_COLUMNS
                        + " FROM ai_wiki_page WHERE kb_id = :kbId AND deleted = 0 ORDER BY id",
                Map.of("kbId", kbId), this::mapPage);
    }

    /**
     * 按状态筛选知识库下的未删除页面。
     *
     * @param kbId   知识库 ID
     * @param status 状态；为空时不过滤
     * @return 页面列表
     */
    public List<WikiPage> findPagesByKb(long kbId, WikiPageStatus status) {
        if (status == null) {
            return findPagesByKb(kbId);
        }
        return namedJdbc.query("SELECT " + PAGE_COLUMNS
                        + " FROM ai_wiki_page WHERE kb_id = :kbId AND status = :status AND deleted = 0 ORDER BY id",
                Map.of("kbId", kbId, "status", status.name()), this::mapPage);
    }

    /**
     * 查询引用指定文档的未删除页面。
     *
     * @param docId 文档 ID
     * @return 页面列表
     */
    public List<WikiPage> findPagesBySourceDoc(long docId) {
        return namedJdbc.query("SELECT DISTINCT p.id, p.kb_id, p.slug, p.title, p.status, p.latest_revision_no, "
                        + "p.published_revision_no, p.published_by, p.published_at, p.create_time, p.update_time "
                        + "FROM ai_wiki_page p JOIN ai_wiki_page_source s ON s.page_id = p.id "
                        + "WHERE s.doc_id = :docId AND p.deleted = 0 ORDER BY p.id",
                Map.of("docId", docId), this::mapPage);
    }

    /**
     * 查询全部已发布页面。
     *
     * @return 已发布页面列表
     */
    public List<WikiPage> findPublishedPages() {
        return jdbc.query("SELECT " + PAGE_COLUMNS
                + " FROM ai_wiki_page WHERE status = 'PUBLISHED' AND deleted = 0 ORDER BY id", this::mapPage);
    }

    /**
     * 查询已发布页面及其全部来源文档的权限归属。
     *
     * @return 页面来源行
     */
    public List<WikiPageSourceRow> findPublishedPageSources() {
        return jdbc.query("""
                SELECT p.id AS page_id, p.kb_id, d.id AS doc_id, d.owner_user_id, d.owner_dept_id
                FROM ai_wiki_page p
                JOIN ai_wiki_page_source s ON s.page_id = p.id
                JOIN ai_document d ON d.id = s.doc_id AND d.deleted = 0
                WHERE p.status = 'PUBLISHED' AND p.deleted = 0
                ORDER BY p.id, d.id
                """, (rs, rowNum) -> new WikiPageSourceRow(
                rs.getLong("page_id"),
                rs.getLong("kb_id"),
                rs.getLong("doc_id"),
                rs.getLong("owner_user_id"),
                rs.getLong("owner_dept_id")));
    }

    /**
     * 查询单个页面的全部来源文档权限归属（包含已逻辑删除文档的空归属，用于失败关闭）。
     *
     * @param pageId 页面 ID
     * @return 来源归属行
     */
    public List<WikiPageSourceRow> findPageSourceRows(long pageId) {
        return namedJdbc.query("""
                SELECT p.id AS page_id, p.kb_id, s.doc_id,
                       COALESCE(d.owner_user_id, 0) AS owner_user_id,
                       COALESCE(d.owner_dept_id, 0) AS owner_dept_id
                FROM ai_wiki_page p
                JOIN ai_wiki_page_source s ON s.page_id = p.id
                LEFT JOIN ai_document d ON d.id = s.doc_id AND d.deleted = 0
                WHERE p.id = :pageId AND p.deleted = 0
                ORDER BY s.doc_id, s.chunk_index
                """, Map.of("pageId", pageId), (rs, rowNum) -> new WikiPageSourceRow(
                rs.getLong("page_id"),
                rs.getLong("kb_id"),
                rs.getLong("doc_id"),
                rs.getLong("owner_user_id"),
                rs.getLong("owner_dept_id")));
    }

    /**
     * 更新页面的最新版本号与标题。
     *
     * @param pageId   页面 ID
     * @param revision 最新版本号
     * @param title    最新标题
     */
    public void updateLatestRevision(long pageId, int revision, String title) {
        namedJdbc.update("""
                UPDATE ai_wiki_page SET latest_revision_no = :revision, title = :title
                WHERE id = :pageId AND deleted = 0
                """, new MapSqlParameterSource()
                .addValue("pageId", pageId)
                .addValue("revision", revision)
                .addValue("title", title));
    }

    /**
     * 标记页面已发布。
     *
     * @param pageId       页面 ID
     * @param revisionNo   发布版本号
     * @param title        发布标题
     * @param publishedBy  发布操作人
     * @param publishedAt  发布时间
     */
    public void markPublished(long pageId, int revisionNo, String title, Long publishedBy,
                              LocalDateTime publishedAt) {
        namedJdbc.update("""
                UPDATE ai_wiki_page
                SET status = 'PUBLISHED', published_revision_no = :revisionNo, title = :title,
                    published_by = :publishedBy, published_at = :publishedAt
                WHERE id = :pageId AND deleted = 0
                """, new MapSqlParameterSource()
                .addValue("pageId", pageId)
                .addValue("revisionNo", revisionNo)
                .addValue("title", title)
                .addValue("publishedBy", publishedBy)
                .addValue("publishedAt", publishedAt));
    }

    /**
     * 将页面标记为陈旧。
     *
     * @param pageId 页面 ID
     */
    public void markStale(long pageId) {
        namedJdbc.update("UPDATE ai_wiki_page SET status = 'STALE' WHERE id = :pageId AND deleted = 0",
                Map.of("pageId", pageId));
    }

    /**
     * 将引用指定文档的全部页面标记为陈旧。
     *
     * @param docId 文档 ID
     */
    public void markStaleBySourceDoc(long docId) {
        namedJdbc.update("""
                UPDATE ai_wiki_page p
                JOIN ai_wiki_page_source s ON s.page_id = p.id
                SET p.status = 'STALE'
                WHERE s.doc_id = :docId AND p.deleted = 0 AND p.status <> 'STALE'
                """, Map.of("docId", docId));
    }

    /**
     * 逻辑删除页面。
     *
     * @param pageId 页面 ID
     */
    public void softDeletePage(long pageId) {
        jdbc.update("UPDATE ai_wiki_page SET deleted = id, status = 'STALE' WHERE id = ? AND deleted = 0", pageId);
    }

    /**
     * 逻辑删除知识库下全部页面。
     *
     * @param kbId 知识库 ID
     */
    public void softDeletePagesByKb(long kbId) {
        jdbc.update("UPDATE ai_wiki_page SET deleted = id, status = 'STALE' WHERE kb_id = ? AND deleted = 0", kbId);
    }

    /**
     * 统计各状态页面数量。
     *
     * @return 状态到数量的映射
     */
    public Map<WikiPageStatus, Integer> countPagesByStatus() {
        Map<WikiPageStatus, Integer> counts = new EnumMap<>(WikiPageStatus.class);
        for (WikiPageStatus status : WikiPageStatus.values()) {
            counts.put(status, 0);
        }
        jdbc.query("SELECT status, COUNT(*) AS cnt FROM ai_wiki_page WHERE deleted = 0 GROUP BY status",
                rs -> {
                    counts.put(WikiPageStatus.valueOf(rs.getString("status")), rs.getInt("cnt"));
                });
        return counts;
    }

    /**
     * 追加页面版本。
     *
     * @return 版本 ID
     */
    public long insertRevision(long pageId, int revisionNo, String title, String summary, String body,
                               String claimsJson, String linksJson, String model, String promptVersion,
                               int promptTokens, int completionTokens, Long rollbackFromRevisionId,
                               Long createdBy) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        namedJdbc.update("""
                INSERT INTO ai_wiki_page_revision (page_id, revision_no, title, summary, body, claims_json,
                                                   links_json, model, prompt_version, prompt_tokens,
                                                   completion_tokens, rollback_from_revision_id, created_by)
                VALUES (:pageId, :revisionNo, :title, :summary, :body, :claimsJson, :linksJson, :model,
                        :promptVersion, :promptTokens, :completionTokens, :rollbackFromRevisionId, :createdBy)
                """, new MapSqlParameterSource()
                .addValue("pageId", pageId)
                .addValue("revisionNo", revisionNo)
                .addValue("title", title)
                .addValue("summary", summary)
                .addValue("body", body)
                .addValue("claimsJson", claimsJson)
                .addValue("linksJson", linksJson)
                .addValue("model", model)
                .addValue("promptVersion", promptVersion)
                .addValue("promptTokens", promptTokens)
                .addValue("completionTokens", completionTokens)
                .addValue("rollbackFromRevisionId", rollbackFromRevisionId)
                .addValue("createdBy", createdBy), keyHolder, new String[]{"id"});
        return keyHolder.getKey().longValue();
    }

    /**
     * 查询指定版本。
     *
     * @param pageId     页面 ID
     * @param revisionNo 版本号
     * @return 页面版本；不存在时为空
     */
    public Optional<WikiPageRevision> findRevision(long pageId, int revisionNo) {
        return namedJdbc.query("SELECT " + REVISION_COLUMNS
                        + " FROM ai_wiki_page_revision WHERE page_id = :pageId AND revision_no = :revisionNo",
                Map.of("pageId", pageId, "revisionNo", revisionNo), this::mapRevision).stream().findFirst();
    }

    /**
     * 查询页面最新版本。
     *
     * @param pageId 页面 ID
     * @return 最新版本；不存在时为空
     */
    public Optional<WikiPageRevision> findLatestRevision(long pageId) {
        return namedJdbc.query("SELECT " + REVISION_COLUMNS
                        + " FROM ai_wiki_page_revision WHERE page_id = :pageId "
                        + "ORDER BY revision_no DESC LIMIT 1",
                Map.of("pageId", pageId), this::mapRevision).stream().findFirst();
    }

    /**
     * 查询页面全部版本（新到旧）。
     *
     * @param pageId 页面 ID
     * @return 版本列表
     */
    public List<WikiPageRevision> findRevisions(long pageId) {
        return namedJdbc.query("SELECT " + REVISION_COLUMNS
                        + " FROM ai_wiki_page_revision WHERE page_id = :pageId ORDER BY revision_no DESC",
                Map.of("pageId", pageId), this::mapRevision);
    }

    /**
     * 用当前文档来源分块替换页面中该文档的来源集合。
     *
     * @param pageId       页面 ID
     * @param docId        文档 ID
     * @param chunkIndexes 当前文档新来源分块序号
     */
    public void replacePageSourcesForDoc(long pageId, long docId, List<Integer> chunkIndexes) {
        namedJdbc.update("DELETE FROM ai_wiki_page_source WHERE page_id = :pageId AND doc_id = :docId",
                Map.of("pageId", pageId, "docId", docId));
        if (chunkIndexes == null || chunkIndexes.isEmpty()) {
            return;
        }
        Set<Integer> distinct = new LinkedHashSet<>(chunkIndexes);
        List<Object[]> batch = new ArrayList<>();
        for (Integer chunkIndex : distinct) {
            if (chunkIndex != null) {
                batch.add(new Object[]{pageId, docId, chunkIndex});
            }
        }
        if (!batch.isEmpty()) {
            jdbc.batchUpdate("INSERT IGNORE INTO ai_wiki_page_source (page_id, doc_id, chunk_index) "
                    + "VALUES (?, ?, ?)", batch);
        }
    }

    /**
     * 删除指定文档在所有页面中的来源记录。
     *
     * @param docId 文档 ID
     */
    public void deletePageSourcesByDoc(long docId) {
        jdbc.update("DELETE FROM ai_wiki_page_source WHERE doc_id = ?", docId);
    }

    /**
     * 查询页面来源分块。
     *
     * @param pageId 页面 ID
     * @return 来源列表
     */
    public List<WikiPageSource> findSourcesByPage(long pageId) {
        return jdbc.query("SELECT page_id, doc_id, chunk_index FROM ai_wiki_page_source "
                + "WHERE page_id = ? ORDER BY doc_id, chunk_index", (rs, rowNum) -> new WikiPageSource(
                rs.getLong("page_id"), rs.getLong("doc_id"), rs.getInt("chunk_index")), pageId);
    }

    /**
     * 替换页面出链，并在同知识库内解析已知目标页面。
     *
     * @param pageId 页面 ID
     * @param kbId   知识库 ID
     * @param links  链接草稿
     */
    public void replaceOutgoingLinks(long pageId, long kbId, List<WikiPageLink> links) {
        namedJdbc.update("DELETE FROM ai_wiki_link WHERE from_page_id = :pageId", Map.of("pageId", pageId));
        if (links == null || links.isEmpty()) {
            return;
        }
        Set<String> dedupe = new LinkedHashSet<>();
        for (WikiPageLink link : links) {
            if (link == null || link.targetSlug() == null || link.targetSlug().isBlank()) {
                continue;
            }
            String relation = link.relation() == null || link.relation().isBlank() ? "related" : link.relation();
            String key = link.targetSlug() + "|" + relation;
            if (!dedupe.add(key)) {
                continue;
            }
            Long targetPageId = findActivePageBySlug(kbId, link.targetSlug()).map(WikiPage::id).orElse(null);
            namedJdbc.update("""
                    INSERT INTO ai_wiki_link (from_page_id, target_slug, target_page_id, relation)
                    VALUES (:pageId, :targetSlug, :targetPageId, :relation)
                    """, new MapSqlParameterSource()
                    .addValue("pageId", pageId)
                    .addValue("targetSlug", link.targetSlug())
                    .addValue("targetPageId", targetPageId)
                    .addValue("relation", relation));
        }
    }

    /**
     * 回填指向指定 slug 的未解析入链。
     *
     * @param kbId     知识库 ID
     * @param slug     目标页面 slug
     * @param pageId   目标页面 ID
     */
    public void resolveIncomingLinks(long kbId, String slug, long pageId) {
        namedJdbc.update("""
                UPDATE ai_wiki_link l
                JOIN ai_wiki_page p ON p.id = l.from_page_id
                SET l.target_page_id = :pageId
                WHERE p.kb_id = :kbId AND p.deleted = 0 AND l.target_slug = :slug
                  AND l.target_page_id IS NULL AND l.from_page_id <> :pageId
                """, new MapSqlParameterSource()
                .addValue("pageId", pageId)
                .addValue("kbId", kbId)
                .addValue("slug", slug));
    }

    /**
     * 查询页面出链。
     *
     * @param pageId 页面 ID
     * @return 出链列表
     */
    public List<WikiLinkRecord> findOutgoingLinks(long pageId) {
        return jdbc.query("SELECT id, from_page_id, target_slug, target_page_id, relation "
                        + "FROM ai_wiki_link WHERE from_page_id = ? ORDER BY id",
                (rs, rowNum) -> mapLink(rs), pageId);
    }

    /**
     * 查询页面反链。
     *
     * @param pageId 页面 ID
     * @return 反链列表
     */
    public List<WikiLinkRecord> findBacklinks(long pageId) {
        return jdbc.query("SELECT id, from_page_id, target_slug, target_page_id, relation "
                        + "FROM ai_wiki_link WHERE target_page_id = ? ORDER BY id",
                (rs, rowNum) -> mapLink(rs), pageId);
    }

    /**
     * 新建编译任务。
     *
     * @param kbId        知识库 ID
     * @param docId       文档 ID
     * @param triggerType 触发来源
     * @return 任务 ID
     */
    public long insertCompileJob(long kbId, long docId, String triggerType) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        namedJdbc.update("""
                INSERT INTO ai_wiki_compile_job (kb_id, doc_id, trigger_type, status)
                VALUES (:kbId, :docId, :triggerType, 'PENDING')
                """, new MapSqlParameterSource()
                .addValue("kbId", kbId)
                .addValue("docId", docId)
                .addValue("triggerType", triggerType), keyHolder, new String[]{"id"});
        return keyHolder.getKey().longValue();
    }

    /**
     * 查询文档当前活动（待处理/处理中）编译任务。
     *
     * @param docId 文档 ID
     * @return 活动任务；不存在时为空
     */
    public Optional<WikiCompileJob> findActiveCompileJob(long docId) {
        return namedJdbc.query("SELECT " + JOB_COLUMNS
                        + " FROM ai_wiki_compile_job WHERE doc_id = :docId "
                        + "AND status IN ('PENDING', 'RUNNING') ORDER BY id DESC LIMIT 1",
                Map.of("docId", docId), this::mapJob).stream().findFirst();
    }

    /**
     * 查询编译任务。
     *
     * @param id 任务 ID
     * @return 任务；不存在时为空
     */
    public Optional<WikiCompileJob> findCompileJob(long id) {
        return namedJdbc.query("SELECT " + JOB_COLUMNS + " FROM ai_wiki_compile_job WHERE id = :id",
                Map.of("id", id), this::mapJob).stream().findFirst();
    }

    /**
     * 认领可执行编译任务。
     *
     * <p>使用 {@code FOR UPDATE SKIP LOCKED}，调用方必须在事务中执行。
     *
     * @param now         当前时间
     * @param staleBefore 处理中任务失效时间
     * @param maxAttempts 最大尝试次数
     * @param limit       最大数量
     * @return 可认领任务
     */
    public List<WikiCompileJob> findClaimableJobs(LocalDateTime now, LocalDateTime staleBefore, int maxAttempts,
                                                  int limit) {
        return namedJdbc.query("SELECT " + JOB_COLUMNS + """
                         FROM ai_wiki_compile_job
                         WHERE (status = 'PENDING' AND (next_attempt_at IS NULL OR next_attempt_at <= :now))
                            OR (status = 'RUNNING' AND update_time < :staleBefore)
                            OR (status = 'FAILED' AND attempts < :maxAttempts
                                AND next_attempt_at IS NOT NULL AND next_attempt_at <= :now)
                         ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED
                        """, new MapSqlParameterSource()
                        .addValue("now", now)
                        .addValue("staleBefore", staleBefore)
                        .addValue("maxAttempts", maxAttempts)
                        .addValue("limit", limit), this::mapJob);
    }

    /**
     * 标记任务处理中并累加尝试次数。
     *
     * @param id  任务 ID
     * @param now 当前时间
     * @return 是否认领成功
     */
    public boolean markJobRunning(long id, LocalDateTime now) {
        return namedJdbc.update("""
                UPDATE ai_wiki_compile_job
                SET status = 'RUNNING', attempts = attempts + 1, update_time = :now
                WHERE id = :id AND status IN ('PENDING', 'RUNNING', 'FAILED')
                """, new MapSqlParameterSource().addValue("id", id).addValue("now", now)) > 0;
    }

    /**
     * 标记任务完成并记录 token。
     *
     * @param id               任务 ID
     * @param promptTokens     输入 token
     * @param completionTokens 输出 token
     */
    public void markJobCompleted(long id, int promptTokens, int completionTokens) {
        namedJdbc.update("""
                UPDATE ai_wiki_compile_job
                SET status = 'COMPLETED', error_code = NULL, error_message = NULL, next_attempt_at = NULL,
                    prompt_tokens = prompt_tokens + :promptTokens,
                    completion_tokens = completion_tokens + :completionTokens, update_time = :now
                WHERE id = :id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("promptTokens", promptTokens)
                .addValue("completionTokens", completionTokens)
                .addValue("now", LocalDateTime.now()));
    }

    /**
     * 标记任务失败并记录重试时间与已消耗 token。
     *
     * @param id               任务 ID
     * @param errorCode        失败原因码
     * @param errorMessage     失败说明
     * @param nextAttemptAt    下次尝试时间
     * @param promptTokens     输入 token
     * @param completionTokens 输出 token
     */
    public void markJobFailed(long id, String errorCode, String errorMessage, LocalDateTime nextAttemptAt,
                              int promptTokens, int completionTokens) {
        namedJdbc.update("""
                UPDATE ai_wiki_compile_job
                SET status = 'FAILED', error_code = :errorCode, error_message = :errorMessage,
                    next_attempt_at = :nextAttemptAt, prompt_tokens = prompt_tokens + :promptTokens,
                    completion_tokens = completion_tokens + :completionTokens, update_time = :now
                WHERE id = :id
                """, new MapSqlParameterSource()
                        .addValue("id", id)
                        .addValue("errorCode", errorCode)
                        .addValue("errorMessage", errorMessage)
                        .addValue("nextAttemptAt", nextAttemptAt)
                        .addValue("promptTokens", promptTokens)
                        .addValue("completionTokens", completionTokens)
                        .addValue("now", LocalDateTime.now()));
    }

    /**
     * 查询知识库编译任务列表。
     *
     * @param kbId   知识库 ID
     * @param status 状态；为空时不过滤
     * @return 任务列表（新到旧）
     */
    public List<WikiCompileJob> findCompileJobsByKb(long kbId, WikiCompileJobStatus status) {
        if (status == null) {
            return namedJdbc.query("SELECT " + JOB_COLUMNS
                    + " FROM ai_wiki_compile_job WHERE kb_id = :kbId ORDER BY id DESC LIMIT 100",
                    Map.of("kbId", kbId), this::mapJob);
        }
        return namedJdbc.query("SELECT " + JOB_COLUMNS
                        + " FROM ai_wiki_compile_job WHERE kb_id = :kbId AND status = :status "
                        + "ORDER BY id DESC LIMIT 100",
                Map.of("kbId", kbId, "status", status.name()), this::mapJob);
    }

    private WikiPage mapPage(ResultSet rs, int rowNum) throws SQLException {
        return new WikiPage(
                rs.getLong("id"),
                rs.getLong("kb_id"),
                rs.getString("slug"),
                rs.getString("title"),
                WikiPageStatus.valueOf(rs.getString("status")),
                rs.getInt("latest_revision_no"),
                rs.getObject("published_revision_no", Integer.class),
                rs.getObject("published_by", Long.class),
                rs.getObject("published_at", LocalDateTime.class),
                rs.getObject("create_time", LocalDateTime.class),
                rs.getObject("update_time", LocalDateTime.class));
    }

    private WikiPageRevision mapRevision(ResultSet rs, int rowNum) throws SQLException {
        return new WikiPageRevision(
                rs.getLong("id"),
                rs.getLong("page_id"),
                rs.getInt("revision_no"),
                rs.getString("title"),
                rs.getString("summary"),
                rs.getString("body"),
                rs.getString("claims_json"),
                rs.getString("links_json"),
                rs.getString("model"),
                rs.getString("prompt_version"),
                rs.getInt("prompt_tokens"),
                rs.getInt("completion_tokens"),
                rs.getObject("rollback_from_revision_id", Long.class),
                rs.getObject("created_by", Long.class),
                rs.getObject("create_time", LocalDateTime.class));
    }

    private WikiCompileJob mapJob(ResultSet rs, int rowNum) throws SQLException {
        return new WikiCompileJob(
                rs.getLong("id"),
                rs.getLong("kb_id"),
                rs.getLong("doc_id"),
                rs.getString("trigger_type"),
                WikiCompileJobStatus.valueOf(rs.getString("status")),
                rs.getInt("attempts"),
                rs.getObject("next_attempt_at", LocalDateTime.class),
                rs.getString("error_code"),
                rs.getString("error_message"),
                rs.getInt("prompt_tokens"),
                rs.getInt("completion_tokens"),
                rs.getObject("create_time", LocalDateTime.class),
                rs.getObject("update_time", LocalDateTime.class));
    }

    private WikiLinkRecord mapLink(ResultSet rs) throws SQLException {
        return new WikiLinkRecord(
                rs.getLong("id"),
                rs.getLong("from_page_id"),
                rs.getString("target_slug"),
                rs.getObject("target_page_id", Long.class),
                rs.getString("relation"));
    }
}
