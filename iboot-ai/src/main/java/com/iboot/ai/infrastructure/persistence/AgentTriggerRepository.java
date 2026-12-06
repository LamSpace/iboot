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

import com.iboot.ai.domain.agent.AgentTriggerRecord;
import com.iboot.ai.domain.agent.AgentTriggerStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 声明式触发运行仓储。
 *
 * <p>使用 Spring JDBC 访问 {@code ai_agent_trigger_run}；{@code event_id} 唯一约束承担幂等，
 * 重复插入时由调用方捕获并回查已有记录。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Repository
@ConditionalOnProperty(prefix = "iboot.ai.agent.triggers", name = "enabled", havingValue = "true")
public class AgentTriggerRepository {

    private static final String COLUMNS = "id, event_id, source, event, source_ref, agent_id, user_id, "
            + "principal_type, principal_id, run_id, status, result_text, error_code, create_time, finished_at";

    private final JdbcTemplate jdbc;

    /**
     * 创建仓储。
     *
     * @param jdbc JDBC 模板
     */
    public AgentTriggerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 插入一次触发记录。
     *
     * @param record 触发记录；{@code id} 与时间由数据库生成
     * @return 触发 ID
     */
    public long insert(AgentTriggerRecord record) {
        String sql = """
                INSERT INTO ai_agent_trigger_run (event_id, source, event, source_ref, agent_id, user_id,
                       principal_type, principal_id, run_id, status, result_text, error_code)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        PreparedStatementCreator creator = connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, record.eventId());
            statement.setString(2, record.source());
            statement.setString(3, record.event());
            statement.setString(4, record.sourceRef());
            statement.setLong(5, record.agentId());
            statement.setLong(6, record.userId());
            statement.setString(7, record.principalType() == null ? "user" : record.principalType());
            if (record.principalId() == null) {
                statement.setNull(8, Types.VARCHAR);
            } else {
                statement.setString(8, record.principalId());
            }
            if (record.runId() == null) {
                statement.setNull(9, Types.BIGINT);
            } else {
                statement.setLong(9, record.runId());
            }
            statement.setString(10, record.status().name());
            statement.setString(11, record.resultText());
            statement.setString(12, record.errorCode());
            return statement;
        };
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(creator, keyHolder);
        Number key = keyHolder.getKey();
        return key == null ? 0L : key.longValue();
    }

    /**
     * 按幂等键查询。
     *
     * @param eventId 幂等键
     * @return 触发记录
     */
    public Optional<AgentTriggerRecord> findByEventId(String eventId) {
        return first(jdbc.query("SELECT " + COLUMNS + " FROM ai_agent_trigger_run WHERE event_id = ?",
                rowMapper(), eventId));
    }

    /**
     * 按 ID 查询。
     *
     * @param id 触发 ID
     * @return 触发记录
     */
    public Optional<AgentTriggerRecord> findById(long id) {
        return first(jdbc.query("SELECT " + COLUMNS + " FROM ai_agent_trigger_run WHERE id = ?",
                rowMapper(), id));
    }

    /**
     * 按运行 ID 查询。
     *
     * @param runId 智能体运行 ID
     * @return 触发记录
     */
    public Optional<AgentTriggerRecord> findByRunId(long runId) {
        return first(jdbc.query("SELECT " + COLUMNS + " FROM ai_agent_trigger_run WHERE run_id = ?",
                rowMapper(), runId));
    }

    /**
     * 按来源与业务引用查询，限定发起用户。
     *
     * @param source    来源
     * @param sourceRef 业务引用
     * @param userId    发起用户
     * @return 触发记录列表，按创建时间倒序
     */
    public List<AgentTriggerRecord> findBySourceRef(String source, String sourceRef, long userId) {
        return findBySourceRef(source, sourceRef, userId, false);
    }

    /**
     * 按来源与业务引用查询，可选择包含任务来源的服务主体记录。
     *
     * @param source         来源
     * @param sourceRef      业务引用
     * @param userId         发起用户
     * @param includeService 是否包含 {@code source=job} 的服务主体记录
     * @return 触发记录列表，按创建时间倒序
     */
    public List<AgentTriggerRecord> findBySourceRef(String source, String sourceRef, long userId,
                                                    boolean includeService) {
        if (!includeService) {
            return jdbc.query("SELECT " + COLUMNS + " FROM ai_agent_trigger_run "
                            + "WHERE source = ? AND source_ref = ? AND user_id = ? ORDER BY create_time DESC",
                    rowMapper(), source, sourceRef, userId);
        }
        return jdbc.query("SELECT " + COLUMNS + " FROM ai_agent_trigger_run "
                        + "WHERE source = ? AND source_ref = ? AND (user_id = ? "
                        + "OR (principal_type = 'service' AND source = 'job')) ORDER BY create_time DESC",
                rowMapper(), source, sourceRef, userId);
    }

    /**
     * 标记运行已启动。
     *
     * @param id    触发 ID
     * @param runId 智能体运行 ID
     * @return 更新行数
     */
    public int markRunning(long id, long runId) {
        return jdbc.update("UPDATE ai_agent_trigger_run SET status = ?, run_id = ? WHERE id = ? AND status = ?",
                AgentTriggerStatus.RUNNING.name(), runId, id, AgentTriggerStatus.RECEIVED.name());
    }

    /**
     * 标记运行结束。
     *
     * @param id         触发 ID
     * @param status     终态
     * @param resultText 结果文本
     * @param errorCode  失败原因码
     * @return 更新行数
     */
    public int markFinished(long id, AgentTriggerStatus status, String resultText, String errorCode) {
        return jdbc.update("UPDATE ai_agent_trigger_run SET status = ?, result_text = ?, error_code = ?, "
                        + "finished_at = ? WHERE id = ?",
                status.name(), resultText, errorCode, Timestamp.valueOf(LocalDateTime.now()), id);
    }

    private Optional<AgentTriggerRecord> first(List<AgentTriggerRecord> records) {
        return records.stream().findFirst();
    }

    private RowMapper<AgentTriggerRecord> rowMapper() {
        return (ResultSet rs, int rowNum) -> new AgentTriggerRecord(
                rs.getLong("id"),
                rs.getString("event_id"),
                rs.getString("source"),
                rs.getString("event"),
                rs.getString("source_ref"),
                rs.getLong("agent_id"),
                rs.getLong("user_id"),
                rs.getString("principal_type"),
                rs.getString("principal_id"),
                rs.getObject("run_id", Long.class),
                AgentTriggerStatus.valueOf(rs.getString("status")),
                rs.getString("result_text"),
                rs.getString("error_code"),
                toLocalDateTime(rs.getTimestamp("create_time")),
                toLocalDateTime(rs.getTimestamp("finished_at")));
    }

    private LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
