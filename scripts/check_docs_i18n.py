#!/usr/bin/env python3
"""Static checks for the bilingual documentation lock file."""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from dataclasses import dataclass
from pathlib import Path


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


def run(root: Path, final: bool = False) -> list[Issue]:
    """Run all enabled checks for the repository."""
    lock = load_lock(root)
    issues = check_inventory(root, lock) + check_hashes(root, lock)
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
