# 项目文档双语化实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 为除 `ROADMAP.md` 外的全部项目文档补齐英文版，并用锁文件与 CI 保证中英文内容可验证地一致。

**Architecture:** 中文文档路径保持不动，英文版放在 `docs/en/` 镜像目录（辅助 README 为同目录 `README.en.md`）。`docs/en/i18n-lock.json` 记录每组源文件与英文文件及两侧 SHA-256；Python 检查器做清单、哈希、结构、技术令牌、链接五类静态校验；GitHub Actions 在 PR 上运行，并设为 `master` 必过检查。

**Tech Stack:** Markdown、Python 3 标准库（`unittest`、`hashlib`、`json`、`re`）、GitHub Actions、OpenSpec 2.2.0。

**Spec:** `docs/superpowers/specs/2026-11-29-docs-bilingual-design.md`

## Global Constraints

- 中文版是唯一事实源；英文版是逐段镜像，不得增删内容、改变结论、弱化限制条件或改写例外。
- `ROADMAP.md` 不翻译；英文文档引用它时标注 “(Chinese)”，且不带锚点。
- 纳入锁文件的中文源文件共 **41** 个：`docs/01`–`docs/28`（28）、`docs/README.md`（1）、`docs/spike/` 下 README + 9 篇报告（10）、`docker/README.md`（1）、`scripts/README.md`（1）。
- 根 `README.md`、`README.zh-CN.md` 只做导航调整，不进锁文件，不参与结构与令牌校验。
- `docs/README.md` 与 `docs/spike/README.md` 是**导航对**：参与哈希与链接校验，跳过结构与令牌校验，允许在分批期间只列出已翻译文档。
- 英文文件路径与 slug 以设计文档 §6.1 的映射表为准；辅助 README 为 `docker/README.en.md`、`scripts/README.en.md`。
- 每对文档 H1 下必须有且仅有一行语言切换：中文 `> 语言：[中文](…) · [English](…)`；英文 `> Language: [English](…) · [中文](…)`。
- 代码块、行内代码、命令、环境变量、配置键、API 路径、外部 URL、版本号、端口逐字保留；代码块内的中文注释逐行翻译且行数不变。
- 行内代码若含中文，允许翻译（如 `日志/<应用名>.log` → `logs/<app-name>.log`）；中文源存在含中文行内代码时，该文档对跳过行内代码比较，其余令牌仍比较。
- 技术令牌比较范围：无中文的行内代码、外部 URL、`x.y.z` 形式版本号、3 位及以上独立整数。
- 检查器退出码：`0` 通过；`1` 发现问题；`2` 配置/用法错误。`--report` 始终退出 0；`--final` 要求 `pending` 为空。
- CI 工作流 `docs-i18n` 在 `pull_request` 上**不设路径过滤**；`docs-i18n / check` 设为 `master` 必过检查。
- 所有提交走功能分支与 PR；禁止直接提交 `master`。每批开始前先 `git checkout master && git pull --ff-only origin master`，再建批次分支；合并后用同样命令更新本地 `master`。
- OpenSpec 变更名 `add-bilingual-docs`，`skip_specs: true`；实施完成后归档。
- 实施完成后删除 `docs/superpowers/specs/2026-11-29-docs-bilingual-design.md`；`docs/superpowers/plans/` 下的本计划保留。

## Review Focus

- **中文源在翻译后被修改**：锁文件的 `sourceSha256` 与现值不符时必须失败；测试放在 Task 1。
- **英文单边改措辞但结构不变**：`enSha256` 必须发现；测试放在 Task 1。
- **英文文档在语言行之外链接中文文档**：必须报 `link-foreign-language`；语言行本身必须豁免；测试放在 Task 3。
- **语义漏译或弱化（如 must → may）但结构、令牌都相同**：机器检查发现不了，必须由独立复核覆盖；复核提示词放在各批次任务。
- **必过检查上下文名错误或 PR 路径过滤导致检查不出现**：用一次真实 PR 的检查结果确认上下文名；Task 13 在开启分支保护前验证。

---

### Task 0: OpenSpec 变更提案

**Files:**
- Create: `openspec/changes/add-bilingual-docs/proposal.md`
- Create: `openspec/changes/add-bilingual-docs/design.md`
- Create: `openspec/changes/add-bilingual-docs/tasks.md`
- Create: `openspec/changes/add-bilingual-docs/.openspec.yaml`

**Interfaces:**
- Produces: OpenSpec 变更名 `add-bilingual-docs`，后续批次在 `tasks.md` 中勾选进度，Task 13 归档。

- [ ] **Step 1: 创建变更目录**

Run: `openspec new change add-bilingual-docs`
Expected: 生成 `openspec/changes/add-bilingual-docs/`；`openspec list` 显示该变更。

- [ ] **Step 2: 写 `proposal.md`**

必须包含以下小节，事实取自本计划与设计文档：

```markdown
# Proposal

## Why

项目托管在 GitHub、面向国际用户，但除根 README 外全部文档只有中文版，英文 README 只能链接中文文档。

## What Changes

- 为 41 个中文文档新增英文版（docs/ 正文、文档索引、spike 报告、docker 与 scripts 的 README）。
- 新增 docs/en/i18n-lock.json 与 scripts/check-docs-i18n.sh，机器校验清单、哈希、结构、技术令牌与链接。
- 新增 .github/workflows/docs-i18n.yml，并设为 master 必过检查。
- 调整根 README、docs/README 的语言导航；补齐 spike 索引漏项。
- 不改变任何代码、构建、部署与运行时行为。

## Capabilities

### New Capabilities

无。本次是文档与 CI 工具，不引入产品能力。

### Modified Capabilities

无。

> 本变更在 .openspec.yaml 中设置 skip_specs: true。

## Impact

- docs/、docker/README.md、scripts/README.md、根 README。
- .github/workflows/、scripts/。
- 不涉及 Java 代码、Maven、Docker 配置、数据库或前端。
```

