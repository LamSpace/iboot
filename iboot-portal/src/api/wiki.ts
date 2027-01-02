import { useUserStore } from "../stores/user";

/**
 * Wiki 知识编译审阅接口。
 *
 * AI 服务返回原生 JSON，不经过 admin 的 CloudEvents 包装，因此这里使用 fetch。
 */

const BASE = "/iboot/ai";

export type WikiPageStatus = "DRAFT" | "PUBLISHED" | "STALE";
export type WikiCompileJobStatus = "PENDING" | "RUNNING" | "COMPLETED" | "FAILED";

export interface WikiPageSummary {
  id: number;
  kbId: number;
  slug: string;
  title: string;
  status: WikiPageStatus;
  latestRevisionNo: number;
  publishedRevisionNo?: number;
  publishedBy?: number;
  publishedAt?: string;
  updateTime?: string;
}

export interface WikiClaimSource {
  docId: number;
  docTitle?: string;
  chunkId: number;
  chunkIndex: number;
  pageNo?: number;
  headingPath?: string;
}

export interface WikiClaim {
  key: string;
  text: string;
  sources: WikiClaimSource[];
}

export interface WikiLink {
  targetSlug: string;
  targetPageId?: number;
  targetTitle?: string;
  relation: string;
}

export interface WikiBacklink {
  pageId: number;
  slug: string;
  title: string;
  relation: string;
}

export interface WikiRevision {
  revisionNo: number;
  title: string;
  summary?: string;
  body?: string;
  model?: string;
  promptVersion?: string;
  promptTokens: number;
  completionTokens: number;
  rollbackFromRevisionId?: number;
  createdBy?: number;
  createTime?: string;
}

export interface WikiPageDetail {
  page: WikiPageSummary;
  latestRevision?: WikiRevision;
  body?: string;
  claims: WikiClaim[];
  outgoingLinks: WikiLink[];
  backlinks: WikiBacklink[];
  revisions: WikiRevision[];
}

export interface WikiCompileJob {
  id: number;
  kbId: number;
  docId: number;
  triggerType: string;
  status: WikiCompileJobStatus;
  attempts: number;
  nextAttemptAt?: string;
  errorCode?: string;
  errorMessage?: string;
  promptTokens: number;
  completionTokens: number;
  createTime?: string;
  updateTime?: string;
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
 * 查询当前用户可见的 Wiki 页面。
 * @param kbId 知识库 ID，可选
 * @param status 页面状态，可选
 */
export function listWikiPages(kbId?: number, status?: WikiPageStatus): Promise<WikiPageSummary[]> {
  const params = new URLSearchParams();
  if (kbId) {
    params.set("kbId", String(kbId));
  }
  if (status) {
    params.set("status", status);
  }
  const query = params.toString();
  return request<WikiPageSummary[]>(`/wiki/pages${query ? `?${query}` : ""}`);
}

/**
 * 查询 Wiki 页面详情。
 * @param id 页面 ID
 */
export function getWikiPage(id: number): Promise<WikiPageDetail> {
  return request<WikiPageDetail>(`/wiki/pages/${id}`);
}

/**
 * 发布 Wiki 页面版本。
 * @param id 页面 ID
 * @param revisionNo 待发布版本号，可选
 */
export function publishWikiPage(id: number, revisionNo?: number): Promise<WikiPageSummary> {
  return request<WikiPageSummary>(`/wiki/pages/${id}/publish`, {
    method: "POST",
    body: JSON.stringify(revisionNo ? { revisionNo } : {}),
  });
}

/**
 * 回滚 Wiki 页面到历史版本。
 * @param id 页面 ID
 * @param revisionNo 目标版本号
 */
export function rollbackWikiPage(id: number, revisionNo: number): Promise<WikiPageSummary> {
  return request<WikiPageSummary>(`/wiki/pages/${id}/rollback`, {
    method: "POST",
    body: JSON.stringify({ revisionNo }),
  });
}

/**
 * 查询 Wiki 编译任务。
 * @param kbId 知识库 ID，可选
 * @param status 任务状态，可选
 */
export function listWikiCompileJobs(
  kbId?: number,
  status?: WikiCompileJobStatus,
): Promise<WikiCompileJob[]> {
  const params = new URLSearchParams();
  if (kbId) {
    params.set("kbId", String(kbId));
  }
  if (status) {
    params.set("status", status);
  }
  const query = params.toString();
  return request<WikiCompileJob[]>(`/wiki/compile-jobs${query ? `?${query}` : ""}`);
}

/**
 * 按文档手动触发 Wiki 重编译。
 * @param docId 文档 ID
 */
export function recompileWikiDocument(docId: number): Promise<WikiCompileJob> {
  return request<WikiCompileJob>(`/wiki/documents/${docId}/recompile`, { method: "POST" });
}
