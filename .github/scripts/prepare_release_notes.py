#!/usr/bin/env python3
"""Prepare GitHub release notes and validate localized in-app notes for a tag."""

import argparse
import json
import os
import re
import sys

CHECK_LINK_RE = re.compile(r"\]\((?:\./)?(checks/[^)\s]+)\)")


def prepare_notes(tag: str, output_path: str, repo: str) -> None:
    notes_path = os.path.join("docs", "releases", f"{tag}.md")
    if not os.path.isfile(notes_path):
        sys.exit(f"::error::No release notes at {notes_path}")

    app_notes_path = os.path.join("docs", "releases", "notes", f"{tag}.json")
    if os.path.isfile(app_notes_path):
        try:
            with open(app_notes_path, encoding="utf-8") as f:
                data = json.load(f)
        except Exception as exc:
            sys.exit(f"::error::Invalid JSON in {app_notes_path}: {exc}")
        if not isinstance(data, dict) or not isinstance(data.get("en"), str) or not data["en"].strip():
            sys.exit(f"::error::{app_notes_path} must be a JSON object with a non-empty 'en' string")
        for key, value in data.items():
            if not isinstance(key, str) or not key.strip() or not isinstance(value, str) or not value.strip():
                sys.exit(f"::error::{app_notes_path}: invalid entry for locale {key!r}")
    else:
        print(
            f"::warning::No localized in-app notes at {app_notes_path}; "
            f"the app will fall back to {notes_path}",
            file=sys.stderr,
        )

    with open(notes_path, encoding="utf-8") as f:
        text = f.read()

    missing = []

    def rewrite(match: re.Match) -> str:
        rel = match.group(1)
        target = os.path.normpath(os.path.join("docs", "releases", rel))
        if not os.path.isfile(target):
            missing.append(target.replace("\\", "/"))
        return f"](https://github.com/{repo}/blob/{tag}/docs/releases/{rel})"

    updated = CHECK_LINK_RE.sub(rewrite, text)
    if missing:
        sys.exit(f"::error::Referenced check report(s) missing from repository: {', '.join(missing)}")

    parent = os.path.dirname(output_path)
    if parent:
        os.makedirs(parent, exist_ok=True)
    with open(output_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(updated)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("tag", help="Release tag, e.g. v1.34.0 or translate-v2.0.3")
    parser.add_argument("output", help="Path to write the prepared GitHub release markdown")
    parser.add_argument(
        "--repo",
        default=os.environ.get("GITHUB_REPOSITORY", "TheMiracleOfKein/lume"),
        help="GitHub repository in owner/name form",
    )
    args = parser.parse_args()
    prepare_notes(args.tag, args.output, args.repo)


if __name__ == "__main__":
    main()