- [ ] **Step 3: 写 `design.md`**

把 `docs/superpowers/specs/2026-11-29-docs-bilingual-design.md` 的全文复制为 `design.md`，在首行前加一行说明：

```markdown
> 本设计是 `docs/superpowers/specs/2026-11-29-docs-bilingual-design.md` 的归档副本；实施完成后临时副本删除，本文件保留。
```

- [ ] **Step 4: 写 `tasks.md`**

按批次建立复选框，至少包含：

```markdown
# Tasks

- [ ] 1. 检查器、锁文件、CI 与术语表
- [ ] 2. 试点批次：索引、01、05
- [ ] 3. B1：02、03、04
- [ ] 4. B2：06、07、09、10
- [ ] 5. B3a：08、12、13、14
- [ ] 6. B3b：15、16、17、18、19
- [ ] 7. B4a：11、20、21、22、24、25、26、28
- [ ] 8. B4b：23、27
- [ ] 9. B5：spike 报告、docker 与 scripts README
- [ ] 10. 收尾：路由、全量校验、分支保护、归档 OpenSpec、删除临时设计
```

- [ ] **Step 5: 写 `.openspec.yaml`**

```yaml
schema: spec-driven
created: 2026-11-29
skip_specs: true
```

- [ ] **Step 6: 校验并提交**

Run: `openspec validate add-bilingual-docs --strict`
Expected: 通过，无 findings。

```bash
git checkout -b docs/i18n-tooling
git add openspec/changes/add-bilingual-docs docs/superpowers/specs docs/superpowers/plans
git commit -m "docs(i18n): 新增文档双语化设计与 OpenSpec 变更提案"
```

---

### Task 1: 检查器——清单与哈希

**Files:**
- Create: `scripts/check_docs_i18n.py`
- Create: `scripts/tests/test_check_docs_i18n.py`

**Interfaces:**
- Produces:
  - `@dataclass(frozen=True) class Issue(code: str, path: str, message: str)`
  - `discover_sources(root: Path) -> list[str]`：返回仓库相对 POSIX 路径，按字典序排序。
  - `load_lock(root: Path) -> dict`：读取 `docs/en/i18n-lock.json`。
  - `sha256_file(path: Path) -> str`：对原始字节做 SHA-256。
  - `check_inventory(root: Path, lock: dict) -> list[Issue]`
  - `check_hashes(root: Path, lock: dict) -> list[Issue]`
  - `main(argv: list[str] | None = None) -> int`

- [ ] **Step 1: 写失败测试**

创建 `scripts/tests/test_check_docs_i18n.py`，先覆盖清单与哈希：

```python
import importlib.util
import json
import tempfile
import unittest
from pathlib import Path

MODULE = Path(__file__).resolve().parents[1] / "check_docs_i18n.py"
spec = importlib.util.spec_from_file_location("check_docs_i18n", MODULE)
mod = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)


def repo_with(tmp, source="docs/01-项目概述.md", en="docs/en/01-project-overview.md"):
    root = Path(tmp)
    (root / source).parent.mkdir(parents=True, exist_ok=True)
    (root / source).write_text("# 标题\n", encoding="utf-8")
    (root / en).parent.mkdir(parents=True, exist_ok=True)
    (root / en).write_text("# Title\n", encoding="utf-8")
    (root / "docs/en/i18n-lock.json").write_text(json.dumps({"version": 1, "pairs": [], "pending": []}), encoding="utf-8")
    return root


class InventoryTests(unittest.TestCase):
    def test_missing_source_is_reported(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            lock = {"version": 1, "pairs": [], "pending": []}
            self.assertEqual([i.code for i in mod.check_inventory(root, lock)], ["inventory-missing"])

    def test_unknown_entry_is_reported(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            lock = {"version": 1, "pairs": [], "pending": ["docs/01-项目概述.md", "docs/99-nope.md"]}
            self.assertIn("inventory-unknown", [i.code for i in mod.check_inventory(root, lock)])

    def test_duplicate_membership_is_reported(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            pair = {"source": "docs/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": "", "enSha256": ""}
            lock = {"version": 1, "pairs": [pair], "pending": ["docs/01-项目概述.md"]}
            self.assertIn("inventory-duplicate", [i.code for i in mod.check_inventory(root, lock)])

    def test_discovery_excludes_root_readmes_and_english_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            (root / "README.md").write_text("# Root\n", encoding="utf-8")
            (root / "docs/en/02-tech-stack.md").write_text("# T\n", encoding="utf-8")
            self.assertEqual(mod.discover_sources(root), ["docs/01-项目概述.md"])


class HashTests(unittest.TestCase):
    def test_source_hash_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            pair = {"source": "docs/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": "0" * 64, "enSha256": mod.sha256_file(root / "docs/en/01-project-overview.md")}
            self.assertIn("hash-source", [i.code for i in mod.check_hashes(root, {"pairs": [pair]})])

    def test_english_hash_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            pair = {"source": "docs/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": mod.sha256_file(root / "docs/01-项目概述.md"), "enSha256": "0" * 64}
            self.assertIn("hash-en", [i.code for i in mod.check_hashes(root, {"pairs": [pair]})])
```

- [ ] **Step 2: 运行测试确认失败**

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: FAIL，`FileNotFoundError` 或 `ModuleNotFoundError`，因为 `check_docs_i18n.py` 不存在。

- [ ] **Step 3: 实现清单与哈希检查**

在 `scripts/check_docs_i18n.py` 中实现：

