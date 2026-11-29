#!/usr/bin/env python3
"""Static checks for the bilingual documentation lock file."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

NAVIGATION_SOURCES = {"docs/README.md", "docs/spike/README.md"}
CJK = re.compile(r"[一-鿿]")
FENCE = re.compile(r"```([^\n`]*)\n(.*?)```", re.S)
LANGUAGE_LINE = re.compile(r"^>\s*(语言：|Language:)\s*", re.M)
VERSION = re.compile(r"(?<![0-9.])\d+\.\d+(?:\.\d+)*(?![0-9.])")
NUMBER = re.compile(r"(?<![0-9.])\d{3,}(?![0-9.])")
URL = re.compile(r"https?://[^\s)>\]]+")
INLINE_CODE = re.compile(r"`([^`\n]+)`")


@dataclass(frozen=True)
class Issue:
    """A single validation finding."""

    code: str
    path: str
    message: str


def discover_sources(root: Path) -> list[str]:
    """Return every Chinese document covered by the bilingual lock."""
    root = Path(root)
    candidates: list[Path] = []
    docs = root / "docs"
    if docs.is_dir():
        candidates.extend(path for path in docs.glob("[0-9][0-9]-*.md") if path.is_file())
    for relative in ("docs/README.md", "docker/README.md", "scripts/README.md"):
        path = root / relative
        if path.is_file():
            candidates.append(path)
    spike = docs / "spike"
    if spike.is_dir():
        candidates.extend(path for path in spike.glob("*.md") if path.is_file())

    sources: list[str] = []
    for path in candidates:
        relative = path.relative_to(root).as_posix()
        if relative.startswith("docs/en/"):
            continue
        if relative in ("docker/README.en.md", "scripts/README.en.md"):
            continue
        sources.append(relative)
    return sorted(set(sources))


def load_lock(root: Path) -> dict:
    """Read the bilingual lock file."""
    return json.loads((Path(root) / "docs/en/i18n-lock.json").read_text(encoding="utf-8"))


def sha256_file(path: Path) -> str:
    """Return the SHA-256 digest of a file's raw bytes."""
    digest = hashlib.sha256()
    with Path(path).open("rb") as handle:
        for chunk in iter(lambda: handle.read(65536), b""):
            digest.update(chunk)
    return digest.hexdigest()


def check_inventory(root: Path, lock: dict) -> list[Issue]:
    """Check that pairs and pending cover exactly the documented scope."""
    discovered = set(discover_sources(root))
    listed = [pair.get("source") for pair in lock.get("pairs", [])] + list(lock.get("pending", []))
    issues: list[Issue] = []
    seen: set[str] = set()
    for source in listed:
        if not source:
            continue
        if source in seen:
            issues.append(Issue("inventory-duplicate", source, "source appears more than once"))
        seen.add(source)
    for source in sorted(discovered - seen):
        issues.append(Issue("inventory-missing", source, "source is not listed in pairs or pending"))
    for source in sorted(seen - discovered):
        issues.append(Issue("inventory-unknown", source, "source is not in the documented scope"))
    return issues


def check_hashes(root: Path, lock: dict) -> list[Issue]:
    """Check both sides of every locked pair against its recorded hash."""
    root = Path(root)
    issues: list[Issue] = []
    for pair in lock.get("pairs", []):
        source = pair.get("source", "")
        english = pair.get("en", "")
        source_path = root / source
        english_path = root / english
        if not source_path.is_file():
            issues.append(Issue("hash-source", source, "source file is missing"))
        elif sha256_file(source_path) != pair.get("sourceSha256"):
            issues.append(Issue("hash-source", source, "source hash does not match the lock"))
        if not english_path.is_file():
            issues.append(Issue("hash-en", english, "English file is missing"))
        elif sha256_file(english_path) != pair.get("enSha256"):
            issues.append(Issue("hash-en", english, "English hash does not match the lock"))
    return issues


def _read_texts(root: Path, source: str, english: str) -> tuple[str, str]:
    root = Path(root)
    return (
        (root / source).read_text(encoding="utf-8"),
        (root / english).read_text(encoding="utf-8"),
    )


def _strip_fences(text: str) -> str:
    return FENCE.sub("", text)


def _fence_blocks(text: str) -> list[tuple[str, int]]:
    blocks: list[tuple[str, int]] = []
    for language, body in FENCE.findall(text):
        marker = language.strip().split()[0] if language.strip() else ""
        blocks.append((marker, len(body.splitlines())))
    return blocks


