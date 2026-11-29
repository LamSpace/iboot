import type { Component } from "vue";
import {
  Bell,
  Clock,
  Coin,
  Connection,
  DataAnalysis,
  Document,
  FolderOpened,
  Monitor,
  Search,
  TrendCharts,
  WarningFilled,
} from "@element-plus/icons-vue";

/**
 * 控制台链接模式。
 *
 * <p>`direct` 直接在新标签页打开配置的绝对地址；`proxy` 打开门户同源代理路径，
 * 由 Vite 或 Nginx 出示客户端证书。
 */
export type ConsoleLinkMode = "direct" | "proxy";

/**
 * 控制台作用范围。
 *
 * <p>`service` 表示内容与实例无关；`instance` 表示页面只代表负载均衡命中的一个实例。
 */
export type ConsoleScope = "service" | "instance";

/**
 * 控制台凭据类型。
 *
 * <p>`login` 表示需要登录并从凭据接口读取展示数据；`none` 表示无需登录。
 */
export type ConsoleCredentialKind = "none" | "login";

/**
 * 门户控制台定义。
 *
 * <p>集中维护控制台 id、文案、图标、权限、地址配置键与默认值。后端
 * `ConsoleDefinition` 需要保持相同的 id 与权限映射。
 */
export interface ConsoleDefinition {
  /** 控制台 id，与后端凭据接口一致。 */
  id: string;
  /** 标题 i18n 键。 */
  titleKey: string;
  /** 用途说明 i18n 键。 */
  descriptionKey: string;
  /** 分类标签 i18n 键。 */
  tagKey: string;
  /** 页面图标。 */
  icon: Component;
  /** 访问该控制台所需的权限码。 */
  permission: string;
  /** 地址配置键。 */
  urlKey: string;
  /** 配置缺失时使用的开发默认地址。 */
  devDefault: string;
  /** 链接模式。 */
  linkMode: ConsoleLinkMode;
  /** 凭据类型。 */
  credential: ConsoleCredentialKind;
  /** 作用范围；实例级页面会提示只代表一个实例。 */
  scope: ConsoleScope;
  /** 可选的后端模块清单；存在多个时入口页展示模块选择器。 */
  modules?: string[];
  /** 模块选择后追加到基础路径的模板，`{module}` 会替换为服务名。 */
  modulePath?: string;
}

/**
 * 提供 Druid 与接口文档的后端模块。
 *
 * <p>与网关 `/console/{service}/**` 路由、`springdoc.swagger-ui.urls` 保持一致；
 * `check:consoles` 会校验注册表与网关路由。
 */
export const consoleModules = [
  "iboot-system",
  "iboot-auth",
  "iboot-file",
  "iboot-job",
  "iboot-monitor",
  "iboot-notify",
  "iboot-workflow",
] as const;

/**
 * 11 个原 iframe 控制台定义。
 */
