<template>
  <div class="console-landing" :class="{ compact }" v-loading="loading">
    <template v-if="definition">
      <div class="console-header">
        <el-icon :size="22" class="console-icon">
          <component :is="definition.icon" />
        </el-icon>
        <div class="console-heading">
          <h2>{{ t(definition.titleKey) }}</h2>
          <el-tag size="small" effect="plain">{{ t(definition.tagKey) }}</el-tag>
        </div>
      </div>

      <el-alert
        v-if="configFailed"
        class="console-alert"
        type="warning"
        :closable="false"
        :title="t('monitor.console.load_failed')"
      />
      <el-alert
        v-if="credentialFailed"
        class="console-alert"
        type="warning"
        :closable="false"
        :title="t('monitor.console.credential_failed')"
      />
      <el-alert
        v-if="definition.scope === 'instance'"
        class="console-alert"
        type="info"
        :closable="false"
        :title="t('monitor.console.instance_notice')"
      />
      <el-alert
        v-if="credential.mode === 'full'"
        class="console-alert"
        type="warning"
        :closable="false"
        :title="t('monitor.console.debug_notice')"
      />
      <el-alert
        v-else-if="linkMode === 'proxy'"
        class="console-alert"
        type="info"
        :closable="false"
        :title="t('monitor.console.proxy_notice')"
      />

      <el-card shadow="never" class="console-card">
        <p class="console-description">{{ t(definition.descriptionKey) }}</p>
        <el-descriptions :column="1" border>
          <el-descriptions-item
            v-if="modules.length > 1"
            :label="t('monitor.console.module')"
          >
            <el-select v-model="module" size="small" class="console-module-select">
              <el-option v-for="item in modules" :key="item" :label="item" :value="item" />
            </el-select>
          </el-descriptions-item>

          <el-descriptions-item :label="t('monitor.console.address')">
            <span class="mono">{{ resolvedUrl }}</span>
            <el-button link type="primary" @click="copy(resolvedUrl)">
              {{ t("monitor.console.copy") }}
            </el-button>
          </el-descriptions-item>

          <el-descriptions-item
            v-if="credential.mode === 'none'"
            :label="t('monitor.console.username')"
          >
            {{ t("monitor.console.no_login") }}
          </el-descriptions-item>

          <template v-else>
            <el-descriptions-item :label="t('monitor.console.username')">
              <span>{{ usernameText }}</span>
              <el-button
                link
                type="primary"
                :disabled="!copyableUsername"
                @click="copy(copyableUsername)"
              >
                {{ t("monitor.console.copy") }}
              </el-button>
            </el-descriptions-item>
            <el-descriptions-item :label="t('monitor.console.password')">
              <span>{{ passwordText }}</span>
              <el-button
                link
                type="primary"
                :disabled="!copyablePassword"
                @click="copy(copyablePassword)"
              >
                {{ t("monitor.console.copy") }}
              </el-button>
            </el-descriptions-item>
          </template>
        </el-descriptions>

        <div class="console-actions">
          <el-button type="primary" size="large" :icon="TopRight" @click="open">
            {{ t("monitor.console.open") }}
          </el-button>
          <el-button v-if="configFailed || credentialFailed" @click="reload">
            {{ t("monitor.console.retry") }}
          </el-button>
        </div>
      </el-card>
    </template>

    <el-result
      v-else
      icon="error"
      :title="t('monitor.console.unknown')"
      :sub-title="consoleId"
    />
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { useI18n } from "vue-i18n";
import { ElMessage } from "element-plus";
import { TopRight } from "@element-plus/icons-vue";
import { useConsoleEntry } from "@/consoles/useConsoleEntry";

const props = withDefaults(
  defineProps<{
    /** 控制台 id，与注册表和后端凭据接口一致。 */
    consoleId: string;
    /** 可选的地址覆盖，用于 Tempo 等组合地址。 */
    urlOverride?: string;
    /** 紧凑布局，供对象存储监控页内嵌使用。 */
    compact?: boolean;
  }>(),
  {
    urlOverride: undefined,
    compact: false,
  },
);

const { t } = useI18n();

const {
  definition,
  credential,
  loading,
  configFailed,
  credentialFailed,
  resolvedUrl,
  linkMode,
  modules,
  module,
  open,
  reload,
} = useConsoleEntry(props.consoleId, () => props.urlOverride);

const usernameText = computed(() => {
  if (credential.value.username) {
    return credential.value.username;
  }
  if (credential.value.usernameSource) {
    return `${t("monitor.console.username_source")}: ${credential.value.usernameSource}`;
  }
  return t("monitor.console.not_configured");
});

const passwordText = computed(() => {
  if (credential.value.mode === "full") {
    return credential.value.password || t("monitor.console.not_configured");
  }
  if (credential.value.passwordSource) {
    return `${t("monitor.console.password_source")}: ${credential.value.passwordSource}`;
  }
  return t("monitor.console.not_configured");
});

const copyableUsername = computed(
  () => credential.value.username || credential.value.usernameSource || "",
);

const copyablePassword = computed(() => {
  if (credential.value.mode === "full") {
    return credential.value.password || "";
  }
  return credential.value.passwordSource || "";
});

/**
 * 复制文本到剪贴板。
 *
 * @param value 待复制内容
 */
async function copy(value?: string) {
  if (!value) {
    return;
  }
  try {
    await navigator.clipboard.writeText(value);
    ElMessage.success(t("monitor.console.copied"));
  } catch {
    ElMessage.warning(t("monitor.console.copy_failed"));
  }
}
</script>

<style scoped>
.console-landing {
  max-width: 960px;
  padding: 16px;
  box-sizing: border-box;
}

.console-header {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
}

.console-icon {
  color: var(--ib-color-ink);
}

.console-heading {
  display: flex;
  align-items: center;
  gap: 10px;
}

.console-heading h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  color: var(--ib-color-ink);
}

.console-alert {
  margin-bottom: 10px;
}

.console-card {
  border-radius: var(--ib-radius-xl);
}

.console-description {
  margin: 0 0 14px;
  color: var(--ib-color-steel);
  line-height: 1.7;
}

.console-actions {
  display: flex;
  gap: 10px;
  margin-top: 18px;
}

.mono {
  margin-right: 8px;
  font-family: var(--ib-font-mono, monospace);
  word-break: break-all;
}

.console-module-select {
  width: 220px;
  max-width: 100%;
}

.compact {
  max-width: none;
  padding: 0;
}

.compact .console-header {
  margin-bottom: 8px;
}

.compact .console-heading h2 {
  font-size: 16px;
}
</style>
