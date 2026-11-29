<template>
  <div class="server-monitor-wrapper">
    <ConsoleLanding v-if="sbaEnabled" console-id="sba" />
    <div v-else class="monitor-disabled">
      <el-icon :size="32"><Lock /></el-icon>
      <p class="monitor-disabled-title">
        {{ t("monitor.server.internal_only") }}
      </p>
      <p class="monitor-disabled-hint">
        {{ t("monitor.server.internal_only_hint") }}
      </p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from "vue";
import { useI18n } from "vue-i18n";
import { Lock } from "@element-plus/icons-vue";
import { getConfigByKey } from "@/api/system";
import ConsoleLanding from "@/components/ConsoleLanding.vue";

const { t } = useI18n();

const sbaEnabled = ref(import.meta.env.DEV);

/**
 * 读取运维控制台开关。
 */
async function loadSbaConfig() {
  try {
    const enabledRes = await getConfigByKey("monitor.sba.enabled");
    if (enabledRes.code === 200 && enabledRes.data !== undefined) {
      sbaEnabled.value = String(enabledRes.data) !== "false";
    }
  } catch {
    // 开关配置不存在时保留环境默认值
  }
}

onMounted(loadSbaConfig);
</script>

<style scoped>
.server-monitor-wrapper {
  display: flex;
  flex-direction: column;
  min-height: calc(100vh - 60px);
}

.monitor-disabled {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: var(--ib-space-sm);
  min-height: 320px;
  color: var(--ib-color-steel);
}

.monitor-disabled-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: var(--ib-color-ink);
}

.monitor-disabled-hint {
  margin: 0;
  font-size: 13px;
}
</style>
