<template>
  <div class="wiki-view">
    <header class="wiki-view__header">
      <span>{{ t("ai.wiki.title") }}</span>
      <div class="wiki-view__actions">
        <el-select v-model="filterKbId" clearable :placeholder="t('ai.wiki.knowledgeBase')" style="width: 180px">
          <el-option v-for="kb in knowledgeBases" :key="kb.id" :label="kb.name" :value="kb.id" />
        </el-select>
        <template v-if="tab === 'pages'">
          <el-select v-model="filterStatus" clearable :placeholder="t('ai.wiki.status')" style="width: 140px">
            <el-option value="DRAFT" :label="t('ai.wiki.statusValues.DRAFT')" />
            <el-option value="PUBLISHED" :label="t('ai.wiki.statusValues.PUBLISHED')" />
            <el-option value="STALE" :label="t('ai.wiki.statusValues.STALE')" />
          </el-select>
        </template>
        <template v-else>
          <el-select v-model="filterJobStatus" clearable :placeholder="t('ai.wiki.jobStatus')" style="width: 140px">
            <el-option value="PENDING" :label="t('ai.wiki.jobStatusValues.PENDING')" />
            <el-option value="RUNNING" :label="t('ai.wiki.jobStatusValues.RUNNING')" />
            <el-option value="COMPLETED" :label="t('ai.wiki.jobStatusValues.COMPLETED')" />
            <el-option value="FAILED" :label="t('ai.wiki.jobStatusValues.FAILED')" />
          </el-select>
        </template>
        <el-button @click="load">{{ t("ai.wiki.refresh") }}</el-button>
        <template v-if="canManage">
          <el-input-number v-model="recompileDocId" :min="1" :placeholder="t('ai.wiki.documentId')" style="width: 150px" />
          <el-button type="primary" :loading="recompiling" @click="recompile">{{ t("ai.wiki.recompile") }}</el-button>
        </template>
      </div>
    </header>

    <el-tabs v-model="tab" @tab-change="load">
      <el-tab-pane :label="t('ai.wiki.tabs.pages')" name="pages" />
      <el-tab-pane :label="t('ai.wiki.tabs.jobs')" name="jobs" />
    </el-tabs>

    <el-table v-if="tab === 'pages'" v-loading="loading" :data="pages" border>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="title" :label="t('ai.wiki.pageTitle')" min-width="160" />
      <el-table-column prop="slug" :label="t('ai.wiki.slug')" min-width="140" />
      <el-table-column :label="t('ai.wiki.status')" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="statusType(row.status)">
            {{ t(`ai.wiki.statusValues.${row.status}`) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="latestRevisionNo" :label="t('ai.wiki.latestRevision')" width="90" />
      <el-table-column prop="publishedRevisionNo" :label="t('ai.wiki.publishedRevision')" width="90" />
      <el-table-column :label="t('ai.wiki.actions')" width="230">
        <template #default="{ row }">
          <el-button link type="primary" @click="openDetail(row)">{{ t("ai.wiki.detail") }}</el-button>
          <el-button v-if="canManage && row.status !== 'PUBLISHED'" link type="success" @click="publish(row)">
            {{ t("ai.wiki.publish") }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-table v-else v-loading="loading" :data="jobs" border>
      <el-table-column prop="id" label="ID" width="80" />
      <el-table-column prop="kbId" :label="t('ai.wiki.knowledgeBaseId')" width="100" />
      <el-table-column prop="docId" :label="t('ai.wiki.documentId')" width="100" />
      <el-table-column prop="triggerType" :label="t('ai.wiki.triggerType')" width="140" />
      <el-table-column :label="t('ai.wiki.jobStatus')" width="110">
        <template #default="{ row }">
          <el-tag size="small" :type="jobStatusType(row.status)">
            {{ t(`ai.wiki.jobStatusValues.${row.status}`) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column prop="attempts" :label="t('ai.wiki.attempts')" width="80" />
      <el-table-column prop="errorCode" :label="t('ai.wiki.errorCode')" min-width="150" />
      <el-table-column :label="t('ai.wiki.tokens')" width="120">
        <template #default="{ row }">{{ row.promptTokens }} / {{ row.completionTokens }}</template>
      </el-table-column>
      <el-table-column prop="createTime" :label="t('ai.wiki.createTime')" min-width="170" />
      <el-table-column v-if="canManage" :label="t('ai.wiki.actions')" width="120">
        <template #default="{ row }">
          <el-button link type="warning" @click="recompileDocument(row.docId)">
            {{ t("ai.wiki.recompile") }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="detailVisible" :title="detail?.page.title ?? t('ai.wiki.detail')" width="920px">
      <template v-if="detail">
        <div class="wiki-view__summary">
          <el-tag :type="statusType(detail.page.status)">{{ t(`ai.wiki.statusValues.${detail.page.status}`) }}</el-tag>
          <span>{{ t("ai.wiki.latestRevision") }}: {{ detail.page.latestRevisionNo }}</span>
          <span>{{ t("ai.wiki.publishedRevision") }}: {{ detail.page.publishedRevisionNo ?? "-" }}</span>
          <el-button v-if="canManage && detail.page.status !== 'PUBLISHED'" type="success" size="small"
                     @click="publish(detail.page)">
            {{ t("ai.wiki.publish") }}
          </el-button>
        </div>

        <h4>{{ t("ai.wiki.claims") }}</h4>
        <el-table :data="detail.claims" border size="small">
          <el-table-column prop="text" :label="t('ai.wiki.claimText')" min-width="260" />
          <el-table-column :label="t('ai.wiki.sources')" min-width="280">
            <template #default="{ row }">
              <div v-for="source in row.sources" :key="`${source.docId}-${source.chunkIndex}`">
                {{ source.docTitle || `#${source.docId}` }} · {{ t("ai.wiki.chunk") }} {{ source.chunkIndex }}
                <span v-if="source.pageNo"> · {{ t("ai.wiki.page") }} {{ source.pageNo }}</span>
              </div>
            </template>
          </el-table-column>
        </el-table>

        <h4>{{ t("ai.wiki.links") }}</h4>
        <p v-if="detail.outgoingLinks.length === 0 && detail.backlinks.length === 0">{{ t("ai.wiki.noLinks") }}</p>
        <div v-for="link in detail.outgoingLinks" :key="`out-${link.targetSlug}-${link.relation}`">
          → {{ link.targetTitle || link.targetSlug }} ({{ link.relation }})
        </div>
        <div v-for="link in detail.backlinks" :key="`in-${link.pageId}-${link.relation}`">
          ← {{ link.title }} ({{ link.relation }})
        </div>

        <h4>{{ t("ai.wiki.revisions") }}</h4>
        <el-table :data="detail.revisions" border size="small">
          <el-table-column prop="revisionNo" :label="t('ai.wiki.revisionNo')" width="90" />
          <el-table-column prop="title" :label="t('ai.wiki.pageTitle')" min-width="160" />
          <el-table-column prop="model" :label="t('ai.wiki.model')" min-width="130" />
          <el-table-column prop="createTime" :label="t('ai.wiki.createTime')" min-width="170" />
          <el-table-column :label="t('ai.wiki.actions')" width="110">
            <template #default="{ row }">
              <el-button v-if="canManage" link type="warning" @click="rollback(detail.page.id, row.revisionNo)">
                {{ t("ai.wiki.rollback") }}
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage } from "element-plus";
import { useUserStore } from "../../stores/user";
import { listKnowledgeBases, type KnowledgeBase } from "../../api/knowledge";
import {
  getWikiPage,
  listWikiCompileJobs,
  listWikiPages,
  publishWikiPage,
  recompileWikiDocument,
  rollbackWikiPage,
  type WikiCompileJob,
  type WikiCompileJobStatus,
  type WikiPageDetail,
  type WikiPageStatus,
  type WikiPageSummary,
} from "../../api/wiki";

const { t } = useI18n();
const userStore = useUserStore();
const permissions = computed(() => userStore.userInfo?.permissions ?? []);
const canManage = computed(() => permissions.value.includes("ai:wiki:manage"));

const tab = ref<"pages" | "jobs">("pages");
const loading = ref(false);
const recompiling = ref(false);
const knowledgeBases = ref<KnowledgeBase[]>([]);
const filterKbId = ref<number | undefined>();
const filterStatus = ref<WikiPageStatus | undefined>();
const filterJobStatus = ref<WikiCompileJobStatus | undefined>();
const pages = ref<WikiPageSummary[]>([]);
const jobs = ref<WikiCompileJob[]>([]);
const recompileDocId = ref<number | undefined>();
const detailVisible = ref(false);
const detail = ref<WikiPageDetail>();

onMounted(async () => {
  try {
    knowledgeBases.value = await listKnowledgeBases();
  } catch {
    knowledgeBases.value = [];
  }
  await load();
});

async function load() {
  loading.value = true;
  try {
    if (tab.value === "pages") {
      pages.value = await listWikiPages(filterKbId.value, filterStatus.value);
    } else {
      jobs.value = await listWikiCompileJobs(filterKbId.value, filterJobStatus.value);
    }
  } catch (error) {
    ElMessage.error((error as Error).message || t("ai.wiki.error"));
  } finally {
    loading.value = false;
  }
}

async function openDetail(row: WikiPageSummary) {
  try {
    detail.value = await getWikiPage(row.id);
    detailVisible.value = true;
  } catch (error) {
    ElMessage.error((error as Error).message || t("ai.wiki.error"));
  }
}

async function publish(page: WikiPageSummary) {
  try {
    await publishWikiPage(page.id);
    ElMessage.success(t("ai.wiki.published"));
    detailVisible.value = false;
    await load();
  } catch (error) {
    ElMessage.error((error as Error).message || t("ai.wiki.error"));
  }
}

async function rollback(pageId: number, revisionNo: number) {
  try {
    await rollbackWikiPage(pageId, revisionNo);
    ElMessage.success(t("ai.wiki.rolledBack"));
    detailVisible.value = false;
    await load();
  } catch (error) {
    ElMessage.error((error as Error).message || t("ai.wiki.error"));
  }
}

async function recompile() {
  if (!recompileDocId.value) {
    ElMessage.warning(t("ai.wiki.documentRequired"));
    return;
  }
  await recompileDocument(recompileDocId.value);
}

async function recompileDocument(docId: number) {
  recompiling.value = true;
  try {
    await recompileWikiDocument(docId);
    ElMessage.success(t("ai.wiki.recompiled"));
    await load();
  } catch (error) {
    ElMessage.error((error as Error).message || t("ai.wiki.error"));
  } finally {
    recompiling.value = false;
  }
}

function statusType(status: WikiPageStatus): "success" | "info" | "warning" | "danger" {
  if (status === "PUBLISHED") {
    return "success";
  }
  if (status === "STALE") {
    return "warning";
  }
  return "info";
}

function jobStatusType(status: WikiCompileJobStatus): "success" | "info" | "warning" | "danger" {
  if (status === "COMPLETED") {
    return "success";
  }
  if (status === "FAILED") {
    return "danger";
  }
  if (status === "RUNNING") {
    return "warning";
  }
  return "info";
}
</script>

<style scoped>
.wiki-view {
  padding: 16px;
}

.wiki-view__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  font-weight: 600;
}

.wiki-view__actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}

.wiki-view__summary {
  display: flex;
  gap: 12px;
  align-items: center;
  margin-bottom: 12px;
}

h4 {
  margin: 16px 0 8px;
}
</style>
