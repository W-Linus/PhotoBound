#!/usr/bin/env python3
"""Update a GitHub Release body from a UTF-8 notes file."""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.request

DEFAULT_REPO = "W-Linus/PhotoBound"


def api_request(url: str, token: str, method: str = "GET", payload: dict | None = None):
    headers = {
        "Authorization": f"token {token}",
        "Accept": "application/vnd.github+json",
        "User-Agent": "PhotoBound-release-notes",
    }
    data = None
    if payload is not None:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    request = urllib.request.Request(url, data=data, headers=headers, method=method)
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.load(response)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("tag")
    parser.add_argument("notes_file")
    parser.add_argument("--repo", default=DEFAULT_REPO)
    args = parser.parse_args()

    token = os.environ.get("GITHUB_TOKEN", "").strip()
    if not token:
        print("GITHUB_TOKEN is not set", file=sys.stderr)
        return 2

    with open(args.notes_file, "r", encoding="utf-8") as handle:
        notes = handle.read()

    release = api_request(
        f"https://api.github.com/repos/{args.repo}/releases/tags/{args.tag}",
        token,
    )
    updated = api_request(
        f"https://api.github.com/repos/{args.repo}/releases/{release['id']}",
        token,
        method="PATCH",
        payload={"body": notes},
    )
    print(
        json.dumps(
            {
                "tag": updated["tag_name"],
                "name": updated["name"],
                "body_chars": len(updated.get("body") or ""),
                "assets": [asset["name"] for asset in updated.get("assets", [])],
                "url": updated["html_url"],
            },
            ensure_ascii=True,
        )
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
