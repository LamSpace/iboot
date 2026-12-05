<template>
  <div class="skill-library">
    <header class="skill-library__header">
      <span>{{ t("ai.skill.title") }}</span>
      <el-button v-if="canCreate" type="primary" @click="openCreate">{{ t("ai.skill.create") }}</el-button>
    </header>

    <el-tabs v-model="tab" @tab-change="load">
      <el-tab-pane v-for="item in tabs" :key="item.name" :label="item.label" :name="item.name" />
    </el-tabs>

    <el-table v-loading="loading" :data="rows" border>
      <el-table-column prop="skillId" :label="t('ai.skill.skillId')" min-width="190" />
      <el-table-column prop="name" :label="t('ai.skill.name')" min-width="140" />
      <el-table-column prop="description" :label="t('ai.skill.description')" min-width="180" />
      <el-table-column :label="t('ai.skill.visibility')" width="100">
        <template #default="{ row }">
          <el-tag size="small" :type="row.visibility === 'GLOBAL' ? 'warning' : 'info'">
            {{ t(`ai.skill.visibilityValues.${row.visibility}`) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('ai.skill.status')" width="110">
        <template #default="{ row }">
          <el-tag size="small" :type="statusType(row.status)">
            {{ t(`ai.skill.statusValues.${row.status}`) }}
          </el-tag>
        </template>
      </el-table-column>
      <el-table-column :label="t('ai.skill.actions')" min-width="220">
        <template #default="{ row }">
          <template v-if="!row.builtin">
            <el-button v-if="canEdit(row)" link type="primary" @click="openEdit(row)">
              {{ t("ai.skill.edit") }}
            </el-button>
            <el-button v-if="canSubmit(row)" link type="primary" @click="submit(row)">
              {{ t("ai.skill.submit") }}
            </el-button>
            <el-button v-if="canPublishRow(row)" link type="success" @click="publish(row)">
              {{ t("ai.skill.publish") }}
            </el-button>
            <template v-if="tab === 'pending'">
              <el-button link type="success" @click="review(row, true)">{{ t("ai.skill.approve") }}</el-button>
              <el-button link type="danger" @click="review(row, false)">{{ t("ai.skill.reject") }}</el-button>
            </template>
            <el-button v-if="canSuspend(row)" link type="warning" @click="suspend(row)">
              {{ t("ai.skill.suspend") }}
            </el-button>
            <el-button v-if="canRestore(row)" link type="primary" @click="restore(row)">
              {{ t("ai.skill.restore") }}
            </el-button>
            <el-button v-if="canDelete(row)" link type="danger" @click="remove(row)">
              {{ t("ai.skill.delete") }}
            </el-button>
          </template>
          <span v-else class="skill-library__readonly">{{ t("ai.skill.builtin") }}</span>
        </template>
      </el-table-column>
    </el-table>

    <el-dialog v-model="dialogVisible" :title="form.id ? t('ai.skill.edit') : t('ai.skill.create')" width="680px">
      <el-form ref="formRef" :model="form" :rules="rules" label-width="100px">
        <el-form-item :label="t('ai.skill.visibility')">
          <el-select v-model="form.visibility" :disabled="!!form.id">
            <el-option value="PRIVATE" :label="t('ai.skill.visibilityValues.PRIVATE')" />
            <el-option value="GLOBAL" :label="t('ai.skill.visibilityValues.GLOBAL')" />
          </el-select>
        </el-form-item>
        <el-form-item :label="t('ai.skill.content')" prop="content" required>
          <el-input v-model="form.content" type="textarea" :rows="14" :placeholder="contentPlaceholder" />
          <p class="skill-library__hint">{{ t("ai.skill.contentHint") }}</p>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">{{ t("ai.skill.cancel") }}</el-button>
        <el-button type="primary" :loading="saving" @click="save">{{ t("ai.skill.save") }}</el-button>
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
  createSkill,
  deleteSkill,
  getReviewerAvailability,
  listAllSkills,
  listAvailableSkills,
  listMySkills,
  listPendingSkills,
  publishSkill,
  restoreSkill,
  reviewSkill,
  submitSkill,
  suspendSkill,
  updateSkill,
  type Skill,
  type SkillStatus,
  type SkillVisibility,
} from "../../api/skill";

const { t } = useI18n();
const userStore = useUserStore();

const permissions = computed(() => userStore.userInfo?.permissions ?? []);
const canCreate = computed(() => permissions.value.includes("ai:skill:create"));
const canReview = computed(() => permissions.value.includes("ai:skill:review"));
const canPublish = computed(() => permissions.value.includes("ai:skill:publish"));
const canManage = computed(() => permissions.value.includes("ai:skill:manage"));

const tabs = computed(() => {
  const items = [{ name: "available", label: t("ai.skill.tabs.available") }];
  if (canCreate.value) {
    items.push({ name: "mine", label: t("ai.skill.tabs.mine") });
  }
  if (canReview.value) {
    items.push({ name: "pending", label: t("ai.skill.tabs.pending") });
  }
  if (canManage.value) {
    items.push({ name: "all", label: t("ai.skill.tabs.all") });
  }
  return items;
});

const tab = ref("available");
const rows = ref<Skill[]>([]);
const loading = ref(false);
const saving = ref(false);
const dialogVisible = ref(false);
const contentPlaceholder = computed(() => t("ai.skill.contentPlaceholder"));
const form = reactive({
  id: 0,
  visibility: "PRIVATE" as SkillVisibility,
  content: "",
});
const formRef = ref<FormInstance>();
const rules: FormRules = {
  content: [
    { required: true, whitespace: true, message: t("ai.skill.contentRequired"), trigger: "blur" },
  ],
};

onMounted(load);

async function load(): Promise<void> {
  loading.value = true;
  try {
    if (tab.value === "mine") {
      rows.value = await listMySkills();
    } else if (tab.value === "pending") {
      rows.value = await listPendingSkills();
    } else if (tab.value === "all") {
      rows.value = await listAllSkills();
    } else {
      rows.value = await listAvailableSkills();
    }
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  } finally {
    loading.value = false;
  }
}

function openCreate(): void {
  form.id = 0;
  form.visibility = "PRIVATE";
  form.content = "";
  dialogVisible.value = true;
  nextTick(() => formRef.value?.clearValidate());
}

function openEdit(row: Skill): void {
  form.id = row.id ?? 0;
  form.visibility = row.visibility;
  form.content = row.content;
  dialogVisible.value = true;
  nextTick(() => formRef.value?.clearValidate());
}

async function save(): Promise<void> {
  try {
    await formRef.value?.validate();
  } catch {
    return;
  }
  saving.value = true;
  try {
    const payload = { content: form.content, visibility: form.visibility };
    if (form.id) {
      await updateSkill(form.id, payload);
    } else {
      await createSkill(payload);
    }
    dialogVisible.value = false;
    await load();
    ElMessage.success(t("ai.skill.saved"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  } finally {
    saving.value = false;
  }
}

async function submit(row: Skill): Promise<void> {
  try {
    const availability = await getReviewerAvailability();
    if (!availability.available) {
      ElMessage.warning(availability.reason || t("ai.skill.reviewerUnavailable"));
      return;
    }
    await ElMessageBox.confirm(t("ai.skill.submitConfirm", { name: row.name }),
      t("ai.skill.title"), { type: "warning" });
  } catch {
    return;
  }
  try {
    await submitSkill(row.id as number);
    await load();
    ElMessage.success(t("ai.skill.submitted"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  }
}

async function review(row: Skill, approve: boolean): Promise<void> {
  let comment = "";
  try {
    const result = await ElMessageBox.prompt(t("ai.skill.reviewComment"), t("ai.skill.review"), {
      confirmButtonText: approve ? t("ai.skill.approve") : t("ai.skill.reject"),
      cancelButtonText: t("ai.skill.cancel"),
      inputPlaceholder: t("ai.skill.reviewCommentPlaceholder"),
    });
    comment = result.value || "";
  } catch {
    return;
  }
  try {
    await reviewSkill(row.id as number, approve, comment);
    await load();
    ElMessage.success(t("ai.skill.reviewed"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  }
}

async function publish(row: Skill): Promise<void> {
  try {
    await ElMessageBox.confirm(t("ai.skill.publishConfirm", { name: row.name }),
      t("ai.skill.title"), { type: "warning" });
  } catch {
    return;
  }
  try {
    await publishSkill(row.id as number);
    await load();
    ElMessage.success(t("ai.skill.published"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  }
}

async function suspend(row: Skill): Promise<void> {
  try {
    await ElMessageBox.confirm(t("ai.skill.suspendConfirm", { name: row.name }),
      t("ai.skill.title"), { type: "warning" });
  } catch {
    return;
  }
  try {
    await suspendSkill(row.id as number);
    await load();
    ElMessage.success(t("ai.skill.suspended"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  }
}

async function restore(row: Skill): Promise<void> {
  try {
    await restoreSkill(row.id as number);
    await load();
    ElMessage.success(t("ai.skill.restored"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  }
}

async function remove(row: Skill): Promise<void> {
  try {
    await ElMessageBox.confirm(t("ai.skill.deleteConfirm", { name: row.name }),
      t("ai.skill.title"), { type: "warning" });
  } catch {
    return;
  }
  try {
    await deleteSkill(row.id as number);
    await load();
    ElMessage.success(t("ai.skill.deleted"));
  } catch (error: any) {
    ElMessage.error(error?.message || t("ai.skill.error"));
  }
}

function canEdit(row: Skill): boolean {
  return canCreate.value && row.ownerId === userStore.userInfo?.id && row.status !== "SUSPENDED";
}

function canSubmit(row: Skill): boolean {
  return canCreate.value && row.ownerId === userStore.userInfo?.id
    && row.visibility === "GLOBAL" && row.status === "DRAFT";
}

function canPublishRow(row: Skill): boolean {
  return canPublish.value && row.status === "APPROVED";
}

function canSuspend(row: Skill): boolean {
  return canManage.value && (row.status === "APPROVED" || row.status === "PUBLISHED");
}

function canRestore(row: Skill): boolean {
  return canManage.value && row.status === "SUSPENDED";
}

function canDelete(row: Skill): boolean {
  if (canManage.value) {
    return true;
  }
  return canCreate.value && row.ownerId === userStore.userInfo?.id && row.status !== "SUSPENDED";
}

function statusType(status: SkillStatus): "success" | "warning" | "danger" | "info" {
  if (status === "PUBLISHED") {
    return "success";
  }
  if (status === "PENDING" || status === "APPROVED") {
    return "warning";
  }
  if (status === "REJECTED" || status === "SUSPENDED") {
    return "danger";
  }
  return "info";
}
</script>

<style scoped>
.skill-library {
  padding: 16px;
}

.skill-library__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  font-weight: 600;
}

.skill-library__hint {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.skill-library__readonly {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
</style>
