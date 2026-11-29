import path from "node:path";
import { pathToFileURL } from "node:url";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const { build } = require(require.resolve("esbuild", { paths: [path.dirname(require.resolve("vite"))] }));

const root = process.cwd();
const outfile = "/tmp/iboot-console-url.mjs";

await build({
  entryPoints: [path.join(root, "src/consoles/url.ts")],
  bundle: true,
  platform: "node",
  format: "esm",
  outfile,
});

globalThis.window = { location: { origin: "https://localhost:5173" } };
const { buildModuleUrl, resolveConsoleUrl } = await import(`${pathToFileURL(outfile).href}?t=${Date.now()}`);

const cases = [
  ["https://localhost:5601", "direct", "https://localhost:5601"],
  ["/console/iboot-auth/druid/index.html", "direct", "https://localhost:5173/console/iboot-auth/druid/index.html"],
  ["/console/iboot-auth/druid/index.html", "proxy", "https://localhost:5173/console/iboot-auth/druid/index.html"],
  ["sba", "proxy", "https://localhost:5173/sba"],
  ["", "direct", ""],
];

let failed = false;
for (const [raw, mode, expected] of cases) {
  const actual = resolveConsoleUrl(raw, mode);
  if (actual !== expected) {
    console.error(`FAIL: resolveConsoleUrl(${JSON.stringify(raw)}, ${mode}) = ${actual}, expected ${expected}`);
    failed = true;
  }
}

const moduleCases = [
  ["/console", "/{module}/druid/index.html", "iboot-auth", "/console/iboot-auth/druid/index.html"],
  ["/console/", "/{module}/druid/index.html", "iboot-system", "/console/iboot-system/druid/index.html"],
];
for (const [base, template, module, expected] of moduleCases) {
  const actual = buildModuleUrl(base, template, module);
  if (actual !== expected) {
    console.error(`FAIL: buildModuleUrl(${base}, ${template}, ${module}) = ${actual}, expected ${expected}`);
    failed = true;
  }
}

if (failed) {
  process.exit(1);
}
console.log("console url resolution ok");