def _headings(text: str) -> list[int]:
    return [len(match.group(1)) for match in re.finditer(r"^(#{1,6})\s+\S", _strip_fences(text), re.M)]


def _table_rows(text: str) -> list[int]:
    groups: list[list[str]] = []
    current: list[str] = []
    for line in _strip_fences(text).splitlines():
        if line.strip().startswith("|"):
            current.append(line)
        elif current:
            groups.append(current)
            current = []
    if current:
        groups.append(current)
    return [max(len(group) - 2, 0) for group in groups]


def check_language_line(zh_text: str, en_text: str, path: str) -> list[Issue]:
    """Check that both sides declare exactly one language switch line."""
    issues: list[Issue] = []
    if len(LANGUAGE_LINE.findall(zh_text)) != 1:
        issues.append(Issue("structure-language-line", path, "Chinese document must have exactly one language line"))
    if len(LANGUAGE_LINE.findall(en_text)) != 1:
        issues.append(Issue("structure-language-line", path, "English document must have exactly one language line"))
    return issues


def check_structure(root: Path, source: str, english: str) -> list[Issue]:
    """Compare headings, tables and fenced code blocks between a pair."""
    if source in NAVIGATION_SOURCES:
        return []
    zh_text, en_text = _read_texts(root, source, english)
    issues = check_language_line(zh_text, en_text, english)
    if _headings(zh_text) != _headings(en_text):
        issues.append(Issue("structure-headings", english, "heading levels differ from the Chinese source"))
    if _table_rows(zh_text) != _table_rows(en_text):
        issues.append(Issue("structure-tables", english, "table data row counts differ from the Chinese source"))
    if _fence_blocks(zh_text) != _fence_blocks(en_text):
        issues.append(Issue("structure-fences", english, "code block languages or line counts differ from the Chinese source"))
    return issues


def check_tokens(root: Path, source: str, english: str) -> list[Issue]:
    """Compare technical tokens that must survive translation unchanged."""
    if source in NAVIGATION_SOURCES:
        return []
    zh_text, en_text = _read_texts(root, source, english)
    issues: list[Issue] = []
    zh_spans = INLINE_CODE.findall(_strip_fences(zh_text))
    en_spans = INLINE_CODE.findall(_strip_fences(en_text))
    if not any(CJK.search(span) for span in zh_spans):
        if Counter(zh_spans) != Counter(en_spans):
            issues.append(Issue("token-inline-code", english, "inline code spans differ from the Chinese source"))
    if Counter(URL.findall(zh_text)) != Counter(URL.findall(en_text)):
        issues.append(Issue("token-url", english, "external URLs differ from the Chinese source"))
    if Counter(VERSION.findall(zh_text)) != Counter(VERSION.findall(en_text)):
        issues.append(Issue("token-version", english, "version tokens differ from the Chinese source"))
    if Counter(NUMBER.findall(zh_text)) != Counter(NUMBER.findall(en_text)):
        issues.append(Issue("token-number", english, "three-or-more-digit numbers differ from the Chinese source"))
    return issues


def run(root: Path, final: bool = False) -> list[Issue]:
    """Run all enabled checks for the repository."""
    root = Path(root)
    lock = load_lock(root)
    issues = check_inventory(root, lock) + check_hashes(root, lock)
    for pair in lock.get("pairs", []):
        source = pair.get("source", "")
        english = pair.get("en", "")
        if not (root / source).is_file() or not (root / english).is_file():
            continue
        if source in NAVIGATION_SOURCES:
            zh_text, en_text = _read_texts(root, source, english)
            issues.extend(check_language_line(zh_text, en_text, english))
        else:
            issues.extend(check_structure(root, source, english))
        issues.extend(check_tokens(root, source, english))
    if final:
        for source in lock.get("pending", []):
            issues.append(Issue("pending-not-empty", source, "pending document is not translated yet"))
    return issues


def main(argv: list[str] | None = None) -> int:
    """CLI entry point."""
    parser = argparse.ArgumentParser(description="Check bilingual documentation consistency.")
    parser.add_argument("--root", default=str(Path(__file__).resolve().parent.parent))
    args = parser.parse_args(argv)
    try:
        issues = run(Path(args.root), final=False)
    except (OSError, json.JSONDecodeError) as exc:
        print(f"[lock-invalid] docs/en/i18n-lock.json: {exc}", file=sys.stderr)
        return 2
    for issue in issues:
        print(f"[{issue.code}] {issue.path}: {issue.message}")
    return 1 if issues else 0


if __name__ == "__main__":
    raise SystemExit(main())
