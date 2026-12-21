"""Compose a photograph with an information border."""

from __future__ import annotations

from pathlib import Path
from typing import Optional

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageOps

from .config import AppConfig
from .exif_reader import (
    PhotoMeta,
    copyright_text,
    format_exposure,
    format_extras,
    read_source_exif,
)
from .fonts import ASSETS_DIR, FontBook


TEMPLATES = [
    ("classic", "经典底栏", "白色边框 + 底部双栏信息，最接近参考图"),
    ("top_bottom", "上下双栏", "顶部品牌栏 + 底部参数栏"),
    ("thin", "居中细边", "细白边 + 底部紧凑参数"),
    ("magazine", "杂志留白", "大留白 + 杂志式底部标题"),
    ("dark", "暗色版", "深色底 + 圆角照片 + 高对比文字"),
    ("blur", "模糊背景", "照片自身放大模糊铺底 + 居中画面 + 底部居中信息"),
]

TEMPLATE_IDS = [item[0] for item in TEMPLATES]


def load_photo(path: str, max_width: Optional[int] = None) -> Image.Image:
    """Load a photo with EXIF orientation applied, optionally downsampled."""
    with Image.open(path) as image:
        if max_width and image.width > max_width * 1.2:
            try:
                image.draft("RGB", (max_width, max_width))
            except Exception:
                pass
        image = ImageOps.exif_transpose(image).convert("RGB")
        if max_width and image.width > max_width:
            height = max(1, round(image.height * max_width / image.width))
            image = image.resize((max_width, height), Image.LANCZOS)
        return image