- `discover_sources`：匹配 `docs/[0-9][0-9]-*.md`、`docs/README.md`、`docs/spike/*.md`（含 README）、`docker/README.md`、`scripts/README.md`；排除 `docs/en/**` 与 `docker/README.en.md`、`scripts/README.en.md`。
- `check_inventory`：`pairs` 与 `pending` 的源集合必须等于 `discover_sources`；缺项 `inventory-missing`，多项 `inventory-unknown`，同一源同时出现在两处 `inventory-duplicate`。
- `check_hashes`：只对 `pairs` 校验两侧文件存在与哈希；中文不符 `hash-source`，英文不符 `hash-en`。
- `main`：解析 `--root`（默认脚本父目录的父目录），加载锁文件；失败时按 `[CODE] path: message` 逐行输出并返回 1；锁文件 JSON 非法返回 2。

- [ ] **Step 4: 运行测试确认通过**

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: PASS（6 个测试）。

- [ ] **Step 5: 提交**

```bash
git add scripts/check_docs_i18n.py scripts/tests/test_check_docs_i18n.py
git commit -m "docs(i18n): 增加文档双语检查器的清单与哈希校验"
```

---

### Task 2: 检查器——结构与技术令牌

**Files:**
- Modify: `scripts/check_docs_i18n.py`
- Modify: `scripts/tests/test_check_docs_i18n.py`

**Interfaces:**
- Consumes: Task 1 的 `Issue`、`load_lock`、`sha256_file`。
- Produces:
  - `NAVIGATION_SOURCES: set[str]`，值为 `{"docs/README.md", "docs/spike/README.md"}`。
  - `check_structure(root: Path, source: str, en: str) -> list[Issue]`
  - `check_tokens(root: Path, source: str, en: str) -> list[Issue]`
  - `run(root: Path, final: bool = False) -> list[Issue]`（本任务先接入结构与令牌，后续扩展链接）

- [ ] **Step 1: 写失败测试**

追加测试：

```python
ZH = """# 标题

> 语言：[中文](./01-项目概述.md) · [English](./en/01-project-overview.md)

## 第一节

| A | B |
|---|---|
| 1 | 2 |
| 3 | 4 |

```bash
echo a
echo b
```
"""

EN = """# Title

> Language: [English](./01-project-overview.md) · [中文](../01-项目概述.md)

## Section One

| A | B |
|---|---|
| 1 | 2 |

```bash
echo a
```
"""


class StructureTests(unittest.TestCase):
    def make(self, tmp, zh=ZH, en=EN):
        root = Path(tmp)
        (root / "docs").mkdir(parents=True, exist_ok=True)
        (root / "docs/en").mkdir(parents=True, exist_ok=True)
        (root / "docs/01-项目概述.md").write_text(zh, encoding="utf-8")
        (root / "docs/en/01-project-overview.md").write_text(en, encoding="utf-8")
        return root

    def test_table_and_fence_differences(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            codes = [i.code for i in mod.check_structure(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("structure-tables", codes)
            self.assertIn("structure-fences", codes)

    def test_heading_difference(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp, en=EN.replace("## Section One\n", ""))
            codes = [i.code for i in mod.check_structure(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("structure-headings", codes)

    def test_language_line_required(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp, en=EN.replace("> Language: [English](./01-project-overview.md) · [中文](../01-项目概述.md)\n", ""))
            codes = [i.code for i in mod.check_structure(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("structure-language-line", codes)

    def test_navigation_pair_skips_structure(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "docs").mkdir()
            (root / "docs/en").mkdir()
            (root / "docs/README.md").write_text(
                "# 文档\n\n> 语言：[中文](./README.md) · [English](./en/README.md)\n\n| A | B |\n|---|---|\n| 1 | 2 |\n",
                encoding="utf-8")
            (root / "docs/en/README.md").write_text(
                "# Docs\n\n> Language: [English](./README.md) · [中文](../README.md)\n",
                encoding="utf-8")
            self.assertEqual(mod.check_structure(root, "docs/README.md", "docs/en/README.md"), [])


class TokenTests(unittest.TestCase):
    def test_version_and_number_difference(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(
                tmp,
                zh=ZH + "\n版本 1.0.0，端口 8088。\n",
                en=EN + "\nVersion 1.0.1, port 8089.\n")
            codes = [i.code for i in mod.check_tokens(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("token-version", codes)
            self.assertIn("token-number", codes)

    def test_url_difference(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp, zh=ZH + "\nhttps://a.example/x\n", en=EN + "\nhttps://b.example/y\n")
            self.assertIn("token-url", [i.code for i in mod.check_tokens(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_cjk_inline_code_may_change(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp, zh=ZH + "\n路径 `日志/<应用名>.log`\n", en=EN + "\nPath `logs/<app-name>.log`\n")
            codes = [i.code for i in mod.check_tokens(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertNotIn("token-inline-code", codes)

    def test_cjk_free_inline_code_must_match(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp, zh=ZH + "\n命令 `mvn clean`\n", en=EN + "\nCommand `mvn package`\n")
            self.assertIn("token-inline-code", [i.code for i in mod.check_tokens(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")])
```

- [ ] **Step 2: 运行测试确认失败**

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: FAIL，`check_structure` 未定义。

- [ ] **Step 3: 实现结构与令牌检查**

- 结构：解析围栏外的 ATX 标题，比较层级序列；解析连续 `|` 行组成的表格，比较表格数量与数据行数；解析围栏块，比较数量、语言标记顺序、每块行数；检查两侧各有一行语言切换。
- 令牌：围栏外提取无中文行内代码、外部 URL、`\d+\.\d+(\.\d+)*`、3 位及以上独立整数（排除标题与有序列表标记）；比较多重集合。若中文源存在含中文的行内代码，整个文档对跳过行内代码比较，其余令牌照常比较。
- `run`：对每个 `pairs` 条目先跑语言行检查（所有对都跑），再跑结构（跳过 `NAVIGATION_SOURCES`），最后跑令牌（同样跳过导航对）。

