<template>
  <ConsoleLanding console-id="tempo" :url-override="tempoUrl" />
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import { getConfigByKey } from "@/api/system";
import ConsoleLanding from "@/components/ConsoleLanding.vue";

const defaultUrl = "https://localhost:3000";
const grafanaUrl = ref(defaultUrl);

const tempoDatasource = { type: "tempo", uid: "tempo" };

const tempoUrl = computed(
  () => `${grafanaUrl.value.replace(/\/+$/, "")}/explore?${exploreQuery()}`,
);

/**
 * 构造 Grafana Explore 的 Tempo 查询参数。
 *
 * @returns 查询字符串
 */
function exploreQuery(): string {
  const panes = {
    A: {
      datasource: "tempo",
      queries: [
        {
          refId: "A",
          datasource: tempoDatasource,
          queryType: "traceqlSearch",
          limit: 20,
          tableType: "traces",
        },
      ],
      range: { from: "now-1h", to: "now" },
    },
  };
  return `orgId=1&kiosk&schemaVersion=1&panes=${encodeURIComponent(
    JSON.stringify(panes),
  )}`;
}

/**
 * 读取 Grafana 基础地址。
 */
async function loadUrl() {
  try {
    const res = await getConfigByKey("sys.grafana.monitor.url");
    if (res.code === 200 && res.data) {
      grafanaUrl.value = res.data;
    }
  } catch {
    // 配置不存在时使用默认值
  }
}

onMounted(loadUrl);
</script>