export const consoleDefinitions: ConsoleDefinition[] = [
  {
    id: "nacos",
    titleKey: "monitor.console.consoles.nacos.title",
    descriptionKey: "monitor.console.consoles.nacos.description",
    tagKey: "monitor.console.consoles.nacos.tag",
    icon: Connection,
    permission: "governance:nacos",
    urlKey: "sys.nacos.console.url",
    devDefault: "https://localhost:8849/next/",
    linkMode: "direct",
    credential: "login",
    scope: "service",
  },
  {
    id: "sentinel",
    titleKey: "monitor.console.consoles.sentinel.title",
    descriptionKey: "monitor.console.consoles.sentinel.description",
    tagKey: "monitor.console.consoles.sentinel.tag",
    icon: WarningFilled,
    permission: "governance:sentinel",
    urlKey: "sys.sentinel.dashboard.url",
    devDefault: "https://localhost:8858",
    linkMode: "direct",
    credential: "login",
    scope: "service",
  },
  {
    id: "kibana",
    titleKey: "monitor.console.consoles.kibana.title",
    descriptionKey: "monitor.console.consoles.kibana.description",
    tagKey: "monitor.console.consoles.kibana.tag",
    icon: Search,
    permission: "monitor:kibana",
    urlKey: "sys.kibana.monitor.url",
    devDefault: "https://localhost:5601",
    linkMode: "direct",
    credential: "login",
    scope: "service",
  },
  {
    id: "grafana",
    titleKey: "monitor.console.consoles.grafana.title",
    descriptionKey: "monitor.console.consoles.grafana.description",
    tagKey: "monitor.console.consoles.grafana.tag",
    icon: TrendCharts,
    permission: "monitor:grafana",
    urlKey: "sys.grafana.monitor.url",
    devDefault: "https://localhost:3000",
    linkMode: "direct",
    credential: "login",
    scope: "service",
  },
  {
    id: "prometheus",
    titleKey: "monitor.console.consoles.prometheus.title",
    descriptionKey: "monitor.console.consoles.prometheus.description",
    tagKey: "monitor.console.consoles.prometheus.tag",
    icon: DataAnalysis,
    permission: "monitor:prometheus",
    urlKey: "sys.prometheus.monitor.url",
    devDefault: "https://localhost:9090",
    linkMode: "direct",
    credential: "none",
    scope: "service",
  },
  {
    id: "alertmanager",
    titleKey: "monitor.console.consoles.alertmanager.title",
    descriptionKey: "monitor.console.consoles.alertmanager.description",
    tagKey: "monitor.console.consoles.alertmanager.tag",
    icon: Bell,
    permission: "monitor:alertmanager",
    urlKey: "sys.alertmanager.monitor.url",
    devDefault: "https://localhost:9093",
    linkMode: "direct",
    credential: "none",
    scope: "service",
  },
  {
    id: "thanos",
    titleKey: "monitor.console.consoles.thanos.title",
    descriptionKey: "monitor.console.consoles.thanos.description",
    tagKey: "monitor.console.consoles.thanos.tag",
    icon: Clock,
    permission: "monitor:thanos",
    urlKey: "sys.thanos.query.url",
    devDefault: "https://localhost:19192",
    linkMode: "direct",
    credential: "none",
    scope: "service",
  },
  {
    id: "tempo",
    titleKey: "monitor.console.consoles.tempo.title",
    descriptionKey: "monitor.console.consoles.tempo.description",
    tagKey: "monitor.console.consoles.tempo.tag",
    icon: Connection,
    permission: "monitor:tempo",
    urlKey: "sys.grafana.monitor.url",
    devDefault: "https://localhost:3000",
    linkMode: "direct",
    credential: "none",
    scope: "service",
  },
  {
    id: "druid",
    titleKey: "monitor.console.consoles.druid.title",
    descriptionKey: "monitor.console.consoles.druid.description",
    tagKey: "monitor.console.consoles.druid.tag",
    icon: Coin,
    permission: "monitor:sql",
    urlKey: "sys.druid.monitor.url",
    devDefault: "/console",
    linkMode: "proxy",
    credential: "none",
    scope: "instance",
    modules: [...consoleModules],
    modulePath: "/{module}/druid/index.html",
  },
  {
    id: "swagger",
    titleKey: "monitor.console.consoles.swagger.title",
    descriptionKey: "monitor.console.consoles.swagger.description",
    tagKey: "monitor.console.consoles.swagger.tag",
    icon: Document,
    permission: "monitor:swagger",
    urlKey: "sys.swagger.ui.url",
    devDefault: "/swagger-ui/index.html",
    linkMode: "proxy",
    credential: "none",
    scope: "service",
  },
  {
    id: "sba",
    titleKey: "monitor.console.consoles.sba.title",
    descriptionKey: "monitor.console.consoles.sba.description",
    tagKey: "monitor.console.consoles.sba.tag",
    icon: Monitor,
    permission: "server:list",
    urlKey: "monitor.sba.url",
    devDefault: "/sba",
    linkMode: "proxy",
    credential: "login",
    scope: "service",
  },
];

/**
 * Silo 对象存储控制台定义，供对象存储监控页复用入口卡。
 */
export const siloConsoleDefinition: ConsoleDefinition = {
  id: "silo",
  titleKey: "monitor.console.consoles.silo.title",
  descriptionKey: "monitor.console.consoles.silo.description",
  tagKey: "monitor.console.consoles.silo.tag",
  icon: FolderOpened,
  permission: "monitor:silo",
  urlKey: "sys.silo.console.url",
  devDefault: "https://localhost:9001",
  linkMode: "direct",
  credential: "login",
  scope: "service",
};

const definitionsById = new Map<string, ConsoleDefinition>(
  [...consoleDefinitions, siloConsoleDefinition].map((definition) => [definition.id, definition]),
);

/**
 * 按 id 获取控制台定义。
 *
 * @param consoleId 控制台 id
 * @returns 控制台定义；不存在时返回 undefined
 */
export function getConsoleDefinition(consoleId: string): ConsoleDefinition | undefined {
  return definitionsById.get(consoleId);
}