- [ ] **Step 4: 运行测试确认通过**

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: PASS（全部测试）。

- [ ] **Step 5: 提交**

```bash
git add scripts/check_docs_i18n.py scripts/tests/test_check_docs_i18n.py
git commit -m "docs(i18n): 增加结构与技术令牌校验"
```

---

### Task 3: 检查器——链接、CLI 模式与入口脚本

**Files:**
- Modify: `scripts/check_docs_i18n.py`
- Modify: `scripts/tests/test_check_docs_i18n.py`
- Create: `scripts/check-docs-i18n.sh`

**Interfaces:**
- Produces:
  - `check_links(root: Path, source: str, en: str) -> list[Issue]`
  - `main` 支持 `--root PATH`、`--report`、`--final`、`--update-hashes`。
  - `scripts/check-docs-i18n.sh`：`exec python3 "$(dirname "$0")/check_docs_i18n.py" "$@"`。

- [ ] **Step 1: 写失败测试**

追加测试：

```python
class LinkTests(unittest.TestCase):
    def make(self, tmp):
        root = StructureTests().make(tmp)
        (root / "docs/en/02-tech-stack.md").write_text(
            "# Tech\n\n> Language: [English](./02-tech-stack.md) · [中文](../02-技术栈.md)\n\n## Section\n",
            encoding="utf-8")
        (root / "ROADMAP.md").write_text("# Roadmap\n\n## Cloud Native\n", encoding="utf-8")
        (root / "README.md").write_text("# Root\n", encoding="utf-8")
        (root / "docker").mkdir()
        (root / "docker/README.en.md").write_text("# Docker\n", encoding="utf-8")
        (root / "scripts").mkdir()
        (root / "scripts/README.en.md").write_text("# Scripts\n", encoding="utf-8")
        return root

    def test_missing_target(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[missing](./99-nope.md)\n", encoding="utf-8")
            self.assertIn("link-missing", [i.code for i in mod.check_links(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_english_to_chinese_outside_language_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[中文](../01-项目概述.md)\n", encoding="utf-8")
            self.assertIn("link-foreign-language", [i.code for i in mod.check_links(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_language_line_is_exempt(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            self.assertNotIn("link-foreign-language", [i.code for i in mod.check_links(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_allowed_non_english_targets(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[roadmap](../../ROADMAP.md) [root](../../README.md) [docker](../../docker/README.en.md) [scripts](../../scripts/README.en.md)\n",
                encoding="utf-8")
            self.assertEqual(mod.check_links(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md"), [])

    def test_missing_anchor(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[x](./02-tech-stack.md#nope)\n", encoding="utf-8")
            self.assertIn("link-anchor", [i.code for i in mod.check_links(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_roadmap_anchor_is_skipped(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[roadmap](../../ROADMAP.md#nope)\n", encoding="utf-8")
            self.assertEqual(mod.check_links(root, "docs/01-项目概述.md", "docs/en/01-project-overview.md"), [])


class CliTests(unittest.TestCase):
    def test_final_rejects_pending(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp)
            (root / "docs/en/i18n-lock.json").write_text(
                json.dumps({"version": 1, "pairs": [], "pending": ["docs/01-项目概述.md"]}), encoding="utf-8")
            self.assertEqual(mod.main(["--root", str(root), "--final"]), 1)

    def test_report_exits_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp)
            (root / "docs/en/i18n-lock.json").write_text(
                json.dumps({"version": 1, "pairs": [], "pending": ["docs/01-项目概述.md"]}), encoding="utf-8")
            self.assertEqual(mod.main(["--root", str(root), "--report"]), 0)

    def test_update_hashes_preserves_membership(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp)
            pair = {"source": "docs/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": "0" * 64, "enSha256": "0" * 64}
            (root / "docs/en/i18n-lock.json").write_text(
                json.dumps({"version": 1, "pairs": [pair], "pending": []}), encoding="utf-8")
            self.assertEqual(mod.main(["--root", str(root), "--update-hashes"]), 0)
            lock = json.loads((root / "docs/en/i18n-lock.json").read_text(encoding="utf-8"))
            self.assertEqual(lock["pairs"][0]["sourceSha256"], mod.sha256_file(root / "docs/01-项目概述.md"))
            self.assertEqual(lock["pairs"][0]["enSha256"], mod.sha256_file(root / "docs/en/01-project-overview.md"))
```

- [ ] **Step 2: 运行测试确认失败**

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: FAIL，`check_links` 未定义或 `main` 不支持参数。

- [ ] **Step 3: 实现链接检查与 CLI**

- 链接解析支持 `[text](target)` 与 `[text](<target>)`，忽略 `http(s)://`、`mailto:`、纯锚点。
- 英文文档的相对链接：目标不存在 `link-missing`；指向中文文档且不在语言行 `link-foreign-language`；目标不在 `docs/en/` 且不在允许列表（`ROADMAP.md`、根 `README.md`、`docker/README.en.md`、`scripts/README.en.md`）`link-foreign-language`。
- 锚点：目标为英文 Markdown 时，按 GitHub 规则生成 slug（小写、去标点、空格转 `-`、重复标题追加 `-1`/`-2`）并校验；`ROADMAP.md` 与外部 URL 跳过。
- 语言行识别：整行匹配 `^>\s*(语言：|Language:)`，该行不参与链接语言校验。
- `--final`：`pending` 非空时报 `pending-not-empty` 并返回 1。
- `--report`：输出后返回 0。
- `--update-hashes`：只重算 `pairs` 两侧哈希并写回，保持 `pairs`/`pending` 成员不变。

- [ ] **Step 4: 创建入口脚本**

`scripts/check-docs-i18n.sh`：

