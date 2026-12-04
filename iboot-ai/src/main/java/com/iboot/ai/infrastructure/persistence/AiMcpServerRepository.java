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

import com.iboot.ai.domain.mcp.McpServer;
import com.iboot.ai.domain.mcp.McpToolDescriptor;
import com.iboot.ai.domain.mcp.McpTransport;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * MCP 服务仓储。
 *
 * <p>使用 Spring JDBC 访问 {@code ai_mcp_server}；配置与工具发现快照分别写入，刷新失败只更新
 * 最近检查时间与错误，不覆盖上一次成功的工具快照。令牌不在此层出现。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
@Repository
@ConditionalOnProperty(prefix = "iboot.ai.mcp", name = "enabled", havingValue = "true")
public class AiMcpServerRepository {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String COLUMNS = "id, name, url, transport, enabled, headers_json, auth_header_name, "
            + "auth_env_var, auth_prefix, allowed_tools_json, read_only_tools_json, tools_json, tools_updated_at, "
            + "last_check_at, last_error, request_timeout_seconds, created_by, create_time, update_time";

    private static final RowMapper<McpServer> MAPPER_ROW = (rs, rowNum) -> new McpServer(
            rs.getLong("id"),
            rs.getString("name"),
            rs.getString("url"),
            McpTransport.valueOf(rs.getString("transport")),
            rs.getInt("enabled") == 1,
            readStringMap(rs.getString("headers_json")),
            rs.getString("auth_header_name"),
            rs.getString("auth_env_var"),
            rs.getString("auth_prefix"),
            readStringSet(rs.getString("allowed_tools_json")),
            readStringSet(rs.getString("read_only_tools_json")),
            readTools(rs.getString("tools_json")),
            toLocalDateTime(rs.getTimestamp("tools_updated_at")),
            toLocalDateTime(rs.getTimestamp("last_check_at")),
            rs.getString("last_error"),
            rs.getInt("request_timeout_seconds"),
            rs.getString("created_by"),
            toLocalDateTime(rs.getTimestamp("create_time")),
            toLocalDateTime(rs.getTimestamp("update_time")));

    private final JdbcTemplate jdbc;

    /**
     * 创建仓储。
     *
     * @param jdbc JDBC 模板
     */
    public AiMcpServerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 查询全部未删除服务。
     *
     * @return 服务列表
     */
    public List<McpServer> findAll() {
        return jdbc.query("SELECT " + COLUMNS + " FROM ai_mcp_server WHERE deleted = 0 ORDER BY id", MAPPER_ROW);
    }

    /**
     * 查询启用的服务。
     *
     * @return 启用服务列表
     */
    public List<McpServer> findEnabled() {
        return jdbc.query("SELECT " + COLUMNS + " FROM ai_mcp_server WHERE enabled = 1 AND deleted = 0"
                + " ORDER BY id", MAPPER_ROW);
    }

    /**
     * 按主键查询服务。
     *
     * @param id 服务 ID
     * @return 服务，不存在时为空
     */
    public Optional<McpServer> findById(long id) {
        List<McpServer> found = jdbc.query(
                "SELECT " + COLUMNS + " FROM ai_mcp_server WHERE id = ? AND deleted = 0", MAPPER_ROW, id);
        return found.stream().findFirst();
    }

