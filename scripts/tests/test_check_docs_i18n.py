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
