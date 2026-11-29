import { computed, ref, watch } from "vue";
import {
  getConfigByKey,
  getConsoleCredentials,
  type ConsoleCredential,
} from "@/api/system";
import {
  getConsoleDefinition,
  type ConsoleDefinition,
  type ConsoleLinkMode,
} from "@/consoles/registry";
import { buildModuleUrl, resolveConsoleUrl } from "@/consoles/url";

/**
 * 控制台入口页状态。
 *
 * <p>加载地址、链接模式与凭据；配置读取失败时回退到注册表默认值，凭据读取失败时
 * 保留地址与打开按钮，仅提示权限或配置问题。
 *
 * @param consoleId 控制台 id
 * @param urlOverride 可选的地址覆盖（如 Tempo 的 Grafana Explore 组合地址）
 */
export function useConsoleEntry(
  consoleId: string,
  urlOverride?: () => string | undefined,
) {
  const definition: ConsoleDefinition | undefined = getConsoleDefinition(consoleId);
  const url = ref(definition?.devDefault ?? "");
  const linkMode = ref<ConsoleLinkMode>(definition?.linkMode ?? "direct");
  const modules = computed(() => definition?.modules ?? []);
  const module = ref(modules.value[0] ?? "");
  const credential = ref<ConsoleCredential>({
    consoleId,
    mode: definition?.credential === "login" ? "hint" : "none",
  });
  const loading = ref(Boolean(definition));
  const configFailed = ref(false);
  const credentialFailed = ref(false);

  async function load() {
    if (!definition) {
      loading.value = false;
      return;
    }
    loading.value = true;
    configFailed.value = false;
    credentialFailed.value = false;
    try {
      const override = urlOverride?.();
      if (override) {
        url.value = override;
        linkMode.value = "direct";
      } else {
        const [urlResult, modeResult] = await Promise.all([
          getConfigByKey(definition.urlKey).catch(() => null),
          getConfigByKey(`sys.console.${definition.id}.link-mode`).catch(() => null),
        ]);
        if (urlResult?.code === 200 && urlResult.data) {
          url.value = urlResult.data;
        } else {
          configFailed.value = true;
        }
        if (modeResult?.code === 200 && (modeResult.data === "proxy" || modeResult.data === "direct")) {
          linkMode.value = modeResult.data;
        }
      }

      if (definition.credential === "login") {
        try {
          const result = await getConsoleCredentials(definition.id);
          if (result?.code === 200 && result.data) {
            credential.value = result.data;
          }
        } catch {
          credentialFailed.value = true;
        }
      }
    } finally {
      loading.value = false;
    }
  }

  /**
   * 按所选模块拼接后的原始地址；未配置模块清单时使用配置地址本身。
   */
  const rawUrl = computed(() => {
    const template = definition?.modulePath;
    if (!template || !module.value) {
      return url.value;
    }
    return buildModuleUrl(url.value, template, module.value);
  });

  const resolvedUrl = computed(() => resolveConsoleUrl(rawUrl.value, linkMode.value));

  function open() {
    if (!resolvedUrl.value) {
      return;
    }
    window.open(resolvedUrl.value, "_blank", "noopener,noreferrer");
  }

  if (definition) {
    watch(
      () => urlOverride?.(),
      () => void load(),
      { immediate: true },
    );
  }

  return {
    definition,
    url,
    linkMode,
    modules,
    module,
    credential,
    loading,
    configFailed,
    credentialFailed,
    resolvedUrl,
    open,
    reload: load,
  };
}
