"""GitHub Releases based update checks.

The network layer is injectable so the three outcomes can be tested without a
live GitHub connection.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass
from typing import Callable, Optional

import urllib.request

from . import __version__

GITHUB_REPO = "W-Linus/PhotoBound"
GITHUB_API = "https://api.github.com/repos/{repo}/releases/latest"
GITHUB_RELEASES = "https://github.com/{repo}/releases"


@dataclass
class ReleaseAsset:
    name: str
    url: str
    size: int = 0


@dataclass
class ReleaseInfo:
    tag: str
    name: str
    body: str
    html_url: str
    assets: list[ReleaseAsset]

    @property
    def version(self) -> str:
        return self.tag.lstrip("vV") or self.tag

    @property
    def exe_asset(self) -> Optional[ReleaseAsset]:
        for asset in self.assets:
            if asset.name.lower().endswith(".exe"):
                return asset
        return None


@dataclass
class UpdateResult:
    status: str  # update | latest | error
    current_version: str
    release: Optional[ReleaseInfo] = None
    error: str = ""


def parse_version(value: str) -> tuple:
    """Turn v1.0.1 / 1.0.1 / 1.0.1-beta into a comparable tuple."""
    text = (value or "").strip().lower().lstrip("v")
    core, separator, prerelease = text.partition("-")
    parts = []
    for piece in re.split(r"[._+]", core):
        match = re.match(r"(\d+)", piece)
        parts.append(int(match.group(1)) if match else 0)
    while len(parts) < 3:
        parts.append(0)
    # A release is newer than a prerelease with the same numbers.
    return tuple(parts[:3]) + (0 if separator and prerelease else 1,)


def is_newer(latest: str, current: str) -> bool:
    return parse_version(latest) > parse_version(current)


def fetch_latest_release(
    repo: str = GITHUB_REPO,
    timeout: float = 6.0,
    opener: Optional[Callable] = None,
) -> dict:
    request = urllib.request.Request(
        GITHUB_API.format(repo=repo),
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": f"PhotoBound/{__version__}",
        },
    )
    open_func = opener or urllib.request.urlopen
    with open_func(request, timeout=timeout) as response:
        payload = response.read().decode("utf-8")
    return json.loads(payload)


def release_from_payload(payload: dict) -> ReleaseInfo:
    assets = []
    for item in payload.get("assets") or []:
        if not isinstance(item, dict):
            continue
        url = item.get("browser_download_url") or ""
        name = item.get("name") or ""
        if url and name:
            assets.append(ReleaseAsset(name=name, url=url, size=int(item.get("size") or 0)))
    return ReleaseInfo(
        tag=str(payload.get("tag_name") or "").strip(),
        name=str(payload.get("name") or payload.get("tag_name") or "").strip(),
        body=str(payload.get("body") or "").strip(),
        html_url=str(payload.get("html_url") or GITHUB_RELEASES.format(repo=GITHUB_REPO)),
        assets=assets,
    )


def check_for_update(
    current_version: str = __version__,
    repo: str = GITHUB_REPO,
    fetcher: Optional[Callable[[], dict]] = None,
) -> UpdateResult:
    try:
        payload = fetcher() if fetcher is not None else fetch_latest_release(repo)
        release = release_from_payload(payload)
        if not release.tag:
            raise ValueError("Release 缺少 tag")
        status = "update" if is_newer(release.tag, current_version) else "latest"
        return UpdateResult(status=status, current_version=current_version, release=release)
    except Exception as exc:  # network, JSON, HTTP and malformed payload
        return UpdateResult(
            status="error",
            current_version=current_version,
            error=str(exc),
        )
