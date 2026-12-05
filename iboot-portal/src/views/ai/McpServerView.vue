<template>
  <div class="mcp-server">
    <header class="mcp-server__header">
      <span>{{ t("ai.mcp.title") }}</span>
      <el-button v-if="canManage" type="primary" @click="openCreate">{{ t("ai.mcp.create") }}</el-button>
    </header>

    <el-table v-loading="loading" :data="rows" border>
      <el-table-column prop="name" :label="t('ai.mcp.name')" width="140" />
      <el-table-column prop="url" :label="t('ai.mcp.url')" min-width="220" />
      <el-table-column :label="t('ai.mcp.transport')" width="150">
        <template #default="{ row }">
          {{ t(`ai.mcp.transportValues.${row.transport}`) }}
        </template>
      </el-table-column>
      <el-table-column :label="t('ai.mcp.enabled')" width="90">
        <template #default="{ row }">
          <el-switch v-model="row.enabled" :disabled="!canManage || toggling === row.id"
                     @change="toggle(row)" />
        </template>
      </el-table-column>
      <el-table-column prop="toolCount" :label="t('ai.mcp.toolCount')" width="90" />
      <el-table-column :label="t('ai.mcp.lastCheck')" min-width="170">
        <template #default="{ row }">
          <span :class="{ 'is-error': row.lastError }">
            {{ row.lastCheckAt || "-" }}
          </span>
        </template>
      </el-table-column>
      <el-table-column :label="t('ai.mcp.lastError')" min-width="180">
        <template #default="{ row }">
          <span class="mcp-server__error">{{ row.lastError || "-" }}</span>
        </template>
      </el-table-column>
      <el-table-column :label="t('ai.mcp.actions')" width="220">
        <template #default="{ row }">
          <el-button v-if="canManage" link type="primary" @click="openEdit(row)">
            {{ t("ai.mcp.edit") }}
          </el-button>
          <el-button v-if="canManage" link type="success" @click="refresh(row)">
            {{ t("ai.mcp.refresh") }}
          </el-button>
          <el-button v-if="canManage" link type="danger" @click="remove(row)">
            {{ t("ai.mcp.delete") }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="form.id ? t('ai.mcp.edit') : t('ai.mcp.create')" width="720px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="120px">
        <el-form-item :label="t('ai.mcp.name')" prop="name" required>
          <el-input v-model="form.name" :placeholder="t('ai.mcp.nameHint')" />
        </el-form-item>
        <el-form-item :label="t('ai.mcp.url')" prop="url" required>
          <el-input v-model="form.url" placeholder="https://example.com/sse" />
        </el-form-item>
        <el-form-item :label="t('ai.mcp.transport')" prop="transport" required>
          <el-select v-model="form.transport">
            <el-option value="SSE" :label="t('ai.mcp.transportValues.SSE')" />
            <el-option value="STREAMABLE_HTTP" :label="t('ai.mcp.transportValues.STREAMABLE_HTTP')" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('ai.mcp.enabled')">
          <el-switch v-model="form.enabled" />
        </el-form-item>
        <el-form-item :label="t('ai.mcp.headers')">
          <el-input v-model="form.headersText" type="textarea" :rows="3" :placeholder="t('ai.mcp.headersHint')" />
        </el-form-item>
        <el-form-item :label="t('ai.mcp.authHeader')">
          <el-input v-model="form.authHeaderName" placeholder="Authorization" />
        </el-form-item>
        <el-form-item :label="t('ai.mcp.authEnvVar')">
          <el-input v-model="form.authEnvVar" placeholder="MCP_TOKEN" />
          <p class="mcp-server__hint">{{ t("ai.mcp.authHint") }}</p>
        </el-form-item>
        <el-form-item :label="t('ai.mcp.authPrefix')">
          <el-input v-model="form.authPrefix" placeholder="Bearer " />
        </el-form-item>
        <el-form-item :label="t('ai.mcp.timeout')">
          <el-input-number v-model="form.requestTimeoutSeconds" :min="1" :max="300" />
        </el-form-item>
        <el-form-item :label="t('ai.mcp.allowedTools')">
          <el-select v-model="form.allowedTools" multiple :placeholder="toolPlaceholder" :disabled="!form.tools.length">
            <el-option v-for="tool in form.tools" :key="tool.name" :label="tool.name" :value="tool.name" />
          </el-select>
          <el-button v-if="form.id" class="mcp-server__refresh-tools" link type="primary" @click="refreshTools">
            {{ t("ai.mcp.refreshTools") }}
          </el-button>
        </el-form-item>
        <el-form-item :label="t('ai.mcp.readOnlyTools')">
          <el-select v-model="form.readOnlyTools" multiple :placeholder="t('ai.mcp.readOnlyHint')">
            <el-option v-for="tool in form.allowedTools" :key="tool" :label="tool" :value="tool" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ t("ai.mcp.cancel") }}</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ t("ai.mcp.save") }}</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from "element-plus";
