import { useUserStore } from "../stores/user";

/**
 * 技能库接口。
 *
 * AI 服务返回原生 JSON，不经过 admin 的 CloudEvents 包装，因此这里使用 fetch。
 */

const BASE = "/iboot/ai";

export type SkillVisibility = "GLOBAL" | "PRIVATE";

export type SkillStatus = "DRAFT" | "PENDING" | "APPROVED" | "REJECTED" | "PUBLISHED" | "SUSPENDED";

export interface Skill {
  id?: number;
  skillId: string;
  name: string;
  description?: string;
  content: string;
  visibility: SkillVisibility;
  ownerId?: number;
  status: SkillStatus;
  builtin: boolean;
  reviewerId?: number;
  reviewedAt?: string;
  reviewComment?: string;
  publisherId?: number;
  publishedAt?: string;
  suspendedBy?: number;
  suspendedAt?: string;
  createTime?: string;
  updateTime?: string;
}

export interface SkillPayload {
  content: string;
  visibility: SkillVisibility;
}

export interface ReviewerAvailability {
  available: boolean;
  reason?: string;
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
 * 查询运行可用技能。
 */
export function listAvailableSkills(): Promise<Skill[]> {
  return request<Skill[]>("/skills/available");
}

/**
 * 查询本人技能。
 */
export function listMySkills(): Promise<Skill[]> {
  return request<Skill[]>("/skills/mine");
}

/**
 * 查询待审核队列。
 */
export function listPendingSkills(): Promise<Skill[]> {
  return request<Skill[]>("/skills/pending");
}

/**
 * 查询全部用户技能。
 */
export function listAllSkills(): Promise<Skill[]> {
  return request<Skill[]>("/skills/all");
}

/**
 * 创建技能。
 * @param payload 技能内容与可见性
 */
export function createSkill(payload: SkillPayload): Promise<Skill> {
  return request<Skill>("/skills", { method: "POST", body: JSON.stringify(payload) });
}

/**
 * 编辑技能内容。
 * @param id 技能 ID
 * @param payload 技能内容与可见性
 */
export function updateSkill(id: number, payload: SkillPayload): Promise<Skill> {
  return request<Skill>(`/skills/${id}`, { method: "PUT", body: JSON.stringify(payload) });
}

/**
 * 删除技能。
 * @param id 技能 ID
 */
export function deleteSkill(id: number): Promise<void> {
  return request<void>(`/skills/${id}`, { method: "DELETE" });
}

/**
 * 提交全局技能审核。
 * @param id 技能 ID
 */
export function submitSkill(id: number): Promise<Skill> {
  return request<Skill>(`/skills/${id}/submit`, { method: "POST" });
}

/**
 * 审核技能。
 * @param id 技能 ID
 * @param approve 是否通过
 * @param comment 审核结论
 */
export function reviewSkill(id: number, approve: boolean, comment?: string): Promise<Skill> {
  return request<Skill>(`/skills/${id}/review`, {
    method: "POST",
    body: JSON.stringify({ approve, comment }),
  });
}

/**
 * 发布已审核技能。
 * @param id 技能 ID
 */
export function publishSkill(id: number): Promise<Skill> {
  return request<Skill>(`/skills/${id}/publish`, { method: "POST" });
}

/**
 * 下架技能。
 * @param id 技能 ID
 */
export function suspendSkill(id: number): Promise<Skill> {
  return request<Skill>(`/skills/${id}/suspend`, { method: "POST" });
}

/**
 * 恢复已下架技能。
 * @param id 技能 ID
 */
export function restoreSkill(id: number): Promise<Skill> {
  return request<Skill>(`/skills/${id}/restore`, { method: "POST" });
}

/**
 * 查询审核人可用性。
 */
export function getReviewerAvailability(): Promise<ReviewerAvailability> {
  return request<ReviewerAvailability>("/skills/reviewer-availability");
}
