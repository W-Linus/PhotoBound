"""Locate bundled resources both in development and inside a frozen executable."""

from __future__ import annotations

import sys
from pathlib import Path


def app_root() -> Path:
    """Directory containing the executable, or the project root in development."""
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent.parent


def bundle_root() -> Path:
    """Root of bundled read-only files; PyInstaller onefile extracts to _MEIPASS."""
    return Path(getattr(sys, "_MEIPASS", app_root()))


def resource_path(*parts: str) -> Path:
    return bundle_root().joinpath(*parts)


def assets_dir() -> Path:
    return resource_path("assets")
