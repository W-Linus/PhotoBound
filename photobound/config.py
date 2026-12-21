"""Persistent application configuration."""

from __future__ import annotations

import copy
import json
import os
import sys
import tempfile
from dataclasses import dataclass, field
from pathlib import Path

from .resources import app_root


APP_NAME = "PhotoBound"


def project_root() -> Path:
    return app_root()


def config_dir() -> Path:
    override = os.environ.get("PHOTOBOUND_CONFIG_DIR")
    if override:
        path = Path(override)
        path.mkdir(parents=True, exist_ok=True)
        return path
    if getattr(sys, "frozen", False):
        # Onefile executables must not write beside the temporary extraction dir.
        base = os.environ.get("APPDATA")
        path = Path(base) / APP_NAME if base else Path.home() / f".{APP_NAME.lower()}"
    else:
        # Development layout: keep user data with the project.
        path = project_root() / "config"
    path.mkdir(parents=True, exist_ok=True)
    return path


def default_export_dir() -> Path:
    return app_root() / "exports"


def config_path() -> Path:
    return config_dir() / "config.json"


DEFAULT_FIELDS = {
    "lens": True,
    "camera": True,
    "exposure": True,
    "datetime": True,
    "location": False,
    "copyright": False,
    "exposure_compensation": False,
    "metering": False,
    "white_balance": False,
    "exposure_program": False,
    "altitude": False,
}

@dataclass
class AppConfig:
    template: str = "classic"
    font: str = "Barlow"
    margin_scale: float = 1.0
    background: str = "#FFFFFF"
    quality: int = 95
    show_logo: bool = True
    logo_style: str = "color"  # color | simple
    logo_scale: float = 0.85
    auto_check_updates: bool = True
    focal_display: str = "physical"  # physical | both | equivalent
    location_mode: str = "coords"  # off | coords | address
    blur_amount: int = 35
    blur_darken: int = 30
    fields: dict = field(default_factory=lambda: copy.deepcopy(DEFAULT_FIELDS))
    artist: str = ""
    copyright: str = ""
    amap_key: str = ""
    export_dir: str = ""

    @classmethod
    def from_dict(cls, data: dict) -> "AppConfig":
        cfg = cls()
        if not isinstance(data, dict):
            return cfg
        for name in (
            "template",
            "font",
            "background",
            "logo_style",
            "focal_display",
            "location_mode",
            "artist",
            "copyright",
            "amap_key",
            "export_dir",
        ):
            value = data.get(name)
            if isinstance(value, str):
                setattr(cfg, name, value)
        if cfg.logo_style not in ("color", "simple"):
            cfg.logo_style = "color"
        if cfg.focal_display not in ("physical", "both", "equivalent"):
            cfg.focal_display = "physical"
        try:
            cfg.margin_scale = min(2.0, max(0.5, float(data.get("margin_scale", 1.0))))
        except (TypeError, ValueError):
            pass
        try:
            cfg.logo_scale = min(1.3, max(0.7, float(data.get("logo_scale", 0.85))))
        except (TypeError, ValueError):
            pass
        try:
            cfg.quality = min(100, max(70, int(data.get("quality", 95))))
        except (TypeError, ValueError):
            pass
        for name in ("blur_amount", "blur_darken"):
            try:
                setattr(cfg, name, min(100, max(0, int(data.get(name, getattr(cfg, name))))))
            except (TypeError, ValueError):
                pass
        cfg.show_logo = bool(data.get("show_logo", True))
        cfg.auto_check_updates = bool(data.get("auto_check_updates", True))
        fields = data.get("fields")
        if isinstance(fields, dict):
            for key in DEFAULT_FIELDS:
                if key in fields:
                    cfg.fields[key] = bool(fields[key])
        return cfg

    def to_dict(self) -> dict:
        return {
            "template": self.template,
            "font": self.font,
            "margin_scale": self.margin_scale,
            "background": self.background,
            "quality": self.quality,
            "show_logo": self.show_logo,
            "logo_style": self.logo_style,
            "logo_scale": self.logo_scale,
            "auto_check_updates": self.auto_check_updates,
            "focal_display": self.focal_display,
            "location_mode": self.location_mode,
            "blur_amount": self.blur_amount,
            "blur_darken": self.blur_darken,
            "fields": dict(self.fields),
            "artist": self.artist,
            "copyright": self.copyright,
            "amap_key": self.amap_key,
            "export_dir": self.export_dir,
        }


def load_config() -> AppConfig:
    path = config_path()
    if not path.exists():
        return AppConfig()
    try:
        with path.open("r", encoding="utf-8") as fh:
            return AppConfig.from_dict(json.load(fh))
    except (OSError, ValueError):
        return AppConfig()


def save_config(cfg: AppConfig) -> None:
    path = config_path()
    data = json.dumps(cfg.to_dict(), ensure_ascii=False, indent=2)
    fd, tmp_name = tempfile.mkstemp(prefix=".config-", suffix=".json", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            fh.write(data)
        os.replace(tmp_name, path)
    finally:
        if os.path.exists(tmp_name):
            os.unlink(tmp_name)
