import { useUserStore } from "../stores/user";

/**
 * MCP 服务管理接口。
 *
 * AI 服务返回原生 JSON，不经过 admin 的 CloudEvents 包装，因此这里使用 fetch。
 */

const BASE = "/iboot/ai";

export type McpTransport = "SSE" | "STREAMABLE_HTTP";

export interface McpTool {
  name: string;
  description?: string;
  inputSchema: Record<string, unknown>;
}

export interface McpServer {
  id: number;
  name: string;
  url: string;
  transport: McpTransport;
  enabled: boolean;
  headers: Record<string, string>;
  authHeaderName?: string;
  authEnvVar?: string;
  authPrefix?: string;
  allowedTools: string[];
  readOnlyTools: string[];
  tools: McpTool[];
  toolCount: number;
  toolsUpdatedAt?: string;
  lastCheckAt?: string;
  lastError?: string;
  reachable: boolean;
  requestTimeoutSeconds: number;
  createTime?: string;
  updateTime?: string;
}

export interface McpServerPayload {
  name: string;
  url: string;
  transport: McpTransport;
  enabled: boolean;
  headers: Record<string, string>;
  authHeaderName?: string;
  authEnvVar?: string;
  authPrefix?: string;
  allowedTools: string[];
  readOnlyTools: string[];
  requestTimeoutSeconds: number;
}

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  const userStore = useUserStore();
  const headers = new Headers(options.headers);
  headers.set("Authorization", `Bearer ${userStore.token}`);
  headers.set("Content-Type", "application/json");
  const response = await fetch(BASE + path, { ...options, headers });
  if (!response.ok) {
    const body = await response.json().catch(() => ({}));
    throw new Error(body.message || `HTTP ${response.status}`);
  }
  if (response.status === 204) {
    return undefined as T;
  }
  const text = await response.text();
  return text ? (JSON.parse(text) as T) : (undefined as T);
}

/**
 * 查询全部 MCP 服务。
 */
export function listMcpServers(): Promise<McpServer[]> {
  return request<McpServer[]>("/mcp/servers");
}

/**
 * 查询单个 MCP 服务。
 * @param id 服务 ID
 */
export function getMcpServer(id: number): Promise<McpServer> {
  return request<McpServer>(`/mcp/servers/${id}`);
}

/**
 * 查询最近一次工具快照。
 * @param id 服务 ID
 */
export function getMcpTools(id: number): Promise<McpTool[]> {
  return request<McpTool[]>(`/mcp/servers/${id}/tools`);
}

/**
 * 新建 MCP 服务。
 * @param payload 配置
 */
export function createMcpServer(payload: McpServerPayload): Promise<McpServer> {
  return request<McpServer>("/mcp/servers", {
    method: "POST",
    body: JSON.stringify(payload),
  });
}

/**
 * 更新 MCP 服务。
 * @param id 服务 ID
 * @param payload 配置
 */
export function updateMcpServer(id: number, payload: McpServerPayload): Promise<McpServer> {
  return request<McpServer>(`/mcp/servers/${id}`, {
    method: "PUT",
    body: JSON.stringify(payload),
  });
}

/**
 * 删除 MCP 服务。
 * @param id 服务 ID
 */
export function deleteMcpServer(id: number): Promise<void> {
  return request<void>(`/mcp/servers/${id}`, { method: "DELETE" });
}

/**
 * 刷新 MCP 服务并返回最新状态。
 * @param id 服务 ID
 */
export function refreshMcpServer(id: number): Promise<McpServer> {
  return request<McpServer>(`/mcp/servers/${id}/refresh`, { method: "POST" });
}