```bash
#!/usr/bin/env bash
set -euo pipefail
exec python3 "$(dirname "$0")/check_docs_i18n.py" "$@"
```

Run: `chmod +x scripts/check-docs-i18n.sh`

- [ ] **Step 5: 运行测试确认通过**

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: PASS（全部测试）。

- [ ] **Step 6: 提交**

```bash
git add scripts/check_docs_i18n.py scripts/tests/test_check_docs_i18n.py scripts/check-docs-i18n.sh
git commit -m "docs(i18n): 增加链接校验、CLI 模式与检查入口"
```

---

### Task 4: 初始锁文件、CI 与术语表

**Files:**
- Create: `docs/en/i18n-lock.json`
- Create: `.github/workflows/docs-i18n.yml`
- Create: `docs/en/GLOSSARY.md`

**Interfaces:**
- Consumes: Task 3 的检查器。
- Produces: 全量 `pending` 的锁文件；CI 工作流 `docs-i18n`，job `check`。

- [ ] **Step 1: 生成初始锁文件**

Run:

```bash
python3 - <<'PY'
import importlib.util, json
from pathlib import Path
p = Path("scripts/check_docs_i18n.py")
spec = importlib.util.spec_from_file_location("check_docs_i18n", p)
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
root = Path(".").resolve()
lock = {"version": 1, "pairs": [], "pending": m.discover_sources(root)}
Path("docs/en/i18n-lock.json").write_text(json.dumps(lock, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(len(lock["pending"]))
PY
```

Expected: 输出 `41`，文件包含全部 41 个源路径。

- [ ] **Step 2: 写 CI 工作流**

`.github/workflows/docs-i18n.yml`：

```yaml
name: docs-i18n

on:
  pull_request:
  push:
    branches: [master]
    paths:
      - 'docs/**'
      - 'docker/README*.md'
      - 'scripts/README*.md'
      - 'scripts/check-docs-i18n.sh'
      - 'scripts/check_docs_i18n.py'
      - 'scripts/tests/**'

jobs:
  check:
    name: check
    runs-on: ubuntu-latest
    timeout-minutes: 5
    steps:
      - uses: actions/checkout@v4
      - name: 检查器单元测试
        run: python3 -m unittest discover -s scripts/tests -v
      - name: 文档双语检查
        run: bash scripts/check-docs-i18n.sh
```

- [ ] **Step 3: 写术语表**

`docs/en/GLOSSARY.md` 头部：

```markdown
# Translation Glossary

Fixed renderings used across the English documentation. When a term is not here, follow the
existing English usage in the codebase and keep it consistent within the document.
```

正文至少包含设计文档 §6.6 的 10 个术语，并补充：

| 中文 | English |
|---|---|
| 网关 | gateway |
| 服务发现 | service discovery |
| 分布式事务 | distributed transaction |
| 可靠事件投递 | reliable event delivery |
| 表级/键级最小权限 | table- and key-level least privilege |
| 错误预算 | error budget |
| 数据源 | data source |
| 定时任务 | scheduled job |
| 个人访问令牌 | personal access token |

- [ ] **Step 4: 本地验证**

Run: `bash scripts/check-docs-i18n.sh`
Expected: `0 issue(s)`，退出码 0。

Run: `bash scripts/check-docs-i18n.sh --final`
Expected: 报 `pending-not-empty`，退出码 1（这是预期的过渡状态门禁）。

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: PASS。

- [ ] **Step 5: 提交、开 PR、合并**

```bash
git add docs/en/i18n-lock.json docs/en/GLOSSARY.md .github/workflows/docs-i18n.yml
git commit -m "docs(i18n): 初始化锁文件、术语表与 CI 检查"
git push -u origin docs/i18n-tooling
gh pr create --base master --head docs/i18n-tooling --title "docs(i18n): 建立文档双语检查与 CI" --body "新增双语检查器、锁文件、术语表与 docs-i18n 工作流。"
```

Expected: PR 上 `docs-i18n / check` 通过；随后 `gh pr merge <n> --merge --delete-branch`，本地 `git checkout master && git pull --ff-only origin master`。

---

### Task 5: 试点批次 P——索引、01、05

**Files:**
- Create: `docs/en/01-project-overview.md`
- Create: `docs/en/05-quick-start.md`
- Create: `docs/en/README.md`
- Modify: `docs/01-项目概述.md`、`docs/05-快速开始.md`、`docs/README.md`（仅语言行与过时说明）
- Modify: `docs/en/i18n-lock.json`
- Modify: `README.md`（`docs/05` 与 `docs/README.md` 的链接）

**Interfaces:**
- Consumes: 检查器与锁文件。
- Produces: 首个锁定的 `pairs` 条目，作为后续批次的样板。

- [ ] **Step 1: 翻译 `docs/01-项目概述.md`**

按 Global Constraints 创建 `docs/en/01-project-overview.md`。H1 下第一行：

```markdown
> Language: [English](./01-project-overview.md) · [中文](../01-项目概述.md)
```

- [ ] **Step 2: 翻译 `docs/05-快速开始.md`**

创建 `docs/en/05-quick-start.md`，语言行同上（文件名替换）。

- [ ] **Step 3: 创建英文索引**

`docs/en/README.md` 沿用中文索引的章节结构（阅读路径、文档目录的入门/开发/运维/历史证据分组、项目结构），分批期间每个分组只列出已翻译文档：

```markdown
# iBoot Documentation

> Language: [English](./README.md) · [中文](../README.md)

The Chinese version is the source of truth. English documents are kept in sync by
`scripts/check-docs-i18n.sh` and the `docs-i18n` CI check.

## Reading paths

- [01 Project Overview](./01-project-overview.md)
- [05 Quick Start](./05-quick-start.md)

## Documentation

### Getting started

- [01 Project Overview](./01-project-overview.md)
- [05 Quick Start](./05-quick-start.md)

## Roadmap

- [ROADMAP](../../ROADMAP.md) — Chinese only
```

