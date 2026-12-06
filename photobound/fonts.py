"""Font loading for the bundled open-source typefaces."""

from __future__ import annotations

from pathlib import Path
from typing import Optional

from PIL import ImageFont

from .resources import assets_dir


ASSETS_DIR = assets_dir()
FONTS_DIR = ASSETS_DIR / "fonts"

FAMILIES = [
    ("Barlow", "Barlow", "几何无衬线 · 简洁"),
    ("Inter", "Inter", "界面无衬线 · 中性"),
    ("Montserrat", "Montserrat", "现代几何 · 醒目"),
    ("Manrope", "Manrope", "圆润无衬线 · 轻盈"),
]
FAMILY_IDS = [item[0] for item in FAMILIES]


class FontBook:
    def __init__(self, fonts_dir: Optional[Path] = None):
        self.fonts_dir = Path(fonts_dir) if fonts_dir else FONTS_DIR
        self._cache: dict = {}
        self._cjk_cache: dict = {}

    # -- bundled Latin fonts -------------------------------------------------
    def get(self, family: str, weight: int, size: int) -> ImageFont.FreeTypeFont:
        family = family if family in FAMILY_IDS else FAMILY_IDS[0]
        size = max(3, int(round(size)))
        weight = 700 if weight >= 600 else 400
        key = (family, weight, size)
        cached = self._cache.get(key)
        if cached is not None:
            return cached
        try:
            font = self._load(family, weight, size)
        except (OSError, ValueError):
            font = ImageFont.load_default(size=size)
        self._cache[key] = font
        return font

    def _load(self, family: str, weight: int, size: int) -> ImageFont.FreeTypeFont:
        if family == "Barlow":
            name = "Barlow-Bold.ttf" if weight == 700 else "Barlow-Regular.ttf"
            return ImageFont.truetype(str(self.fonts_dir / name), size)
        if family == "Inter":
            font = ImageFont.truetype(str(self.fonts_dir / "Inter-Variable.ttf"), size)
            optical = max(14, min(32, size))
            font.set_variation_by_axes([optical, weight])
            return font
        if family == "Montserrat":
            font = ImageFont.truetype(str(self.fonts_dir / "Montserrat-Variable.ttf"), size)
            font.set_variation_by_axes([weight])
            return font
        if family == "Manrope":
            font = ImageFont.truetype(str(self.fonts_dir / "Manrope-Variable.ttf"), size)
            font.set_variation_by_axes([weight])
            return font
        return ImageFont.truetype(str(self.fonts_dir / "Barlow-Regular.ttf"), size)

    # -- CJK fallback --------------------------------------------------------
    def cjk(self, bold: bool, size: int) -> ImageFont.FreeTypeFont:
        size = max(3, int(round(size)))
        key = (bold, size)
        cached = self._cjk_cache.get(key)
        if cached is not None:
            return cached
        candidates = []
        if bold:
            candidates += [
                "C:/Windows/Fonts/msyhbd.ttc",
                "C:/Windows/Fonts/msyhbd.ttf",
                "C:/Windows/Fonts/simhei.ttf",
            ]
        candidates += [
            "C:/Windows/Fonts/msyh.ttc",
            "C:/Windows/Fonts/msyh.ttf",
            "C:/Windows/Fonts/simsun.ttc",
        ]
        font = None
        for candidate in candidates:
            if Path(candidate).exists():
                try:
                    font = ImageFont.truetype(candidate, size)
                    break
                except OSError:
                    continue
        if font is None:
            font = self.get("Barlow", 700 if bold else 400, size)
        self._cjk_cache[key] = font
        return font