    /**
     * 新建服务。
     *
     * @param server    服务配置
     * @param createdBy 创建人
     * @return 新记录 ID
     */
    public long insert(McpServer server, String createdBy) {
        KeyHolder keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    INSERT INTO ai_mcp_server (name, url, transport, enabled, headers_json, auth_header_name,
                                               auth_env_var, auth_prefix, allowed_tools_json,
                                               read_only_tools_json, request_timeout_seconds, created_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, server.name());
            statement.setString(2, server.url());
            statement.setString(3, server.transport().name());
            statement.setInt(4, server.enabled() ? 1 : 0);
            statement.setString(5, writeStringMap(server.headers()));
            statement.setString(6, server.authHeaderName());
            statement.setString(7, server.authEnvVar());
            statement.setString(8, server.authPrefix());
            statement.setString(9, writeStringSet(server.allowedTools()));
            statement.setString(10, writeStringSet(server.readOnlyTools()));
            statement.setInt(11, server.requestTimeoutSeconds());
            statement.setString(12, createdBy);
            return statement;
        }, keys);
        Number key = keys.getKey();
        return key == null ? 0L : key.longValue();
    }

    /**
     * 更新服务配置。
     *
     * @param id     服务 ID
     * @param server 服务配置
     * @return 影响行数
     */
    public int update(long id, McpServer server) {
        return jdbc.update("""
                UPDATE ai_mcp_server SET name = ?, url = ?, transport = ?, enabled = ?, headers_json = ?,
                       auth_header_name = ?, auth_env_var = ?, auth_prefix = ?, allowed_tools_json = ?,
                       read_only_tools_json = ?, request_timeout_seconds = ?
                WHERE id = ? AND deleted = 0
                """, server.name(), server.url(), server.transport().name(), server.enabled() ? 1 : 0,
                writeStringMap(server.headers()), server.authHeaderName(), server.authEnvVar(),
                server.authPrefix(), writeStringSet(server.allowedTools()),
                writeStringSet(server.readOnlyTools()), server.requestTimeoutSeconds(), id);
    }

    /**
     * 写入一次成功的工具发现结果。
     *
     * @param id             服务 ID
     * @param tools          工具快照
     * @param toolsUpdatedAt 快照时间
     * @param checkedAt      检查时间
     * @return 影响行数
     */
    public int updateDiscovery(long id, List<McpToolDescriptor> tools, LocalDateTime toolsUpdatedAt,
                               LocalDateTime checkedAt) {
        return jdbc.update("""
                UPDATE ai_mcp_server SET tools_json = ?, tools_updated_at = ?, last_check_at = ?,
                       last_error = NULL
                WHERE id = ? AND deleted = 0
                """, writeTools(tools), Timestamp.valueOf(toolsUpdatedAt), Timestamp.valueOf(checkedAt), id);
    }

    /**
     * 记录一次检查失败，保留上一次成功的工具快照。
     *
     * @param id        服务 ID
     * @param checkedAt 检查时间
     * @param error     错误原因
     * @return 影响行数
     */
    public int markCheckFailed(long id, LocalDateTime checkedAt, String error) {
        return jdbc.update("""
                UPDATE ai_mcp_server SET last_check_at = ?, last_error = ?
                WHERE id = ? AND deleted = 0
                """, Timestamp.valueOf(checkedAt), truncate(error), id);
    }

    /**
     * 逻辑删除服务。
     *
     * @param id 服务 ID
     * @return 影响行数
     */
    public int softDelete(long id) {
        return jdbc.update("UPDATE ai_mcp_server SET deleted = id, enabled = 0 WHERE id = ? AND deleted = 0", id);
    }

    private static String writeStringMap(Map<String, String> map) {
        if (map == null || map.isEmpty()) {
            return null;
        }
        ObjectNode node = MAPPER.createObjectNode();
        map.forEach(node::put);
        return MAPPER.writeValueAsString(node);
    }

    private static Map<String, String> readStringMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        Map<String, String> values = new LinkedHashMap<>();
        JsonNode node = MAPPER.readTree(json);
        node.properties().forEach(entry -> values.put(entry.getKey(), entry.getValue().asString()));
        return values;
    }

    private static String writeStringSet(Set<String> set) {
        if (set == null || set.isEmpty()) {
            return null;
        }
        ArrayNode node = MAPPER.createArrayNode();
        set.forEach(node::add);
        return MAPPER.writeValueAsString(node);
    }

    private static Set<String> readStringSet(String json) {
        if (json == null || json.isBlank()) {
            return Set.of();
        }
        Set<String> values = new LinkedHashSet<>();
        JsonNode node = MAPPER.readTree(json);
        node.forEach(item -> values.add(item.asString()));
        return values;
    }

    private static String writeTools(List<McpToolDescriptor> tools) {
        ArrayNode array = MAPPER.createArrayNode();
        for (McpToolDescriptor tool : tools) {
            ObjectNode node = MAPPER.createObjectNode();
            node.put("name", tool.name());
            node.put("description", tool.description());
            node.set("inputSchema", MAPPER.valueToTree(tool.inputSchema()));
            array.add(node);
        }
        return MAPPER.writeValueAsString(array);
    }

    @SuppressWarnings("unchecked")
    private static List<McpToolDescriptor> readTools(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        List<McpToolDescriptor> tools = new ArrayList<>();
        JsonNode node = MAPPER.readTree(json);
        node.forEach(item -> tools.add(new McpToolDescriptor(
                item.path("name").asString(),
                item.path("description").asString(""),
                MAPPER.convertValue(item.path("inputSchema"), Map.class))));
        return tools;
    }

    private static String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() > 500 ? error.substring(0, 500) : error;
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }
}