后续批次在此基础上补行；最终批次按中文索引补齐全部分组。

- [ ] **Step 4: 给中文文档加语言行**

在 `docs/01-项目概述.md`、`docs/05-快速开始.md` 的 H1 下加：

```markdown
> 语言：[中文](./01-项目概述.md) · [English](./en/01-project-overview.md)
```

`docs/README.md` 顶部已有语言行，改为：

```markdown
> 语言：[中文](./README.md) · [English](./en/README.md)
```

并删除“`docs/` 下的详细文档目前以中文维护”的说明。

- [ ] **Step 5: 移入 pairs 并校验**

把 `docs/01-项目概述.md`、`docs/05-快速开始.md`、`docs/README.md` 从 `pending` 移到 `pairs`，补 `en` 路径，然后：

Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`
Expected: `0 issue(s)`。

- [ ] **Step 6: 独立复核**

派一个未参与翻译的独立子代理，提示词：

```text
对照阅读 docs/01-项目概述.md（中文）与 docs/en/01-project-overview.md，以及 05 的对应文件。
报告：漏译/多译、结论或限制条件被弱化（must/may 等）、数字/版本/命令/路径变化、链接或锚点错误、
与 docs/en/GLOSSARY.md 不一致的术语。不要报告风格偏好。按文件和行号列出，标严重程度。
```

修正后重新运行 `--update-hashes` 与检查器，预期 `0 issue(s)`。

- [ ] **Step 7: 调整根 README 链接**

`README.md` 中 `docs/05` 与 `docs/README.md` 的链接改指 `docs/en/05-quick-start.md` 与
`docs/en/README.md`。中文 README 不变。

- [ ] **Step 8: 提交、PR、合并**

```bash
git checkout -b docs/i18n-pilot
git add docs README.md
git commit -m "docs(i18n): 试点翻译文档索引、项目概述与快速开始"
git push -u origin docs/i18n-pilot
gh pr create --base master --head docs/i18n-pilot --title "docs(i18n): 试点批次 P" --body "索引、01、05 双语；验证锁文件、语言行与检查器。"
```

合并后更新本地 `master`，并勾选 OpenSpec `tasks.md` 第 2 项。

---

### Task 6: 批次 B1——02、03、04

**Files:**
- Create: `docs/en/02-tech-stack.md`、`docs/en/03-architecture.md`、`docs/en/04-feature-modules.md`
- Modify: `docs/02-技术栈.md`、`docs/03-架构设计.md`、`docs/04-功能模块.md`（仅语言行）
- Modify: `docs/en/README.md`、`docs/en/i18n-lock.json`、`README.md`（02、03、04 的链接）

- [ ] **Step 1: 翻译 `docs/02-技术栈.md`**

按 Global Constraints 创建 `docs/en/02-tech-stack.md`。

- [ ] **Step 2: 翻译 `docs/03-架构设计.md`**

创建 `docs/en/03-architecture.md`。

- [ ] **Step 3: 翻译 `docs/04-功能模块.md`**

创建 `docs/en/04-feature-modules.md`。

- [ ] **Step 4: 加语言行并更新索引**

三篇中文文档 H1 下加对应语言行；`docs/en/README.md` 增加三行链接。

- [ ] **Step 5: 锁定与校验**

三条从 `pending` 移入 `pairs`，Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`
Expected: `0 issue(s)`。

- [ ] **Step 6: 独立复核**

使用 Task 5 Step 6 的提示词，替换文件对；修正后重新计算哈希并校验。

- [ ] **Step 7: 更新根 README 并提交**

`README.md` 中 02、03、04 的链接改指英文版。提交、PR `docs/i18n-b1`、合并，勾选 OpenSpec `tasks.md` 第 3 项。

---

### Task 7: 批次 B2——06、07、09、10

**Files:**
- Create: `docs/en/06-api-integration.md`、`docs/en/07-database-design.md`、`docs/en/09-backend-architecture.md`、`docs/en/10-backend-configuration.md`
- Modify: `docs/06-API 集成.md`、`docs/07-数据库设计.md`、`docs/09-后端技术架构详解.md`、`docs/10-后端配置详解.md`（仅语言行）
- Modify: `docs/en/README.md`、`docs/en/i18n-lock.json`

- [ ] **Step 1: 翻译 06** → `docs/en/06-api-integration.md`
- [ ] **Step 2: 翻译 07** → `docs/en/07-database-design.md`
- [ ] **Step 3: 翻译 09** → `docs/en/09-backend-architecture.md`
- [ ] **Step 4: 翻译 10** → `docs/en/10-backend-configuration.md`
- [ ] **Step 5: 加语言行、更新英文索引**
- [ ] **Step 6: 移入 pairs，Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`** → `0 issue(s)`
- [ ] **Step 7: 独立复核**（Task 5 Step 6 提示词），修正后重新校验
- [ ] **Step 8: 提交、PR `docs/i18n-b2`、合并，勾选 OpenSpec `tasks.md` 第 4 项**

---

### Task 8: 批次 B3a——08、12、13、14

**Files:**
- Create: `docs/en/08-deployment.md`、`docs/en/12-two-level-cache.md`、`docs/en/13-cloudevents.md`、`docs/en/14-mapstruct.md`
- Modify: `docs/08-部署指南.md`、`docs/12-二级缓存设计.md`、`docs/13-CloudEvents 集成.md`、`docs/14-MapStruct 集成.md`（仅语言行）
- Modify: `docs/en/README.md`、`docs/en/i18n-lock.json`、`README.md`（08 的链接）

- [ ] **Step 1: 翻译 08** → `docs/en/08-deployment.md`
- [ ] **Step 2: 翻译 12** → `docs/en/12-two-level-cache.md`
- [ ] **Step 3: 翻译 13** → `docs/en/13-cloudevents.md`
- [ ] **Step 4: 翻译 14** → `docs/en/14-mapstruct.md`
- [ ] **Step 5: 加语言行、更新英文索引、更新根 README 的 08 链接**
- [ ] **Step 6: 移入 pairs，Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`** → `0 issue(s)`
- [ ] **Step 7: 独立复核**，修正后重新校验
- [ ] **Step 8: 提交、PR `docs/i18n-b3a`、合并，勾选 OpenSpec `tasks.md` 第 5 项**

