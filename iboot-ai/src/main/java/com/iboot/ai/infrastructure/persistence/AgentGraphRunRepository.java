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

import com.iboot.ai.domain.agentgraph.AgentGraphNodeState;
import com.iboot.ai.domain.agentgraph.AgentGraphRun;
import com.iboot.ai.domain.agentgraph.AgentGraphRunStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 智能体图运行仓储。
 *
 * <p>使用 Spring JDBC 访问 {@code ai_agent_graph_run}；节点状态与输出分别保存为 JSON。
 * 状态迁移通过带条件的 UPDATE 完成，避免并发确认或恢复时重复执行。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Repository
@ConditionalOnProperty(prefix = "iboot.ai.agent", name = {"enabled", "graph.enabled"}, havingValue = "true")
public class AgentGraphRunRepository {

    private static final String COLUMNS = "id, graph_name, user_id, input_text, status, current_node, "
            + "nodes_json, outputs_json, pending_tool, pending_args_json, pending_args_digest, "
            + "pending_expires_at, max_attempts, error_code, create_time, update_time, finished_at";

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final TypeReference<Map<String, AgentGraphNodeState>> NODES_TYPE =
            new TypeReference<>() {
            };

    private static final TypeReference<Map<String, String>> OUTPUTS_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;

    /**
     * 创建仓储。
     *
     * @param jdbc JDBC 模板
     */
    public AgentGraphRunRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 新建图运行。
     *
     * @param run 图运行
     * @return 运行 ID
     */
    public long insert(AgentGraphRun run) {
        String sql = """
                INSERT INTO ai_agent_graph_run (graph_name, user_id, input_text, status, current_node,
                       nodes_json, outputs_json, pending_tool, pending_args_json, pending_args_digest,
                       pending_expires_at, max_attempts)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        String nodesJson = nodesJson(run);
        String outputsJson = outputsJson(run);
        PreparedStatementCreator creator = connection -> {
            PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, run.graphName());
            statement.setLong(2, run.userId());
            statement.setString(3, run.inputText());
            statement.setString(4, run.status().name());
            statement.setString(5, run.currentNode());
            statement.setString(6, nodesJson);
            statement.setString(7, outputsJson);
            statement.setString(8, run.pendingTool());
            statement.setString(9, run.pendingArgsJson());
            statement.setString(10, run.pendingArgsDigest());
            statement.setObject(11, timestamp(run.pendingExpiresAt()), Types.TIMESTAMP);
            statement.setInt(12, run.maxAttempts());
            return statement;
        };
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(creator, keyHolder);
        Number key = keyHolder.getKey();
        return key == null ? 0L : key.longValue();
    }

    /**
     * 按 ID 查询运行。
     *
     * @param id 运行 ID
     * @return 运行
     */
    public Optional<AgentGraphRun> findById(long id) {
        List<AgentGraphRun> found = jdbc.query("SELECT " + COLUMNS + " FROM ai_agent_graph_run WHERE id = ?",
                rowMapper(), id);
        return found.stream().findFirst();
    }

    /**
     * 按 ID 与用户查询运行。
     *
     * @param id     运行 ID
     * @param userId 发起用户
     * @return 运行；不存在或不属于该用户时为空
     */
    public Optional<AgentGraphRun> findByIdAndUser(long id, long userId) {
        List<AgentGraphRun> found = jdbc.query("SELECT " + COLUMNS
                        + " FROM ai_agent_graph_run WHERE id = ? AND user_id = ?",
                rowMapper(), id, userId);
        return found.stream().findFirst();
    }

    /**
     * 保存运行进度并置为运行中。
     *
     * @param run 图运行
     * @return 影响行数；0 表示运行已终态
     */
    public int saveRunning(AgentGraphRun run) {
        return jdbc.update("""
                UPDATE ai_agent_graph_run SET status = 'RUNNING', current_node = ?, nodes_json = ?,
                       outputs_json = ?, pending_tool = NULL, pending_args_json = NULL,
                       pending_args_digest = NULL, pending_expires_at = NULL
                WHERE id = ? AND status IN ('RUNNING', 'EXECUTING')
                """, run.currentNode(), nodesJson(run), outputsJson(run), run.id());
    }

    /**
     * 把运行置为待确认。
     *
     * @param run 图运行
     * @return 影响行数；0 表示状态不满足
     */
    public int markPending(AgentGraphRun run) {
        return jdbc.update("""
                UPDATE ai_agent_graph_run SET status = 'PENDING_APPROVAL', current_node = ?, nodes_json = ?,
                       outputs_json = ?, pending_tool = ?, pending_args_json = ?, pending_args_digest = ?,
                       pending_expires_at = ?
                WHERE id = ? AND status = 'RUNNING'
                """, run.currentNode(), nodesJson(run), outputsJson(run), run.pendingTool(),
                run.pendingArgsJson(), run.pendingArgsDigest(), timestamp(run.pendingExpiresAt()), run.id());
    }

    /**
     * 原子认领待确认运行。
     *
     * @param id     运行 ID
     * @param userId 发起用户
     * @return 影响行数；0 表示状态或归属不满足
     */
    public int claimForApproval(long id, long userId) {
        return jdbc.update("""
                UPDATE ai_agent_graph_run SET status = 'EXECUTING'
                WHERE id = ? AND user_id = ? AND status = 'PENDING_APPROVAL'
                """, id, userId);
    }

    /**
     * 把运行置为完成。
     *
     * @param run 图运行
     * @return 影响行数
     */
    public int markCompleted(AgentGraphRun run) {
        return jdbc.update("""
                UPDATE ai_agent_graph_run SET status = 'COMPLETED', current_node = NULL, nodes_json = ?,
                       outputs_json = ?, pending_tool = NULL, pending_args_json = NULL,
                       pending_args_digest = NULL, pending_expires_at = NULL,
                       finished_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status IN ('RUNNING', 'EXECUTING')
                """, nodesJson(run), outputsJson(run), run.id());
    }

    /**
     * 结束运行（拒绝或失败）。
     *
     * @param run        图运行
     * @param status     终态
     * @param errorCode  失败原因码
     * @return 影响行数
     */
    public int markFinished(AgentGraphRun run, AgentGraphRunStatus status, String errorCode) {
        return jdbc.update("""
                UPDATE ai_agent_graph_run SET status = ?, current_node = ?, nodes_json = ?, outputs_json = ?,
                       error_code = ?, pending_tool = NULL, pending_args_json = NULL,
                       pending_args_digest = NULL, pending_expires_at = NULL,
                       finished_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status IN ('RUNNING', 'EXECUTING', 'PENDING_APPROVAL')
                """, status.name(), run.currentNode(), nodesJson(run), outputsJson(run), errorCode, run.id());
    }

    /**
     * 把已过期的待确认运行置为过期。
     *
     * @param id  运行 ID
     * @param now 当前时间，用于与待确认过期时间比较
     * @return 影响行数
     */
    public int markExpired(long id, LocalDateTime now) {
        return jdbc.update("""
                UPDATE ai_agent_graph_run SET status = 'EXPIRED', error_code = 'approval_expired',
                       pending_tool = NULL, pending_args_json = NULL, pending_args_digest = NULL,
                       pending_expires_at = NULL, finished_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'PENDING_APPROVAL' AND pending_expires_at <= ?
                """, id, timestamp(now));
    }

    /**
     * 把超时的运行或认领置为失败。
     *
     * @param id             运行 ID
     * @param timeoutSeconds 超时秒数
     * @return 影响行数
     */
    public int markStaleFailed(long id, long timeoutSeconds) {
        return jdbc.update("""
                UPDATE ai_agent_graph_run SET status = 'FAILED', error_code = 'execution_timeout',
                       pending_tool = NULL, pending_args_json = NULL, pending_args_digest = NULL,
                       pending_expires_at = NULL, finished_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status IN ('RUNNING', 'EXECUTING')
                  AND update_time < TIMESTAMPADD(SECOND, -?, CURRENT_TIMESTAMP)
                """, id, timeoutSeconds);
    }

    private RowMapper<AgentGraphRun> rowMapper() {
        return (rs, rowNum) -> new AgentGraphRun(
                rs.getLong("id"),
                rs.getString("graph_name"),
                rs.getLong("user_id"),
                rs.getString("input_text"),
                AgentGraphRunStatus.valueOf(rs.getString("status")),
                rs.getString("current_node"),
                nodes(rs.getString("nodes_json")),
                outputs(rs.getString("outputs_json")),
                rs.getString("pending_tool"),
                rs.getString("pending_args_json"),
                rs.getString("pending_args_digest"),
                localDateTime(rs, "pending_expires_at"),
                rs.getInt("max_attempts"),
                rs.getString("error_code"),
                localDateTime(rs, "create_time"),
                localDateTime(rs, "update_time"),
                localDateTime(rs, "finished_at"));
    }

    private Map<String, AgentGraphNodeState> nodes(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        return MAPPER.readValue(json, NODES_TYPE);
    }

    private Map<String, String> outputs(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        return MAPPER.readValue(json, OUTPUTS_TYPE);
    }

    private String nodesJson(AgentGraphRun run) {
        return MAPPER.writeValueAsString(new LinkedHashMap<>(run.nodes()));
    }

    private String outputsJson(AgentGraphRun run) {
        return MAPPER.writeValueAsString(new LinkedHashMap<>(run.outputs()));
    }

    private Timestamp timestamp(LocalDateTime value) {
        return value == null ? null : Timestamp.valueOf(value);
    }

    private LocalDateTime localDateTime(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toLocalDateTime();
    }
}
