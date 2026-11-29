import fs from "node:fs";
import path from "node:path";
import { pathToFileURL } from "node:url";
import { createRequire } from "node:module";

const require = createRequire(import.meta.url);
const { build } = require(require.resolve("esbuild", { paths: [path.dirname(require.resolve("vite"))] }));

const root = process.cwd();
const outfile = "/tmp/iboot-console-registry.mjs";

await build({
  entryPoints: [path.join(root, "src/consoles/registry.ts")],
  bundle: true,
  platform: "node",
  format: "esm",
  outfile,
});

const registry = await import(`${pathToFileURL(outfile).href}?t=${Date.now()}`);
const definitions = registry.consoleDefinitions;
const silo = registry.siloConsoleDefinition;

let failed = false;
function check(condition, message) {
  if (!condition) {
    console.error(`FAIL: ${message}`);
    failed = true;
  }
}

check(Array.isArray(definitions) && definitions.length === 11, "expected 11 console definitions");
check(Boolean(silo) && silo.id === "silo", "expected silo console definition");

const ids = new Set();
for (const definition of definitions) {
  check(!ids.has(definition.id), `duplicate console id: ${definition.id}`);
  ids.add(definition.id);
  check(Boolean(definition.titleKey), `${definition.id} missing titleKey`);
  check(Boolean(definition.descriptionKey), `${definition.id} missing descriptionKey`);
  check(Boolean(definition.urlKey), `${definition.id} missing urlKey`);
  check(Boolean(definition.permission), `${definition.id} missing permission`);
  check(["direct", "proxy"].includes(definition.linkMode), `${definition.id} invalid linkMode`);
  check(["none", "login"].includes(definition.credential), `${definition.id} invalid credential kind`);
}

const javaSource = fs.readFileSync(
  path.join(
    root,
    "../iboot-system/src/main/java/com/iboot/system/application/service/console/ConsoleDefinition.java",
  ),
  "utf8",
);
const javaPermissions = new Map(
  [...javaSource.matchAll(/([A-Z_]+)\("([a-z]+)", "([^"]+)", (?:true|false)\)/g)].map(
    (match) => [match[2], match[3]],
  ),
);
for (const definition of [...definitions, silo]) {
  check(
    javaPermissions.get(definition.id) === definition.permission,
    `${definition.id} permission differs from backend mapping`,
  );
}

const consoleModules = registry.consoleModules ?? [];
check(Array.isArray(consoleModules) && consoleModules.length === 7, "expected 7 console modules");

const druidDefinition = definitions.find((definition) => definition.id === "druid");
check(
  JSON.stringify(druidDefinition?.modules ?? []) === JSON.stringify(consoleModules),
  "druid console modules differ from consoleModules",
);

for (const profile of ["application-nacos.yml", "application-local.yml"]) {
  const yaml = fs.readFileSync(
    path.join(root, "../iboot-gateway/src/main/resources", profile),
    "utf8",
  );
  const routed = new Set(
    [...yaml.matchAll(/Path=\/console\/([a-z0-9-]+)\/\*\*/g)].map((match) => match[1]),
  );
  for (const module of consoleModules) {
    check(routed.has(module), `${profile} missing console route for ${module}`);
  }
  for (const module of routed) {
    check(consoleModules.includes(module), `${profile} has console route for unregistered module ${module}`);
  }
}

if (failed) {
  process.exit(1);
}
console.log("console registry ok");