---

### Task 9: 批次 B3b——15、16、17、18、19

**Files:**
- Create: `docs/en/15-sse-push.md`、`docs/en/16-virtual-threads.md`、`docs/en/17-i18n-design.md`、`docs/en/18-i18n-development-guide.md`、`docs/en/19-javadoc-guide.md`
- Modify: `docs/15-SSE 推送集成.md`、`docs/16-虚拟线程指南.md`、`docs/17-国际化设计.md`、`docs/18-国际化开发指南.md`、`docs/19-JavaDoc 规范.md`（仅语言行）
- Modify: `docs/en/README.md`、`docs/en/i18n-lock.json`

- [ ] **Step 1: 翻译 15** → `docs/en/15-sse-push.md`
- [ ] **Step 2: 翻译 16** → `docs/en/16-virtual-threads.md`
- [ ] **Step 3: 翻译 17** → `docs/en/17-i18n-design.md`
- [ ] **Step 4: 翻译 18** → `docs/en/18-i18n-development-guide.md`
- [ ] **Step 5: 翻译 19** → `docs/en/19-javadoc-guide.md`
- [ ] **Step 6: 加语言行、更新英文索引**
- [ ] **Step 7: 移入 pairs，Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`** → `0 issue(s)`
- [ ] **Step 8: 独立复核**，修正后重新校验
- [ ] **Step 9: 提交、PR `docs/i18n-b3b`、合并，勾选 OpenSpec `tasks.md` 第 6 项**

---

### Task 10: 批次 B4a——11、20、21、22、24、25、26、28

**Files:**
- Create: `docs/en/11-observability.md`、`docs/en/20-notification-guide.md`、`docs/en/21-backup-restore-guide.md`、`docs/en/22-ai-workbench-guide.md`、`docs/en/24-skywalking-tempo-comparison.md`、`docs/en/25-developer-cli-guide.md`、`docs/en/26-ci-and-pat.md`、`docs/en/28-tls-zero-trust-baseline.md`
- Modify: 对应 8 篇中文文档（仅语言行）
- Modify: `docs/en/README.md`、`docs/en/i18n-lock.json`、`README.md`（11、22、25 的链接）

- [ ] **Step 1: 翻译 11** → `docs/en/11-observability.md`
- [ ] **Step 2: 翻译 20** → `docs/en/20-notification-guide.md`
- [ ] **Step 3: 翻译 21** → `docs/en/21-backup-restore-guide.md`
- [ ] **Step 4: 翻译 22** → `docs/en/22-ai-workbench-guide.md`
- [ ] **Step 5: 翻译 24** → `docs/en/24-skywalking-tempo-comparison.md`
- [ ] **Step 6: 翻译 25** → `docs/en/25-developer-cli-guide.md`
- [ ] **Step 7: 翻译 26** → `docs/en/26-ci-and-pat.md`
- [ ] **Step 8: 翻译 28** → `docs/en/28-tls-zero-trust-baseline.md`
- [ ] **Step 9: 加语言行、更新英文索引、更新根 README 链接**
- [ ] **Step 10: 移入 pairs，Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`** → `0 issue(s)`
- [ ] **Step 11: 独立复核**（大文档 11 逐节复核），修正后重新校验
- [ ] **Step 12: 提交、PR `docs/i18n-b4a`、合并，勾选 OpenSpec `tasks.md` 第 7 项**

---

### Task 11: 批次 B4b——23、27

**Files:**
- Create: `docs/en/23-microservice-foundation-guide.md`、`docs/en/27-tls-zero-trust-guide.md`
- Modify: `docs/23-微服务底座操作指南.md`、`docs/27-TLS 与零信任操作指南.md`（仅语言行）
- Modify: `docs/en/README.md`、`docs/en/i18n-lock.json`、`README.md`（23、27 的链接）

