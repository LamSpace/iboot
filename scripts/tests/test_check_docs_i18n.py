import importlib.util
import json
import sys
import tempfile
import unittest
from pathlib import Path

MODULE = Path(__file__).resolve().parents[1] / "check_docs_i18n.py"
spec = importlib.util.spec_from_file_location("check_docs_i18n", MODULE)
mod = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = mod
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