import { useUserStore } from "../../stores/user";
import {
  createMcpServer,
  deleteMcpServer,
  listMcpServers,
  refreshMcpServer,
  updateMcpServer,
  type McpServer,
  type McpServerPayload,
  type McpTool,
  type McpTransport,
} from "../../api/mcp";

const { t } = useI18n();
const userStore = useUserStore();

const canManage = computed(() => userStore.userInfo?.permissions?.includes("ai:mcp:manage") ?? false);
const rows = ref<McpServer[]>([]);
const loading = ref(false);
const saving = ref(false);
const toggling = ref<number>();
const dialogVisible = ref(false);
const formRef = ref<FormInstance>();
const toolPlaceholder = computed(() => (form.tools.length ? t("ai.mcp.allowedHint") : t("ai.mcp.selectToolsFirst")));

const rules: FormRules = {
  name: [{ required: true, whitespace: true, message: t("ai.mcp.nameRequired"), trigger: "blur" }],
  url: [
    { required: true, whitespace: true, message: t("ai.mcp.urlRequired"), trigger: "blur" },
    { pattern: /^https?:\/\//i, message: t("ai.mcp.urlInvalid"), trigger: "blur" },
  ],
  transport: [{ required: true, message: t("ai.mcp.transportRequired"), trigger: "change" }],
};

const form = reactive({
  id: 0,
  name: "",
  url: "",
  transport: "SSE" as McpTransport,
  enabled: true,
  headersText: "{}",
  authHeaderName: "",
  authEnvVar: "",
  authPrefix: "",
  requestTimeoutSeconds: 30,
  allowedTools: [] as string[],
  readOnlyTools: [] as string[],
  tools: [] as McpTool[],
});

onMounted(load);

async function load(): Promise<void> {
  loading.value = true;
  try {
    rows.value = await listMcpServers();
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.mcp.error"));
  } finally {
    loading.value = false;
  }
}

function openCreate(): void {
  Object.assign(form, {
    id: 0,
    name: "",
    url: "",
    transport: "SSE",
    enabled: true,
    headersText: "{}",
    authHeaderName: "",
    authEnvVar: "",
    authPrefix: "",
    requestTimeoutSeconds: 30,
    allowedTools: [],
    readOnlyTools: [],
    tools: [],
  });
  dialogVisible.value = true;
  nextTick(() => formRef.value?.clearValidate());
}

function openEdit(row: McpServer): void {
  Object.assign(form, {
    id: row.id,
    name: row.name,
    url: row.url,
    transport: row.transport,
    enabled: row.enabled,
    headersText: JSON.stringify(row.headers ?? {}, null, 2),
    authHeaderName: row.authHeaderName ?? "",
    authEnvVar: row.authEnvVar ?? "",
    authPrefix: row.authPrefix ?? "",
    requestTimeoutSeconds: row.requestTimeoutSeconds,
    allowedTools: [...row.allowedTools],
    readOnlyTools: [...row.readOnlyTools],
    tools: [...row.tools],
  });
  dialogVisible.value = true;
  nextTick(() => formRef.value?.clearValidate());
}

async function save(): Promise<void> {
  try {
    await formRef.value?.validate();
  } catch {
    return;
  }
  let headers: Record<string, string>;
  try {
    const parsed = JSON.parse(form.headersText || "{}");
    if (typeof parsed !== "object" || Array.isArray(parsed) || parsed === null) {
      throw new Error("invalid");
    }
    headers = parsed as Record<string, string>;
  } catch {
    ElMessage.warning(t("ai.mcp.headersInvalid"));
    return;
  }
  if (form.readOnlyTools.some((tool) => !form.allowedTools.includes(tool))) {
    ElMessage.warning(t("ai.mcp.readOnlyHint"));
    return;
  }
  const payload: McpServerPayload = {
    name: form.name,
    url: form.url,
    transport: form.transport,
    enabled: form.enabled,
    headers,
    authHeaderName: form.authHeaderName || undefined,
    authEnvVar: form.authEnvVar || undefined,
    authPrefix: form.authPrefix || undefined,
    allowedTools: form.allowedTools,
    readOnlyTools: form.readOnlyTools,
    requestTimeoutSeconds: form.requestTimeoutSeconds,
  };
  saving.value = true;
  try {
    const saved = form.id ? await updateMcpServer(form.id, payload) : await createMcpServer(payload);
    dialogVisible.value = false;
    await load();
    if (saved.lastError) {
      ElMessage.warning(saved.lastError);
    } else {
      ElMessage.success(t("ai.mcp.saved"));
    }
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.mcp.error"));
  } finally {
    saving.value = false;
  }
}

async function toggle(row: McpServer): Promise<void> {
  toggling.value = row.id;
  try {
    await updateMcpServer(row.id, payloadOf(row));
    await load();
    ElMessage.success(t("ai.mcp.saved"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.mcp.error"));
    await load();
  } finally {
    toggling.value = undefined;
  }
}

async function refresh(row: McpServer): Promise<void> {
  try {
    const result = await refreshMcpServer(row.id);
    await load();
    if (result.lastError) {
      ElMessage.warning(result.lastError);
    } else {
      ElMessage.success(t("ai.mcp.refreshed"));
    }
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.mcp.error"));
  }
}

async function refreshTools(): Promise<void> {
  if (!form.id) {
    return;
  }
  try {
    const result = await refreshMcpServer(form.id);
    form.tools = [...result.tools];
    form.allowedTools = form.allowedTools.filter((tool) => result.tools.some((item) => item.name === tool));
    form.readOnlyTools = form.readOnlyTools.filter((tool) => form.allowedTools.includes(tool));
    if (result.lastError) {
      ElMessage.warning(result.lastError);
    } else {
      ElMessage.success(t("ai.mcp.refreshed"));
    }
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.mcp.error"));
  }
}

async function remove(row: McpServer): Promise<void> {
  try {
    await ElMessageBox.confirm(t("ai.mcp.deleteConfirm", { name: row.name }),
      t("ai.mcp.title"), { type: "warning" });
  } catch {
    return;
  }
  try {
    await deleteMcpServer(row.id);
    await load();
    ElMessage.success(t("ai.mcp.deleted"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.mcp.error"));
  }
}

function payloadOf(row: McpServer): McpServerPayload {
  return {
    name: row.name,
    url: row.url,
    transport: row.transport,
    enabled: row.enabled,
    headers: row.headers ?? {},
    authHeaderName: row.authHeaderName,
    authEnvVar: row.authEnvVar,
    authPrefix: row.authPrefix,
    allowedTools: [...row.allowedTools],
    readOnlyTools: [...row.readOnlyTools],
    requestTimeoutSeconds: row.requestTimeoutSeconds,
  };
}
</script>

<style scoped>
.mcp-server {
  padding: 16px;
}

.mcp-server__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  font-weight: 600;
}

.mcp-server__hint {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.mcp-server__error {
  color: var(--el-color-danger);
  word-break: break-word;
}

.mcp-server__refresh-tools {
  margin-left: 8px;
}
</style>