class Renderer:
    def __init__(self, assets_dir: Optional[Path] = None):
        self.assets_dir = Path(assets_dir) if assets_dir else ASSETS_DIR
        self.logos_dir = self.assets_dir / "logos"
        self.fonts = FontBook(self.assets_dir / "fonts")
        self._logo_sources: dict = {}

    # ------------------------------------------------------------------
    # public API
    # ------------------------------------------------------------------
    def render(
        self,
        photo: Image.Image,
        meta: PhotoMeta,
        cfg: AppConfig,
        max_width: Optional[int] = None,
    ) -> Image.Image:
        if max_width and photo.width > max_width:
            height = max(1, round(photo.height * max_width / photo.width))
            photo = photo.resize((max_width, height), Image.LANCZOS)
        if cfg.template == "top_bottom":
            return self._top_bottom(photo, meta, cfg)
        if cfg.template == "thin":
            return self._thin(photo, meta, cfg)
        if cfg.template == "magazine":
            return self._magazine(photo, meta, cfg)
        if cfg.template == "dark":
            return self._classic(photo, meta, cfg, dark=True)
        if cfg.template == "blur":
            return self._blur(photo, meta, cfg)
        return self._classic(photo, meta, cfg, dark=False)

    @staticmethod
    def save_jpeg(
        canvas: Image.Image,
        path: str,
        quality: int,
        exif: Optional[bytes] = None,
    ) -> None:
        kwargs = {
            "quality": int(quality),
            "subsampling": 0,
            "optimize": True,
            "progressive": True,
        }
        if exif:
            kwargs["exif"] = exif
        canvas.save(path, "JPEG", **kwargs)

    # ------------------------------------------------------------------
    # colour / type helpers
    # ------------------------------------------------------------------
    @staticmethod
    def _rgb(value: str) -> tuple:
        value = (value or "#FFFFFF").strip().lstrip("#")
        if len(value) == 3:
            value = "".join(ch * 2 for ch in value)
        try:
            return tuple(int(value[i : i + 2], 16) for i in (0, 2, 4))
        except (ValueError, IndexError):
            return (255, 255, 255)

    def _colors(self, background: str) -> dict:
        rgb = self._rgb(background)
        luminance = (0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]) / 255.0
        if luminance > 0.55:
            return {
                "bg": rgb,
                "primary": (24, 24, 24),
                "secondary": (112, 112, 112),
                "tertiary": (150, 150, 150),
                "hairline": (216, 216, 216),
                "photo_edge": (232, 232, 232),
            }
        return {
            "bg": rgb,
            "primary": (246, 246, 246),
            "secondary": (178, 178, 178),
            "tertiary": (140, 140, 140),
            "hairline": (62, 62, 62),
            "photo_edge": (70, 70, 70),
        }

    def _line(self, cfg: AppConfig, text: str, size: float, bold: bool, fill: tuple) -> dict:
        px = max(6, int(round(size)))
        font = self.fonts.get(cfg.font, 700 if bold else 400, px)
        return {
            "text": text or "",
            "font": font,
            "cjk": self.fonts.cjk(bold, px),
            "fill": fill,
            "family": cfg.font,
            "size": px,
            "bold": bold,
        }

    @staticmethod
    def _is_cjk(ch: str) -> bool:
        code = ord(ch)
        return (
            0x2E80 <= code <= 0x9FFF
            or 0xF900 <= code <= 0xFAFF
            or 0xFE30 <= code <= 0xFE4F
            or 0xFF00 <= code <= 0xFFEF
        )

    def _runs(self, text: str):
        runs = []
        current = ""
        flag = None
        for ch in text:
            is_cjk = self._is_cjk(ch)
            if current and is_cjk != flag:
                runs.append((current, flag))
                current = ""
            current += ch
            flag = is_cjk
        if current:
            runs.append((current, flag))
        return runs

    def _measure(self, text: str, font, cjk) -> float:
        if not text:
            return 0.0
        width = 0.0
        for run, is_cjk in self._runs(text):
            width += (cjk if is_cjk else font).getlength(run)
        return width

    def _line_metrics(self, line: dict) -> tuple:
        ascent1, descent1 = line["font"].getmetrics()
        ascent2, descent2 = line["cjk"].getmetrics()
        return max(ascent1, ascent2), max(descent1, descent2)

    def _line_height(self, line: dict) -> int:
        ascent, descent = self._line_metrics(line)
        return ascent + descent

    def _block_height(self, lines: list, gap: float) -> int:
        lines = [line for line in lines if line["text"]]
        if not lines:
            return 0
        height = sum(self._line_height(line) for line in lines)
        height += round(gap) * (len(lines) - 1)
        return height

    def _fit_line(self, line: dict, max_width: Optional[float]) -> dict:
        """Return a copy of the line scaled down just enough to fit max_width."""
        text = line["text"]
        if not text or not max_width or max_width <= 0:
            return line
        if self._measure(text, line["font"], line["cjk"]) <= max_width:
            return line
        base = max(6, int(line.get("size", 12)))
        family = line.get("family", "Barlow")
        bold = bool(line.get("bold", False))
        weight = 700 if bold else 400
        best_size = None
        low, high = 3, base - 1
        while low <= high:
            size = (low + high) // 2
            font = self.fonts.get(family, weight, size)
            cjk = self.fonts.cjk(bold, size)
            if self._measure(text, font, cjk) <= max_width:
                best_size = size
                low = size + 1
            else:
                high = size - 1
        size = best_size if best_size is not None else 3
        fitted = dict(line)
        fitted["font"] = self.fonts.get(family, weight, size)
        fitted["cjk"] = self.fonts.cjk(bold, size)
        fitted["size"] = size
        return fitted

    def _scale_line(self, line: dict, factor: float) -> dict:
        if factor >= 0.999:
            return line
        base = max(6, int(line.get("size", 12)))
        size = max(3, int(round(base * factor)))
        if size == base:
            return line
        weight = 700 if line.get("bold") else 400
        scaled = dict(line)
        scaled["font"] = self.fonts.get(line.get("family", "Barlow"), weight, size)
        scaled["cjk"] = self.fonts.cjk(bool(line.get("bold")), size)
        scaled["size"] = size
        return scaled

    def _fit_together(self, groups: list) -> list:
        """Scale all lines in a bar with one factor so every line still fits."""
        cleaned = []
        factor = 1.0
        for lines, max_width in groups:
            lines = [line for line in lines if line["text"]]
            cleaned.append(lines)
            if not max_width or max_width <= 0:
                continue
            for line in lines:
                width = self._measure(line["text"], line["font"], line["cjk"])
                if width > 0:
                    factor = min(factor, max_width / width)
        if factor >= 0.999:
            return cleaned
        factor = max(factor, 0.2)
        scaled = cleaned
        for _ in range(4):
            scaled = [
                [self._scale_line(line, factor) for line in lines] for lines in cleaned
            ]
            fits = True
            for (_, max_width), result in zip(groups, scaled):
                if not max_width or max_width <= 0:
                    continue
                if any(
                    self._measure(line["text"], line["font"], line["cjk"]) > max_width
                    for line in result
                ):
                    fits = False
                    break
            if fits:
                return scaled
            factor *= 0.97
        return scaled

    def _draw_lines(
        self,
        draw: ImageDraw.ImageDraw,
        lines: list,
        top: int,
        gap: float,
        x: Optional[int] = None,
        align: str = "left",
        max_width: Optional[float] = None,
        right_edge: Optional[int] = None,
    ) -> int:
        lines = [line for line in lines if line["text"]]
        if not lines:
            return 0
        lines = [self._fit_line(line, max_width) for line in lines]
        y = top
        for index, line in enumerate(lines):
            ascent, descent = self._line_metrics(line)
            text = line["text"]
            width = self._measure(text, line["font"], line["cjk"])
            if align == "right":
                cursor = (right_edge if right_edge is not None else x or 0) - width
            elif align == "center":
                cursor = (x or 0) - width / 2.0
            else:
                cursor = x or 0
            baseline = y + ascent
            for run, is_cjk in self._runs(text):
                font = line["cjk"] if is_cjk else line["font"]
                draw.text(
                    (cursor, baseline),
                    run,
                    font=font,
                    fill=line["fill"],
                    anchor="ls",
                )
                cursor += font.getlength(run)
            y += ascent + descent
            if index < len(lines) - 1:
                y += round(gap)
        total = sum(self._line_height(line) for line in lines)
        total += round(gap) * (len(lines) - 1)
        return total

    # ------------------------------------------------------------------
    # content
    # ------------------------------------------------------------------
    def _fields(self, meta: PhotoMeta, cfg: AppConfig) -> dict:
        fields = cfg.fields
        location = ""
        if fields.get("location"):
            if cfg.location_mode == "address" and meta.location:
                location = meta.location
            else:
                location = meta.coords_text()
        return {
            "lens": meta.lens_display if fields.get("lens") else "",
            "camera": meta.camera_display if fields.get("camera") else "",
            "exposure": format_exposure(meta, cfg.focal_display)
            if fields.get("exposure")
            else "",
            "extras": format_extras(meta, fields),
            "datetime": meta.datetime if fields.get("datetime") else "",
            "location": location,
            "copyright": copyright_text(meta, cfg) if fields.get("copyright") else "",
        }

    # ------------------------------------------------------------------
    # logo
    # ------------------------------------------------------------------
    def _logo_source(self, key: str, style: str = "color") -> Optional[Image.Image]:
        if not key:
            return None
        if key == "olympus":
            key = "om"
        cache_key = (key, style)
        cached = self._logo_sources.get(cache_key, "missing")
        if cached != "missing":
            return cached
        suffix = "_wordmark" if style == "simple" else ""
        path = self.logos_dir / f"{key}{suffix}.png"
        if not path.exists():
            self._logo_sources[cache_key] = "missing"
            return None
        try:
            image = Image.open(path).convert("RGBA")
            bbox = image.getchannel("A").getbbox()
            if bbox:
                image = image.crop(bbox)
            self._logo_sources[cache_key] = image
            return image
        except Exception:
            self._logo_sources[cache_key] = "missing"
            return None

    @staticmethod
    def _tinted_logo(image: Image.Image, color: tuple) -> Image.Image:
        solid = Image.new("RGBA", image.size, tuple(color) + (0,))
        solid.putalpha(image.getchannel("A"))
        return solid

    def _prepare_logo(
        self,
        meta: PhotoMeta,
        cfg: AppConfig,
        colors: dict,
        max_width: float,
        max_height: float,
        on_dark: bool,
    ) -> Optional[Image.Image]:
        if not cfg.show_logo:
            return None
        style = "simple" if cfg.logo_style == "simple" else "color"
        source = self._logo_source(meta.brand_key, style)
        if source is None:
            return None

        size_scale = min(1.3, max(0.7, float(cfg.logo_scale)))
        max_width *= size_scale
        max_height *= size_scale
        scale = min(max_width / source.width, max_height / source.height)
        scale = max(scale, 0.01)
        width = max(1, int(round(source.width * scale)))
        height = max(1, int(round(source.height * scale)))
        logo = source.resize((width, height), Image.LANCZOS)
        if style == "simple":
            return self._tinted_logo(logo, colors["primary"])
        if not on_dark:
            return logo

        pad = max(2, int(round(height * 0.10)))
        card = Image.new("RGBA", (width + 2 * pad, height + 2 * pad), (0, 0, 0, 0))
        draw = ImageDraw.Draw(card)
        radius = max(2, int(round((height + 2 * pad) * 0.14)))
        draw.rounded_rectangle(
            [0, 0, card.width - 1, card.height - 1], radius=radius, fill=(255, 255, 255, 255)
        )
        card.alpha_composite(logo, (pad, pad))
        return card

    @staticmethod
    def _paste_logo(canvas: Image.Image, logo: Image.Image, x: int, y: int) -> None:
        canvas.paste(logo, (x, y), logo)

    # ------------------------------------------------------------------
    # templates
    # ------------------------------------------------------------------
    def _compact_lines(self, cfg: AppConfig, fields: dict, f_primary: float, f_secondary: float, f_small: float, colors: dict) -> list:
        lines = []
        if fields["exposure"]:
            lines.append(self._line(cfg, fields["exposure"], f_primary, True, colors["primary"]))
        secondary = "  ·  ".join(
            part for part in (fields["lens"], fields["camera"], fields["datetime"]) if part
        )
        if secondary:
            lines.append(self._line(cfg, secondary, f_secondary, False, colors["secondary"]))
        if fields.get("extras"):
            lines.append(self._line(cfg, fields["extras"], f_small, False, colors["secondary"]))
        tertiary = "  ·  ".join(
            part for part in (fields["location"], fields["copyright"]) if part
        )
        if tertiary:
            lines.append(self._line(cfg, tertiary, f_small, False, colors["tertiary"]))
        return lines

    def _classic(self, photo: Image.Image, meta: PhotoMeta, cfg: AppConfig, dark: bool) -> Image.Image:
        W, H = photo.size
        scale = cfg.margin_scale
        margin = max(2, round(W * (0.030 if dark else 0.020) * scale))
        colors = self._colors(cfg.background)
        on_dark = (0.2126 * colors["bg"][0] + 0.7152 * colors["bg"][1] + 0.0722 * colors["bg"][2]) / 255 < 0.55

        f_primary = W * 0.0155
        f_secondary = W * 0.0122
        f_small = W * 0.0106
        fields = self._fields(meta, cfg)

        left = []
        if fields["lens"]:
            left.append(self._line(cfg, fields["lens"], f_primary, True, colors["primary"]))
        if fields["camera"]:
            left.append(self._line(cfg, fields["camera"], f_secondary, False, colors["secondary"]))
        if fields["location"]:
            left.append(self._line(cfg, fields["location"], f_small, False, colors["tertiary"]))
        if fields["copyright"]:
            left.append(self._line(cfg, fields["copyright"], f_small, False, colors["tertiary"]))

        right = []
        if fields["exposure"]:
            right.append(self._line(cfg, fields["exposure"], f_primary, True, colors["primary"]))
        if fields["extras"]:
            right.append(self._line(cfg, fields["extras"], f_small, False, colors["secondary"]))
        if fields["datetime"]:
            right.append(self._line(cfg, fields["datetime"], f_secondary, False, colors["secondary"]))

        gap = W * 0.0055
        pad_top = round(W * (0.018 if dark else 0.010))
        pad_bottom = round(W * 0.020)
        block_h = max(self._block_height(left, gap), self._block_height(right, gap), 0)
        bar_h = max(pad_top + block_h + pad_bottom, round(W * 0.045))

        logo_max_h = min(W * 0.044, max(W * 0.02, bar_h - W * 0.016))
        logo = self._prepare_logo(meta, cfg, colors, W * 0.17, logo_max_h, on_dark)
        logo_w = logo.width if logo else 0
        logo_h = logo.height if logo else 0

        def geometry(lines_left: list, lines_right: list) -> tuple:
            right_edge = margin + W - round(W * 0.008)
            right_width = round(W * 0.255)
            if lines_right:
                needed = max(
                    self._measure(line["text"], line["font"], line["cjk"])
                    for line in lines_right
                )
                right_width = max(
                    right_width,
                    min(round(W * 0.42), round(needed + W * 0.012)),
                )
            right_x = right_edge - right_width
            divider_x = right_x - round(W * 0.014)
            if logo:
                logo_right = (divider_x - round(W * 0.012)) if lines_right else right_edge
                logo_x = logo_right - logo_w
            else:
                logo_x = 0
            if lines_right:
                left_max = (logo_x - round(W * 0.012) - margin) if logo else (
                    right_x - round(W * 0.03) - margin
                )
            else:
                left_max = (logo_x - round(W * 0.012) - margin) if logo else (
                    right_edge - margin
                )
            left_max = max(W * 0.2, left_max)
            return right_edge, right_x, divider_x, logo_x, left_max

        right_edge, right_x, _, _, left_max = geometry(left, right)
        left, right = self._fit_together(
            [(left, left_max), (right, right_edge - right_x)]
        )
        right_edge, right_x, divider_x, logo_x, left_max = geometry(left, right)
        left, right = self._fit_together(
            [(left, left_max), (right, right_edge - right_x)]
        )
        right_edge, right_x, divider_x, logo_x, left_max = geometry(left, right)

        left_h = self._block_height(left, gap)
        right_h = self._block_height(right, gap)
        content_h = max(left_h, right_h, logo_h, 0)
        bar_h = max(pad_top + content_h + pad_bottom, round(W * 0.045))

        canvas = Image.new("RGB", (W + 2 * margin, margin + H + bar_h), colors["bg"])
        if dark:
            self._paste_rounded(canvas, photo, (margin, margin), max(2, round(W * 0.006)))
        else:
            canvas.paste(photo, (margin, margin))

        bar_top = margin + H
        text_top = bar_top + pad_top
        if dark:
            accent_h = max(1, round(W * 0.0016))
            ImageDraw.Draw(canvas).rectangle(
                [margin, bar_top + round(W * 0.007), margin + round(W * 0.075), bar_top + round(W * 0.007) + accent_h],
                fill=colors["primary"],
            )

        draw = ImageDraw.Draw(canvas)
        self._draw_lines(
            draw,
            left,
            text_top + (content_h - left_h) // 2,
            gap,
            x=margin,
            max_width=left_max,
        )
        self._draw_lines(
            draw,
            right,
            text_top + (content_h - right_h) // 2,
            gap,
            x=right_x,
            max_width=(right_edge - right_x),
        )

        if logo:
            logo_y = text_top + (content_h - logo_h) // 2
            self._paste_logo(canvas, logo, logo_x, logo_y)

        if logo and right:
            line_top = text_top + round(W * 0.003)
            line_bottom = text_top + content_h - round(W * 0.003)
            width = max(1, round(W * 0.0009))
            draw.rectangle([divider_x, line_top, divider_x + width, line_bottom], fill=colors["hairline"])

        return canvas

    def _top_bottom(self, photo: Image.Image, meta: PhotoMeta, cfg: AppConfig) -> Image.Image:
        W, H = photo.size
        margin = max(2, round(W * 0.020 * cfg.margin_scale))
        colors = self._colors(cfg.background)
        on_dark = (0.2126 * colors["bg"][0] + 0.7152 * colors["bg"][1] + 0.0722 * colors["bg"][2]) / 255 < 0.55
        fields = self._fields(meta, cfg)

        f_primary = W * 0.0155
        f_secondary = W * 0.0140
        f_small = W * 0.0110

        logo = self._prepare_logo(meta, cfg, colors, W * 0.17, W * 0.040, on_dark)
        logo_w = logo.width if logo else 0
        logo_h = logo.height if logo else 0

        top_left = []
        if fields["camera"]:
            top_left.append(self._line(cfg, fields["camera"], f_secondary, True, colors["primary"]))
        if fields["location"]:
            top_left.append(self._line(cfg, fields["location"], f_small, False, colors["tertiary"]))
        top_right = []
        if fields["datetime"]:
            top_right.append(self._line(cfg, fields["datetime"], f_secondary, False, colors["secondary"]))
        if fields["copyright"]:
            top_right.append(self._line(cfg, fields["copyright"], f_small, False, colors["tertiary"]))

        gap = W * 0.0055
        text_x = margin + (logo_w + round(W * 0.018) if logo else 0)
        right_edge = margin + W - round(W * 0.008)
        left_w = right_edge - text_x - round(W * 0.26) if top_right else right_edge - text_x
        left_max = max(W * 0.2, left_w)
        left_needed = max(
            (self._measure(line["text"], line["font"], line["cjk"]) for line in top_left),
            default=0.0,
        )
        right_max = round(W * 0.30)
        if top_right:
            available = right_edge - text_x - left_needed - round(W * 0.02)
            right_max = max(
                round(W * 0.18),
                min(round(W * 0.45), round(available)),
            )
        top_left, top_right = self._fit_together(
            [(top_left, left_max), (top_right, right_max)]
        )
        left_needed = max(
            (self._measure(line["text"], line["font"], line["cjk"]) for line in top_left),
            default=0.0,
        )
        if top_right:
            available = right_edge - text_x - left_needed - round(W * 0.02)
            right_max = max(
                round(W * 0.18),
                min(round(W * 0.45), round(available)),
            )
        top_left, top_right = self._fit_together(
            [(top_left, left_max), (top_right, right_max)]
        )
        left_h = self._block_height(top_left, gap)
        right_h = self._block_height(top_right, gap)
        top_block_h = max(left_h, right_h, logo_h)
        top_h = max(round(W * 0.062), round(W * 0.018) * 2 + top_block_h)

        bottom_left = []
        if fields["lens"]:
            bottom_left.append(self._line(cfg, fields["lens"], f_primary, True, colors["primary"]))
        bottom_right = []
        if fields["exposure"]:
            bottom_right.append(self._line(cfg, fields["exposure"], f_primary, True, colors["primary"]))
        if fields["extras"]:
            bottom_right.append(self._line(cfg, fields["extras"], f_small, False, colors["secondary"]))
        bottom_left, bottom_right = self._fit_together(
            [(bottom_left, W * 0.56), (bottom_right, W * 0.38)]
        )
        bottom_left_h = self._block_height(bottom_left, gap)
        bottom_right_h = self._block_height(bottom_right, gap)
        bottom_block_h = max(bottom_left_h, bottom_right_h)
        bottom_h = max(round(W * 0.062), round(W * 0.020) * 2 + bottom_block_h)

        canvas = Image.new("RGB", (W + 2 * margin, top_h + H + bottom_h), colors["bg"])
        canvas.paste(photo, (margin, top_h))

        draw = ImageDraw.Draw(canvas)
        hair = max(1, round(W * 0.0008))
        draw.rectangle([margin, top_h - hair, margin + W, top_h - 1], fill=colors["hairline"])
        draw.rectangle([margin, top_h + H, margin + W, top_h + H + hair - 1], fill=colors["hairline"])

        top_content_top = (top_h - top_block_h) // 2
        self._draw_lines(
            draw,
            top_left,
            top_content_top + (top_block_h - left_h) // 2,
            gap,
            x=text_x,
            max_width=left_max,
        )
        self._draw_lines(
            draw,
            top_right,
            top_content_top + (top_block_h - right_h) // 2,
            gap,
            align="right",
            right_edge=right_edge,
            max_width=right_max,
        )

        if logo:
            self._paste_logo(canvas, logo, margin, (top_h - logo_h) // 2)

        bottom_top = top_h + H
        bottom_content_top = bottom_top + (bottom_h - bottom_block_h) // 2
        self._draw_lines(
            draw,
            bottom_left,
            bottom_content_top + (bottom_block_h - bottom_left_h) // 2,
            gap,
            x=margin,
            max_width=W * 0.56,
        )
        self._draw_lines(
            draw,
            bottom_right,
            bottom_content_top + (bottom_block_h - bottom_right_h) // 2,
            gap,
            align="right",
            right_edge=right_edge,
            max_width=W * 0.38,
        )
        return canvas

    def _thin(self, photo: Image.Image, meta: PhotoMeta, cfg: AppConfig) -> Image.Image:
        W, H = photo.size
        margin = max(2, round(W * 0.013 * cfg.margin_scale))
        colors = self._colors(cfg.background)
        on_dark = (0.2126 * colors["bg"][0] + 0.7152 * colors["bg"][1] + 0.0722 * colors["bg"][2]) / 255 < 0.55
        fields = self._fields(meta, cfg)

        f_primary = W * 0.0108
        f_secondary = W * 0.0098
        f_small = W * 0.0092
        gap = W * 0.0035

        logo = self._prepare_logo(meta, cfg, colors, W * 0.12, W * 0.030, on_dark)
        logo_w = logo.width if logo else 0
        logo_h = logo.height if logo else 0

        lines = self._compact_lines(cfg, fields, f_primary, f_secondary, f_small, colors)
        lines = self._fit_together([(lines, W * 0.60)])[0]

        block_h = self._block_height(lines, gap)
        pad_top = round(W * 0.010)
        pad_bottom = round(W * 0.013)
        strip_h = max(round(W * 0.052), pad_top + max(block_h, logo_h) + pad_bottom)

        canvas = Image.new("RGB", (W + 2 * margin, margin + H + strip_h), colors["bg"])
        canvas.paste(photo, (margin, margin))
        draw = ImageDraw.Draw(canvas)

        hair = max(1, round(W * 0.0008))
        draw.rectangle([margin, margin + H, margin + W, margin + H + hair - 1], fill=colors["hairline"])

        text_top = margin + H + (strip_h - block_h) // 2
        self._draw_lines(
            draw,
            lines,
            text_top,
            gap,
            align="center",
            x=margin + W // 2,
            max_width=W * 0.60,
        )
        if logo:
            self._paste_logo(
                canvas,
                logo,
                margin,
                margin + H + (strip_h - logo_h) // 2,
            )
        return canvas

    def _blur(self, photo: Image.Image, meta: PhotoMeta, cfg: AppConfig) -> Image.Image:
        W, H = photo.size
        margin = max(round(W * 0.030), round(W * 0.055 * cfg.margin_scale))
        colors = {
            "bg": (18, 18, 20),
            "primary": (248, 248, 248),
            "secondary": (210, 210, 212),
            "tertiary": (168, 168, 172),
            "hairline": (255, 255, 255),
            "photo_edge": (255, 255, 255),
        }
        fields = self._fields(meta, cfg)

        f_primary = W * 0.0118
        f_secondary = W * 0.0098
        f_small = W * 0.0090
        gap = W * 0.0028

        logo = self._prepare_logo(meta, cfg, colors, W * 0.13, W * 0.027, True)
        logo_h = logo.height if logo else 0

        lines = []
        if fields["exposure"]:
            lines.append(self._line(cfg, fields["exposure"], f_primary, True, colors["primary"]))
        secondary = "  ·  ".join(
            part for part in (fields["lens"], fields["camera"], fields["datetime"]) if part
        )
        if secondary:
            lines.append(self._line(cfg, secondary, f_secondary, False, colors["secondary"]))
        detail = "  ·  ".join(
            part for part in (fields["extras"], fields["location"], fields["copyright"]) if part
        )
        if detail:
            lines.append(self._line(cfg, detail, f_small, False, colors["secondary"]))

        lines = self._fit_together([(lines, W * 0.68)])[0]

        block_h = self._block_height(lines, gap)
        content_h = max(block_h, logo_h, 0)
        pad = round(W * 0.009)
        footer_h = max(round(W * 0.052), 2 * pad + content_h)

        canvas_w = W + 2 * margin
        canvas_h = margin + H + footer_h
        canvas = self._blurred_background(
            photo, (canvas_w, canvas_h), cfg.blur_amount, cfg.blur_darken
        )
        canvas.paste(photo, (margin, margin))

        draw = ImageDraw.Draw(canvas)
        text_top = margin + H + (footer_h - block_h) // 2
        self._draw_lines(
            draw,
            lines,
            text_top,
            gap,
            align="center",
            x=canvas_w // 2,
            max_width=W * 0.68,
        )
        if logo:
            logo_y = margin + H + (footer_h - logo_h) // 2
            self._paste_logo(canvas, logo, margin, logo_y)
        return canvas

    @staticmethod
    def _blurred_background(
        photo: Image.Image, size: tuple, blur_amount: int = 35, darken_amount: int = 30
    ) -> Image.Image:
        width, height = size
        small_w = min(900, max(360, width // 5))
        small_h = max(1, round(height * small_w / width))
        small = ImageOps.fit(
            photo, (small_w, small_h), method=Image.LANCZOS, centering=(0.5, 0.5)
        )
        blur_amount = min(100, max(0, int(blur_amount)))
        darken_amount = min(100, max(0, int(darken_amount)))
        if blur_amount:
            radius = max(1, round(small_w * 0.0008 * blur_amount))
            small = small.filter(ImageFilter.GaussianBlur(radius))
        small = ImageEnhance.Color(small).enhance(0.78)
        background = small.resize((width, height), Image.LANCZOS)
        if not darken_amount:
            return background
        overlay = Image.new("RGB", (width, height), (8, 9, 12))
        return Image.blend(background, overlay, 0.0065 * darken_amount)

    def _magazine(self, photo: Image.Image, meta: PhotoMeta, cfg: AppConfig) -> Image.Image:
        W, H = photo.size
        colors = self._colors(cfg.background)
        on_dark = (0.2126 * colors["bg"][0] + 0.7152 * colors["bg"][1] + 0.0722 * colors["bg"][2]) / 255 < 0.55
        fields = self._fields(meta, cfg)

        side = max(round(W * 0.028), round(W * 0.050 * cfg.margin_scale))
        logo = self._prepare_logo(meta, cfg, colors, W * 0.20, W * 0.036, on_dark)
        logo_h = logo.height if logo else 0
        top = max(round(W * 0.062), logo_h + round(W * 0.032))

        f_primary = W * 0.0205
        f_secondary = W * 0.0125
        f_small = W * 0.0106
        gap = W * 0.007

        left = []
        if fields["lens"]:
            left.append(self._line(cfg, fields["lens"], f_primary, True, colors["primary"]))
        if fields["camera"]:
            left.append(self._line(cfg, fields["camera"], f_secondary, False, colors["secondary"]))
        if fields["copyright"]:
            left.append(self._line(cfg, fields["copyright"], f_small, False, colors["tertiary"]))

        right = []
        if fields["exposure"]:
            right.append(self._line(cfg, fields["exposure"], f_primary * 0.66, True, colors["primary"]))
        if fields["datetime"]:
            right.append(self._line(cfg, fields["datetime"], f_secondary, False, colors["secondary"]))
        if fields["extras"]:
            right.append(self._line(cfg, fields["extras"], f_small, False, colors["secondary"]))
        if fields["location"]:
            right.append(self._line(cfg, fields["location"], f_small, False, colors["tertiary"]))

        left, right = self._fit_together(
            [(left, W * 0.55), (right, W * 0.38)]
        )
        left_h = self._block_height(left, gap)
        right_h = self._block_height(right, gap)
        block_h = max(left_h, right_h, 0)
        rule_y = top + H + round(W * 0.026)
        text_top = rule_y + round(W * 0.030)
        bottom_h = round(W * 0.026) + round(W * 0.030) + block_h + round(W * 0.040)

        canvas = Image.new("RGB", (W + 2 * side, top + H + bottom_h), colors["bg"])
        canvas.paste(photo, (side, top))
        draw = ImageDraw.Draw(canvas)

        hair = max(1, round(W * 0.0008))
        draw.rectangle([side, rule_y, side + W, rule_y + hair - 1], fill=colors["hairline"])

        self._draw_lines(
            draw,
            left,
            text_top + (block_h - left_h) // 2,
            gap,
            x=side,
            max_width=W * 0.55,
        )
        self._draw_lines(
            draw,
            right,
            text_top + (block_h - right_h) // 2,
            gap,
            align="right",
            right_edge=side + W,
            max_width=W * 0.38,
        )
        if logo:
            self._paste_logo(canvas, logo, side, (top - logo_h) // 2)
        return canvas

    # ------------------------------------------------------------------
    # photo helpers
    # ------------------------------------------------------------------
    @staticmethod
    def _paste_rounded(canvas: Image.Image, photo: Image.Image, xy: tuple, radius: int) -> None:
        mask = Image.new("L", photo.size, 0)
        ImageDraw.Draw(mask).rounded_rectangle(
            [0, 0, photo.width - 1, photo.height - 1], radius=radius, fill=255
        )
        canvas.paste(photo, xy, mask)


def render_to_file(
    renderer: Renderer,
    photo_path: str,
    meta: PhotoMeta,
    cfg: AppConfig,
    out_path: str,
) -> None:
    photo = load_photo(photo_path)
    canvas = renderer.render(photo, meta, cfg)
    exif = read_source_exif(photo_path)
    renderer.save_jpeg(canvas, out_path, cfg.quality, exif)
