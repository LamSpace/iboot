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


def repo_with(tmp, source="docs/zh/01-项目概述.md", en="docs/en/01-project-overview.md"):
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
            lock = {"version": 1, "pairs": [], "pending": ["docs/zh/01-项目概述.md", "docs/99-nope.md"]}
            self.assertIn("inventory-unknown", [i.code for i in mod.check_inventory(root, lock)])

    def test_duplicate_membership_is_reported(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            pair = {"source": "docs/zh/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": "", "enSha256": ""}
            lock = {"version": 1, "pairs": [pair], "pending": ["docs/zh/01-项目概述.md"]}
            self.assertIn("inventory-duplicate", [i.code for i in mod.check_inventory(root, lock)])

    def test_discovery_excludes_root_readmes_and_english_tree(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            (root / "README.md").write_text("# Root\n", encoding="utf-8")
            (root / "docs/en/02-tech-stack.md").write_text("# T\n", encoding="utf-8")
            self.assertEqual(mod.discover_sources(root), ["docs/zh/01-项目概述.md"])


class HashTests(unittest.TestCase):
    def test_source_hash_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            pair = {"source": "docs/zh/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": "0" * 64, "enSha256": mod.sha256_file(root / "docs/en/01-project-overview.md")}
            self.assertIn("hash-source", [i.code for i in mod.check_hashes(root, {"pairs": [pair]})])

    def test_english_hash_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = repo_with(tmp)
            pair = {"source": "docs/zh/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": mod.sha256_file(root / "docs/zh/01-项目概述.md"), "enSha256": "0" * 64}
            self.assertIn("hash-en", [i.code for i in mod.check_hashes(root, {"pairs": [pair]})])


ZH = """# 标题

> 语言：[中文](./01-项目概述.md) · [English](../en/01-project-overview.md)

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

> Language: [English](./01-project-overview.md) · [中文](../zh/01-项目概述.md)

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
        (root / "docs/zh").mkdir(parents=True, exist_ok=True)
        (root / "docs/en").mkdir(parents=True, exist_ok=True)
        (root / "docs/zh/01-项目概述.md").write_text(zh, encoding="utf-8")
        (root / "docs/en/01-project-overview.md").write_text(en, encoding="utf-8")
        return root

    def test_table_and_fence_differences(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            codes = [i.code for i in mod.check_structure(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("structure-tables", codes)
            self.assertIn("structure-fences", codes)

    def test_heading_difference(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp, en=EN.replace("## Section One\n", ""))
            codes = [i.code for i in mod.check_structure(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("structure-headings", codes)

    def test_language_line_required(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp, en=EN.replace("> Language: [English](./01-project-overview.md) · [中文](../zh/01-项目概述.md)\n", ""))
            codes = [i.code for i in mod.check_structure(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("structure-language-line", codes)

    def test_navigation_pair_skips_structure(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "docs/zh").mkdir(parents=True, exist_ok=True)
            (root / "docs/en").mkdir()
            (root / "docs/zh/README.md").write_text(
                "# 文档\n\n> 语言：[中文](./README.md) · [English](../en/README.md)\n\n| A | B |\n|---|---|\n| 1 | 2 |\n",
                encoding="utf-8")
            (root / "docs/en/README.md").write_text(
                "# Docs\n\n> Language: [English](./README.md) · [中文](../zh/README.md)\n",
                encoding="utf-8")
            self.assertEqual(mod.check_structure(root, "docs/zh/README.md", "docs/en/README.md"), [])


class TokenTests(unittest.TestCase):
    def test_version_and_number_difference(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(
                tmp,
                zh=ZH + "\n版本 1.0.0，端口 8088。\n",
                en=EN + "\nVersion 1.0.1, port 8089.\n")
            codes = [i.code for i in mod.check_tokens(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertIn("token-version", codes)
            self.assertIn("token-number", codes)

    def test_url_difference(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp, zh=ZH + "\nhttps://a.example/x\n", en=EN + "\nhttps://b.example/y\n")
            self.assertIn("token-url", [i.code for i in mod.check_tokens(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_cjk_inline_code_may_change(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp, zh=ZH + "\n路径 `日志/<应用名>.log`\n", en=EN + "\nPath `logs/<app-name>.log`\n")
            codes = [i.code for i in mod.check_tokens(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertNotIn("token-inline-code", codes)

    def test_cjk_free_inline_code_must_match(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp, zh=ZH + "\n命令 `mvn clean`\n", en=EN + "\nCommand `mvn package`\n")
            self.assertIn("token-inline-code", [i.code for i in mod.check_tokens(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")])


class LinkTests(unittest.TestCase):
    def make(self, tmp):
        root = StructureTests().make(tmp)
        (root / "docs/en/02-tech-stack.md").write_text(
            "# Tech\n\n> Language: [English](./02-tech-stack.md) · [中文](../zh/02-技术栈.md)\n\n## Section\n",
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
            self.assertIn("link-missing", [i.code for i in mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_english_to_chinese_outside_language_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[中文](../zh/01-项目概述.md)\n", encoding="utf-8")
            self.assertIn("link-foreign-language", [i.code for i in mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_language_line_is_exempt(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            self.assertNotIn("link-foreign-language", [i.code for i in mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_allowed_non_english_targets(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[roadmap](../../ROADMAP.md) [root](../../README.md) [docker](../../docker/README.en.md) [scripts](../../scripts/README.en.md)\n",
                encoding="utf-8")
            self.assertEqual(mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md"), [])

    def test_missing_anchor(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[x](./02-tech-stack.md#nope)\n", encoding="utf-8")
            self.assertIn("link-anchor", [i.code for i in mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")])

    def test_roadmap_anchor_is_skipped(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = self.make(tmp)
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[roadmap](../../ROADMAP.md#nope)\n", encoding="utf-8")
            self.assertEqual(mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md"), [])


class CliTests(unittest.TestCase):
    def test_final_rejects_pending(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp)
            (root / "docs/en/i18n-lock.json").write_text(
                json.dumps({"version": 1, "pairs": [], "pending": ["docs/zh/01-项目概述.md"]}), encoding="utf-8")
            self.assertEqual(mod.main(["--root", str(root), "--final"]), 1)

    def test_report_exits_zero(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp)
            (root / "docs/en/i18n-lock.json").write_text(
                json.dumps({"version": 1, "pairs": [], "pending": ["docs/zh/01-项目概述.md"]}), encoding="utf-8")
            self.assertEqual(mod.main(["--root", str(root), "--report"]), 0)

    def test_update_hashes_preserves_membership(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(tmp)
            pair = {"source": "docs/zh/01-项目概述.md", "en": "docs/en/01-project-overview.md",
                    "sourceSha256": "0" * 64, "enSha256": "0" * 64}
            (root / "docs/en/i18n-lock.json").write_text(
                json.dumps({"version": 1, "pairs": [pair], "pending": []}), encoding="utf-8")
            self.assertEqual(mod.main(["--root", str(root), "--update-hashes"]), 0)
            lock = json.loads((root / "docs/en/i18n-lock.json").read_text(encoding="utf-8"))
            self.assertEqual(lock["pairs"][0]["sourceSha256"], mod.sha256_file(root / "docs/zh/01-项目概述.md"))
            self.assertEqual(lock["pairs"][0]["enSha256"], mod.sha256_file(root / "docs/en/01-project-overview.md"))

    def test_planned_english_target_is_allowed_until_final(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = LinkTests().make(tmp)
            (root / "docs/en/02-tech-stack.md").unlink()
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[future](./02-tech-stack.md)\n", encoding="utf-8")
            planned = {"docs/zh/02-技术栈.md": "docs/en/02-tech-stack.md"}
            self.assertEqual(
                mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md",
                                final=False, planned=planned),
                [])
            codes = [i.code for i in mod.check_links(
                root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md",
                final=True, planned=planned)]
            self.assertIn("link-missing", codes)


class PunctuationTests(unittest.TestCase):
    def test_url_before_language_punctuation_matches(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(
                tmp,
                zh=ZH + "\n见 `https://example.com/x`，如下\n",
                en=EN + "\nSee `https://example.com/x`: below\n")
            codes = [i.code for i in mod.check_tokens(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertNotIn("token-url", codes)

    def test_url_before_period_matches(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(
                tmp,
                zh=ZH + "\n访问 https://example.com/x。\n",
                en=EN + "\nVisit https://example.com/x.\n")
            codes = [i.code for i in mod.check_tokens(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertNotIn("token-url", codes)

    def test_license_target_is_allowed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = LinkTests().make(tmp)
            (root / "LICENSE").write_text("Apache-2.0\n", encoding="utf-8")
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[license](../../LICENSE)\n", encoding="utf-8")
            self.assertEqual(mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md"), [])


class NonMarkdownLinkTests(unittest.TestCase):
    def test_non_markdown_target_is_allowed(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = LinkTests().make(tmp)
            (root / "db").mkdir()
            (root / "db/V1.sql").write_text("select 1;\n", encoding="utf-8")
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[sql](../../db/V1.sql)\n", encoding="utf-8")
            self.assertEqual(
                mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md"),
                [])

    def test_placeholder_url_is_ignored(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = StructureTests().make(
                tmp,
                zh=ZH + "\n访问 https://<公开来源>/.well-known/x 失败\n",
                en=EN + "\nVisit https://<public-origin>/.well-known/x failed\n")
            codes = [i.code for i in mod.check_tokens(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md")]
            self.assertNotIn("token-url", codes)


class EncodedLinkTests(unittest.TestCase):
    def test_percent_encoded_target_is_decoded(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = LinkTests().make(tmp)
            (root / "docs/zh/27-TLS 与零信任操作指南.md").write_text("# 中文\n", encoding="utf-8")
            (root / "docs/zh/01-项目概述.md").write_text(
                "# 中文\n\n> 语言：[中文](./01-项目概述.md) · [English](../en/01-project-overview.md)\n\n"
                "[x](./27-TLS%20与零信任操作指南.md)\n", encoding="utf-8")
            (root / "docs/en/01-project-overview.md").write_text(
                EN + "\n[x](./27-tls-zero-trust-guide.md)\n", encoding="utf-8")
            planned = {"docs/zh/27-TLS 与零信任操作指南.md": "docs/en/27-tls-zero-trust-guide.md"}
            self.assertEqual(
                mod.check_links(root, "docs/zh/01-项目概述.md", "docs/en/01-project-overview.md",
                                planned=planned),
                [])
