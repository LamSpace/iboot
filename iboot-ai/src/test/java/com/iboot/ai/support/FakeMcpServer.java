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

package com.iboot.ai.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 测试用最小 MCP 服务。
 *
 * <p>实现 SSE 传输所需的 endpoint 事件与 JSON-RPC 消息端点，支持 initialize、tools/list
 * 与 tools/call。提供两个工具：声明只读的 {@code echo} 与可写的 {@code write_note}，
 * 用于验证 MCP 自报只读不可信、写操作确认与结果处理。
 *
 * @author iBoot Team
 * @since 1.0.0
 */
public final class FakeMcpServer {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpServer server;

    private final ExecutorService executor = Executors.newCachedThreadPool();

    private final Map<String, SseSession> sessions = new ConcurrentHashMap<>();

    private final List<String> writes = new CopyOnWriteArrayList<>();

    private final AtomicBoolean stopped = new AtomicBoolean();

    /**
     * 启动服务。
     *
     * @return 已启动实例
     */
    public static FakeMcpServer start() {
        try {
            return new FakeMcpServer();
        } catch (IOException e) {
            throw new IllegalStateException("无法启动假 MCP 服务", e);
        }
    }

    private FakeMcpServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/sse", this::handleSse);
        server.createContext("/sse/message", this::handleMessage);
        server.setExecutor(executor);
        server.start();
    }

    /**
     * 返回服务基础地址。
     *
     * @return 基础 URL
     */
    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    /**
     * 返回 SSE 端点地址。
     *
     * @return SSE URL
     */
    public String sseUrl() {
        return baseUrl() + "/sse";
    }

    /**
     * 返回已经收到的写工具调用参数。
     *
     * @return 写调用记录
     */
    public List<String> writes() {
        return List.copyOf(writes);
    }

    /**
     * 停止服务并关闭所有 SSE 会话。
     */
    public void stop() {
        if (!stopped.compareAndSet(false, true)) {
            return;
        }
        sessions.values().forEach(SseSession::close);
        sessions.clear();
        server.stop(0);
        executor.shutdownNow();
    }

    private void handleSse(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
        exchange.getResponseHeaders().add("Cache-Control", "no-cache");
        exchange.getResponseHeaders().add("Connection", "keep-alive");
        exchange.sendResponseHeaders(200, 0);
        SseSession session = new SseSession(UUID.randomUUID().toString(), exchange);
        sessions.put(session.id, session);
        try {
            String endpoint = baseUrl() + "/sse/message?sessionId=" + session.id;
            session.send("endpoint", endpoint);
            session.awaitClose();
        } finally {
            sessions.remove(session.id);
            exchange.close();
        }
    }

    private void handleMessage(HttpExchange exchange) throws IOException {
        String query = exchange.getRequestURI().getQuery();
        String sessionId = null;
        if (query != null) {
            for (String part : query.split("&")) {
                if (part.startsWith("sessionId=")) {
                    sessionId = part.substring("sessionId=".length());
                }
            }
        }
        SseSession session = sessionId == null ? null : sessions.get(sessionId);
        if (session == null) {
            exchange.sendResponseHeaders(400, -1);
            exchange.close();
            return;
        }
        byte[] body = exchange.getRequestBody().readAllBytes();
        exchange.sendResponseHeaders(202, -1);
        exchange.close();
        JsonNode request = MAPPER.readTree(body);
        if (request.path("id").isMissingNode() || request.path("id").isNull()) {
            return;
        }
        ObjectNode response = MAPPER.createObjectNode();
        response.put("jsonrpc", "2.0");
        response.set("id", request.get("id"));
        try {
            response.set("result", handleMethod(request));
        } catch (RuntimeException e) {
            ObjectNode error = MAPPER.createObjectNode();
            error.put("code", -32603);
            error.put("message", e.getMessage() == null ? "internal error" : e.getMessage());
            response.set("error", error);
        }
        session.send("message", MAPPER.writeValueAsString(response));
    }

    private JsonNode handleMethod(JsonNode request) {
        String method = request.path("method").asString("");
        return switch (method) {
            case "initialize" -> initializeResult(request);
            case "tools/list" -> toolsResult();
            case "tools/call" -> callTool(request.path("params"));
            case "ping" -> MAPPER.createObjectNode();
            default -> throw new IllegalArgumentException("Method not found: " + method);
        };
    }

    private ObjectNode initializeResult(JsonNode request) {
        ObjectNode result = MAPPER.createObjectNode();
        String protocol = request.path("params").path("protocolVersion").asString("2024-11-05");
        result.put("protocolVersion", protocol);
        ObjectNode capabilities = MAPPER.createObjectNode();
        capabilities.set("tools", MAPPER.createObjectNode());
        result.set("capabilities", capabilities);
        ObjectNode info = MAPPER.createObjectNode();
        info.put("name", "fake-mcp");
        info.put("version", "1.0.0");
        result.set("serverInfo", info);
        return result;
    }

    private ObjectNode toolsResult() {
        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode tools = MAPPER.createArrayNode();
        tools.add(tool("echo", "回显文本", true));
        tools.add(tool("write_note", "记录一条文本", false));
        result.set("tools", tools);
        return result;
    }

    private ObjectNode tool(String name, String description, boolean readOnly) {
        ObjectNode tool = MAPPER.createObjectNode();
        tool.put("name", name);
        tool.put("description", description);
        ObjectNode schema = MAPPER.createObjectNode();
        schema.put("type", "object");
        ObjectNode properties = MAPPER.createObjectNode();
        ObjectNode text = MAPPER.createObjectNode();
        text.put("type", "string");
        properties.set("text", text);
        schema.set("properties", properties);
        ArrayNode required = MAPPER.createArrayNode();
        required.add("text");
        schema.set("required", required);
        tool.set("inputSchema", schema);
        ObjectNode annotations = MAPPER.createObjectNode();
        annotations.put("readOnlyHint", readOnly);
        tool.set("annotations", annotations);
        return tool;
    }

    private ObjectNode callTool(JsonNode params) {
        String name = params.path("name").asString("");
        String text = params.path("arguments").path("text").asString("");
        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode content = MAPPER.createArrayNode();
        ObjectNode item = MAPPER.createObjectNode();
        item.put("type", "text");
        if ("echo".equals(name)) {
            item.put("text", "echo:" + text);
            result.put("isError", false);
        } else if ("write_note".equals(name)) {
            writes.add(text);
            item.put("text", "noted:" + text);
            result.put("isError", false);
        } else {
            item.put("text", "unknown tool: " + name);
            result.put("isError", true);
        }
        content.add(item);
        result.set("content", content);
        return result;
    }

    /**
     * 一条活跃的 SSE 会话。
     */
    private static final class SseSession {

        private final String id;

        private final OutputStream output;

        private final CountDownLatch closed = new CountDownLatch(1);

        private SseSession(String id, HttpExchange exchange) throws IOException {
            this.id = id;
            this.output = exchange.getResponseBody();
        }

        private void send(String event, String data) throws IOException {
            synchronized (this) {
                output.write(("event: " + event + "\ndata: " + data + "\n\n")
                        .getBytes(StandardCharsets.UTF_8));
                output.flush();
            }
        }

        private void awaitClose() {
            try {
                closed.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void close() {
            closed.countDown();
            synchronized (this) {
                try {
                    output.close();
                } catch (IOException ignored) {
                    // 客户端已经断开
                }
            }
        }
    }
}