- [ ] **Step 1: 翻译 23**（121 KB，分节推进，保持每节标题、表格与代码块一一对应）→ `docs/en/23-microservice-foundation-guide.md`
- [ ] **Step 2: 翻译 27**（76 KB）→ `docs/en/27-tls-zero-trust-guide.md`
- [ ] **Step 3: 加语言行、更新英文索引、更新根 README 链接**
- [ ] **Step 4: 移入 pairs，Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`** → `0 issue(s)`
- [ ] **Step 5: 独立复核**（两篇逐节复核，重点看命令、证书路径、端口与例外清单），修正后重新校验
- [ ] **Step 6: 提交、PR `docs/i18n-b4b`、合并，勾选 OpenSpec `tasks.md` 第 8 项**

---

### Task 12: 批次 B5——spike、docker 与 scripts README

**Files:**
- Create: `docs/en/spike/README.md` 与 9 篇英文报告（文件名沿用现有英文名）
- Create: `docker/README.en.md`、`scripts/README.en.md`
- Modify: `docs/spike/README.md`、`docker/README.md`、`scripts/README.md`（语言行；spike 索引另补漏项）
- Modify: `docs/en/README.md`、`docs/en/i18n-lock.json`、`README.md`（docker 与 scripts 的链接）

- [ ] **Step 1: 翻译 `docs/spike/` 的 9 篇报告与 README**

`docs/en/spike/` 下文件名与中文侧一致（`ai-1.1-spike-report.md` 等）；索引 `README.md` 使用英文。

- [ ] **Step 2: 翻译 `docker/README.md`** → `docker/README.en.md`
- [ ] **Step 3: 翻译 `scripts/README.md`** → `scripts/README.en.md`
- [ ] **Step 4: 加语言行并补 spike 索引漏项**

三个中文 README 与 9 篇中文报告加语言行。在 `docs/spike/README.md` 与英文索引中补上
`log-search-tls-spike-report.md` 一行。

- [ ] **Step 5: 移入 pairs，更新英文索引与根 README**

`README.md` 中 `docker/README.md` 与 `scripts/README.md` 的链接改指 `README.en.md`。

Run: `bash scripts/check-docs-i18n.sh --update-hashes && bash scripts/check-docs-i18n.sh`
Expected: `0 issue(s)`。

- [ ] **Step 6: 独立复核**，修正后重新校验
- [ ] **Step 7: 提交、PR `docs/i18n-b5`、合并，勾选 OpenSpec `tasks.md` 第 9 项**

---

### Task 13: 收尾——路由、全量校验、分支保护、归档与清理

**Files:**
- Modify: `README.md`、`README.zh-CN.md`、`docs/README.md`、`docs/en/README.md`
- Delete: `docs/superpowers/specs/2026-11-29-docs-bilingual-design.md`
- Move: `openspec/changes/add-bilingual-docs/` → `openspec/changes/archive/<date>-add-bilingual-docs/`

- [ ] **Step 1: 根 README 路由收尾**

`README.md`：所有文档链接指向 `docs/en/` 英文版；移除已不成立的 “(Chinese)” 标注，`ROADMAP` 除外；
确认文档导航表 7 行全部为英文目标。

`README.zh-CN.md`：链接保持中文；删除“英文 README 是默认概览；docs/ 下详细文档以中文维护”的过时说明。

- [ ] **Step 2: 英文索引完整性**

确认 `docs/en/README.md` 列出全部 28 篇英文正文、spike 索引与 9 篇报告、docker 与 scripts 的英文 README，
并人工核对章节结构与中文索引一致。
Run: `python3 - <<'PY'`（读取锁文件，检查每个 `pairs[].en` 路径是否出现在英文索引中）：

```bash
python3 - <<'PY'
import json, os, pathlib
lock = json.loads(pathlib.Path("docs/en/i18n-lock.json").read_text(encoding="utf-8"))
index = pathlib.Path("docs/en/README.md").read_text(encoding="utf-8")
missing = []
for pair in lock["pairs"]:
    rel = os.path.relpath(pair["en"], "docs/en").replace(os.sep, "/")
    link = rel if rel.startswith("..") else "./" + rel
    if link not in index:
        missing.append(link)
print("missing:", missing)
PY
```

Expected: `missing: []`。

- [ ] **Step 3: 全量校验**

Run: `bash scripts/check-docs-i18n.sh --final`
Expected: `0 issue(s)`（`pending` 为空）。

Run: `python3 -m unittest discover -s scripts/tests -v`
Expected: PASS。

- [ ] **Step 4: 最终人工抽查**

派独立子代理抽查 3 篇：`01`、`23`、`27`，使用 Task 5 Step 6 的提示词。确认无漏译、无内容增删、
限制条件与例外与中文一致。

- [ ] **Step 5: 归档 OpenSpec 变更**

先把 `openspec/changes/add-bilingual-docs/tasks.md` 全部勾选，然后：

Run: `openspec archive add-bilingual-docs --skip-specs -y`
Expected: 目录移动到 `openspec/changes/archive/<date>-add-bilingual-docs/`；`openspec list` 无活动变更。

Run: `openspec validate --archived`
Expected: 通过。

- [ ] **Step 6: 删除临时设计文档**

Run:

```bash
rm docs/superpowers/specs/2026-11-29-docs-bilingual-design.md
rmdir docs/superpowers/specs 2>/dev/null || true
```

- [ ] **Step 7: 提交、PR `docs/i18n-final`、合并**

```bash
git checkout -b docs/i18n-final
git add README.md README.zh-CN.md docs openspec
git commit -m "docs(i18n): 完成全部文档双语化并归档变更"
git push -u origin docs/i18n-final
gh pr create --base master --head docs/i18n-final --title "docs(i18n): 收尾与归档" --body "完成英文路由、全量校验、OpenSpec 归档与临时设计清理。"
```

Expected: `docs-i18n / check` 在 PR 上通过；合并后更新本地 `master`。

- [ ] **Step 8: 开启必过检查**

**先向用户确认这次仓库配置变更。** 然后从最终 PR 的检查结果确认上下文名：

Run: `gh pr checks <final-pr-number>`
Expected: 看到 `docs-i18n / check`。

若名称不同，以上一步实际显示的名称为准。然后：

```bash
gh api --method PUT repos/LamSpace/iboot/branches/master/protection --input - <<'JSON'
{
  "required_status_checks": {
    "strict": false,
    "contexts": ["docs-i18n / check"]
  },
  "enforce_admins": false,
  "required_pull_request_reviews": {
    "dismiss_stale_reviews": false,
    "require_code_owner_reviews": false,
    "required_approving_review_count": 0
  },
  "restrictions": null,
  "allow_force_pushes": false,
  "allow_deletions": false
}
JSON
```

Run: `gh api repos/LamSpace/iboot/branches/master/protection --jq '.required_status_checks.contexts'`
Expected: `["docs-i18n / check"]`。

- [ ] **Step 9: 收尾验证**

Run: `git status --short`
Expected: 干净；工作区无未提交改动。

Run: `bash scripts/check-docs-i18n.sh --final`
Expected: `0 issue(s)`。
