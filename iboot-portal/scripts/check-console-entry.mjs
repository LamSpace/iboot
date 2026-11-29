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
const { resolveConsoleUrl } = await import(`${pathToFileURL(outfile).href}?t=${Date.now()}`);

const cases = [
  ["https://localhost:5601", "direct", "https://localhost:5601"],
  ["/druid/index.html", "direct", "https://localhost:5173/druid/index.html"],
  ["/druid/index.html", "proxy", "https://localhost:5173/druid/index.html"],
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

if (failed) {
  process.exit(1);
}
console.log("console url resolution ok");
