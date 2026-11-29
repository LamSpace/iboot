import type { ConsoleLinkMode } from "@/consoles/registry";

/**
 * 把控制台地址解析为浏览器实际打开的 URL。
 *
 * <p>代理模式统一补成门户同源绝对地址；直连模式下以 `/` 开头的相对地址也按门户源
 * 解析，避免误把页面路径当成外部控制台。
 *
 * @param raw 配置值或开发默认值
 * @param linkMode 链接模式
 * @returns 可打开的绝对地址；输入为空时返回空字符串
 */
export function resolveConsoleUrl(raw: string, linkMode: ConsoleLinkMode): string {
  if (!raw) {
    return "";
  }
  if (linkMode === "proxy" || raw.startsWith("/")) {
    const path = raw.startsWith("/") ? raw : `/${raw}`;
    return new URL(path, window.location.origin).toString();
  }
  return raw;
}

/**
 * 把基础路径与模块模板拼成模块地址。
 *
 * <p>基础路径末尾的斜杠会被去掉，模板中的 `{module}` 替换为服务名，
 * 例如 `/console` + `/{module}/druid/index.html` + `iboot-auth`。
 *
 * @param base 配置的基础路径
 * @param template 模块模板
 * @param module 后端模块服务名
 * @returns 拼接后的模块地址
 */
export function buildModuleUrl(base: string, template: string, module: string): string {
  return `${base.replace(/\/$/, "")}${template.replace("{module}", module)}`;
}
