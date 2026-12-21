"""EXIF extraction and optional reverse geocoding."""

from __future__ import annotations

import json
import math
import re
import struct
import threading
import time
import urllib.parse
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Optional

from PIL import ExifTags, Image

from .config import config_dir


TAGS = ExifTags.TAGS
GPSTAGS = ExifTags.GPSTAGS

ORIENTATION_LABELS = {
    1: "正常",
    2: "水平镜像",
    3: "旋转 180°",
    4: "垂直镜像",
    5: "水平镜像 + 旋转 270°",
    6: "旋转 90° 顺时针",
    7: "水平镜像 + 旋转 90°",
    8: "旋转 270° 顺时针",
}

METERING_LABELS = {
    0: "未知",
    1: "平均",
    2: "中央重点",
    3: "点测光",
    4: "多点",
    5: "评价",
    6: "局部",
    255: "其他",
}

WHITE_BALANCE_LABELS = {0: "自动", 1: "手动"}

EXPOSURE_PROGRAM_LABELS = {
    0: "未定义",
    1: "手动",
    2: "程序自动",
    3: "光圈优先",
    4: "快门优先",
    5: "创意程序",
    6: "运动",
    7: "人像",
    8: "风景",
    9: "微距",
}

METERING_BRAND_LABELS = {
    "nikon": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "矩阵测光",
        6: "局部测光",
        255: "其他",
    },
    "canon": {
        1: "平均测光",
        2: "中央重点平均测光",
        3: "点测光",
        4: "多区测光",
        5: "评价测光",
        6: "局部测光",
        255: "其他",
    },
    "sony": {
        1: "整个屏幕平均测光",
        2: "中心测光",
        3: "点测光",
        4: "多点测光",
        5: "多重测光",
        6: "局部测光",
        255: "其他",
    },
    "fujifilm": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "多重测光",
        6: "局部测光",
        255: "其他",
    },
    "panasonic": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "多区测光",
        6: "局部测光",
        255: "其他",
    },
    "lumix": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "多区测光",
        6: "局部测光",
        255: "其他",
    },
    "olympus": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "数码 ESP 测光",
        6: "局部测光",
        255: "其他",
    },
    "om": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "数码 ESP 测光",
        6: "局部测光",
        255: "其他",
    },
    "pentax": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "多区测光",
        6: "局部测光",
        255: "其他",
    },
    "ricoh": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "多区测光",
        6: "局部测光",
        255: "其他",
    },
    "leica": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "多区测光",
        6: "局部测光",
        255: "其他",
    },
    "hasselblad": {
        1: "平均测光",
        2: "中央重点测光",
        3: "点测光",
        4: "多点测光",
        5: "评价测光",
        6: "局部测光",
        255: "其他",
    },
}

COLOR_SPACE_LABELS = {1: "sRGB", 65535: "未校准 / Adobe RGB"}


def metering_label(mode: Optional[int], brand_key: str = "") -> str:
    if mode is None:
        return ""
    labels = METERING_BRAND_LABELS.get(brand_key, METERING_LABELS)
    return labels.get(mode, "未知")

FLASH_LABELS = {
    0: "未闪光",
    1: "闪光",
    5: "闪光，未检测到返回光",
    7: "闪光，检测到返回光",
    8: "强制闪光",
    9: "强制闪光",
    16: "关闭闪光",
    24: "自动",
    25: "自动闪光",
    29: "自动闪光 + 防红眼",
    32: "无闪光功能",
}

BRAND_NAMES = {
    "nikon": "NIKON",
    "canon": "CANON",
    "sony": "SONY",
    "fujifilm": "FUJIFILM",
    "leica": "LEICA",
    "panasonic": "PANASONIC",
    "lumix": "LUMIX",
    "olympus": "OLYMPUS",
    "om": "OM SYSTEM",
    "pentax": "PENTAX",
    "ricoh": "RICOH",
    "hasselblad": "HASSELBLAD",
    "dji": "DJI",
    "apple": "APPLE",
    "samsung": "SAMSUNG",
    "huawei": "HUAWEI",
    "honor": "HONOR",
    "xiaomi": "XIAOMI",
    "oppo": "OPPO",
    "vivo": "VIVO",
    "oneplus": "ONEPLUS",
    "realme": "REALME",
    "google": "GOOGLE",
    "motorola": "MOTOROLA",
    "nothing": "NOTHING",
    "nokia": "NOKIA",
}

BRAND_LABELS = {
    "nikon": "Nikon",
    "canon": "Canon",
    "sony": "Sony",
    "fujifilm": "Fujifilm",
    "leica": "Leica",
    "panasonic": "Panasonic",
    "lumix": "Lumix",
    "olympus": "Olympus",
    "om": "OM System",
    "pentax": "Pentax",
    "ricoh": "Ricoh",
    "hasselblad": "Hasselblad",
    "dji": "DJI",
    "apple": "Apple",
    "samsung": "Samsung",
    "huawei": "Huawei",
    "honor": "Honor",
    "xiaomi": "Xiaomi",
    "oppo": "OPPO",
    "vivo": "vivo",
    "oneplus": "OnePlus",
    "realme": "realme",
    "google": "Google",
    "motorola": "Motorola",
    "nothing": "Nothing",
    "nokia": "Nokia",
}

BRAND_OPTIONS = [
    ("nikon", "Nikon"),
    ("canon", "Canon"),
    ("sony", "Sony"),
    ("fujifilm", "Fujifilm"),
    ("leica", "Leica"),
    ("panasonic", "Panasonic"),
    ("lumix", "LUMIX"),
    ("ricoh", "Ricoh"),
    ("pentax", "Pentax"),
    ("olympus", "Olympus"),
    ("om", "OM System"),
    ("hasselblad", "Hasselblad"),
    ("dji", "DJI"),
    ("apple", "Apple"),
    ("samsung", "Samsung"),
    ("huawei", "Huawei"),
    ("honor", "Honor"),
    ("xiaomi", "Xiaomi"),
    ("oppo", "OPPO"),
    ("vivo", "vivo"),
    ("oneplus", "OnePlus"),
    ("realme", "realme"),
    ("google", "Google"),
    ("motorola", "Motorola"),
    ("nothing", "Nothing"),
    ("nokia", "Nokia"),
]

_PHONE_MAKE_TOKENS = (
    ("apple", ("APPLE",)),
    ("honor", ("HONOR",)),
    ("huawei", ("HUAWEI",)),
    ("samsung", ("SAMSUNG",)),
    ("xiaomi", ("XIAOMI", "REDMI", "POCO")),
    ("oppo", ("OPPO",)),
    ("vivo", ("VIVO",)),
    ("oneplus", ("ONEPLUS", "ONE PLUS")),
    ("realme", ("REALME",)),
    ("google", ("GOOGLE",)),
    ("motorola", ("MOTOROLA",)),
    ("nothing", ("NOTHING",)),
    ("nokia", ("NOKIA",)),
)


def detect_brand(make: str, model: str) -> str:
    make_u = (make or "").upper()
    model_u = (model or "").upper()
    text = f"{make_u} {model_u}"

    # Pentax must win when Ricoh Imaging writes a Pentax model.
    if "PENTAX" in text:
        return "pentax"
    if "RICOH" in text:
        return "ricoh"
    if re.search(r"\bGR(?:\s*(?:I{1,3}[Xx]?|IV|V|DIGITAL|\d+))?\b", model_u):
        return "ricoh"

    if "LUMIX" in text:
        return "lumix"
    if "PANASONIC" in text:
        compact = re.sub(r"[^A-Z0-9]", "", model_u)
        if re.match(
            r"^(?:DMC|DC|GH|GX|LX|TZ|FZ|GF|GM|S[15]|G(?:10|85|95|[1-9]))",
            compact,
        ):
            return "lumix"
        return "panasonic"

    if "OM DIGITAL" in make_u or "OM SYSTEM" in make_u:
        return "om"
    if "OLYMPUS" in text:
        return "olympus"

    for key, tokens in _PHONE_MAKE_TOKENS:
        if any(token in make_u for token in tokens):
            return key

    for key, tokens in (
        ("nikon", ("NIKON",)),
        ("canon", ("CANON",)),
        ("sony", ("SONY",)),
        ("fujifilm", ("FUJIFILM",)),
        ("leica", ("LEICA",)),
        ("hasselblad", ("HASSELBLAD",)),
        ("dji", ("DJI",)),
    ):
        if any(token in text for token in tokens):
            return key

    if "IPHONE" in text or "IPAD" in text:
        return "apple"
    if model_u.startswith("SM-"):
        return "samsung"
    if "HONOR" in text:
        return "honor"
    if "HUAWEI" in text:
        return "huawei"
    if any(token in model_u for token in ("REDMI", "POCO")):
        return "xiaomi"
    if model_u.startswith("CPH"):
        return "oppo"
    if "VIVO" in text:
        return "vivo"
    if "ONEPLUS" in text or "ONE PLUS" in text:
        return "oneplus"
    if model_u.startswith("RMX"):
        return "realme"
    if "PIXEL" in text:
        return "google"
    if model_u.startswith(("MOTO", "XT")):
        return "motorola"
    if "NOTHING" in text:
        return "nothing"
    if "NOKIA" in text or model_u.startswith("TA-"):
        return "nokia"
    return ""


@dataclass
class PhotoMeta:
    path: str
    width: int = 0
    height: int = 0
    make: str = ""
    model: str = ""
    lens: str = ""
    f_number: Optional[float] = None
    exposure_time: Optional[float] = None
    iso: Optional[int] = None
    focal_length: Optional[float] = None
    focal_35mm: Optional[int] = None
    focal_plane_x: Optional[float] = None
    focal_plane_y: Optional[float] = None
    focal_plane_unit: Optional[int] = None
    datetime: str = ""
    orientation: int = 1
    exposure_bias: Optional[float] = None
    exposure_program: Optional[int] = None
    metering_mode: Optional[int] = None
    white_balance: Optional[int] = None
    altitude: Optional[float] = None
    software: str = ""
    artist: str = ""
    copyright: str = ""
    gps_lat: Optional[float] = None
    gps_lon: Optional[float] = None
    location: str = ""
    brand_override: str = ""

    @property
    def auto_brand_key(self) -> str:
        return detect_brand(self.make, self.model)

    @property
    def brand_key(self) -> str:
        return self.brand_override or self.auto_brand_key

    @property
    def auto_brand_name(self) -> str:
        return BRAND_NAMES.get(self.auto_brand_key, (self.make or "").strip())

    @property
    def brand_name(self) -> str:
        return BRAND_NAMES.get(self.brand_key, (self.make or "").strip())

    @property
    def auto_brand_label(self) -> str:
        return BRAND_LABELS.get(self.auto_brand_key, (self.make or "").strip())

    @property
    def brand_label(self) -> str:
        return BRAND_LABELS.get(self.brand_key, (self.make or "").strip())

    def _readable_model(self) -> str:
        model = " ".join(self.model.split())
        # Nikon EXIF uses "Z50_2" for the second generation; make it readable.
        if model.upper().startswith("NIKON"):
            for suffix, roman in (("_3", " III"), ("_2", " II")):
                if model.endswith(suffix):
                    model = model[: -len(suffix)] + roman
                    break
        return model

    @property
    def camera_display(self) -> str:
        model = self._readable_model()
        if not model:
            return self.auto_brand_name
        key = self.auto_brand_name.lower()
        if key and key not in model.lower() and not model.lower().startswith(key):
            return f"{self.auto_brand_name} {model}".strip()
        return model

    @property
    def lens_display(self) -> str:
        return " ".join(self.lens.split())

    @property
    def equivalent_focal_length(self) -> Optional[float]:
        """Return the 35mm-equivalent focal length, or None when unknown."""
        if self.focal_35mm:
            return float(self.focal_35mm)
        return self._focal_from_focal_plane()

    def _focal_from_focal_plane(self) -> Optional[float]:
        focal = self.focal_length
        x_res = self.focal_plane_x
        y_res = self.focal_plane_y
        if not focal or not x_res or not y_res or x_res <= 0 or y_res <= 0:
            return None
        if not self.width or not self.height:
            return None
        unit_mm = {2: 25.4, 3: 10.0}.get(self.focal_plane_unit or 0)
        if not unit_mm:
            return None
        sensor_w = self.width / x_res * unit_mm
        sensor_h = self.height / y_res * unit_mm
        diagonal = math.hypot(sensor_w, sensor_h)
        if diagonal <= 1.0 or diagonal > 500:
            return None
        crop = 43.266615 / diagonal
        if not 0.3 <= crop <= 30:
            return None
        return focal * crop

    @property
    def has_gps(self) -> bool:
        return self.gps_lat is not None and self.gps_lon is not None

    @property
    def display_width(self) -> int:
        return self.height if self.orientation in (5, 6, 7, 8) else self.width

    @property
    def display_height(self) -> int:
        return self.width if self.orientation in (5, 6, 7, 8) else self.height

    def coords_text(self) -> str:
        if not self.has_gps:
            return ""
        lat = abs(self.gps_lat)
        lon = abs(self.gps_lon)
        return f"{lat:.6f}°{'N' if self.gps_lat >= 0 else 'S'}, {lon:.6f}°{'E' if self.gps_lon >= 0 else 'W'}"


def _clean(value) -> str:
    if value is None:
        return ""
    if isinstance(value, bytes):
        value = value.decode("utf-8", "ignore")
    return str(value).replace("\x00", "").strip()


def _float(value) -> Optional[float]:
    if value is None:
        return None
    try:
        number = float(value)
    except (TypeError, ValueError, ZeroDivisionError, OverflowError):
        return None
    if math.isnan(number) or math.isinf(number):
        return None
    return number


def _int_tag(value) -> Optional[int]:
    number = _float(value)
    if number is None:
        return None
    return int(round(number))


def _gps_altitude(data: dict) -> Optional[float]:
    value = _float(data.get("GPSAltitude"))
    if value is None or abs(value) > 20000:
        return None
    ref_value = data.get("GPSAltitudeRef")
    if isinstance(ref_value, bytes):
        ref = ref_value[0] if ref_value else 0
    else:
        ref = int(_float(ref_value) or 0)
    return -value if ref == 1 else value


def _read_gps(exif) -> tuple[Optional[float], Optional[float], Optional[float]]:
    try:
        gps = exif.get_ifd(0x8825)
    except Exception:
        return None, None, None
    if not gps:
        return None, None, None
    data = {GPSTAGS.get(k, k): v for k, v in gps.items()}
    altitude = _gps_altitude(data)
    try:
        lat_dms = data.get("GPSLatitude")
        lon_dms = data.get("GPSLongitude")
        if not lat_dms or not lon_dms:
            return None, None, altitude
        lat = _dms(lat_dms)
        lon = _dms(lon_dms)
        if _clean(data.get("GPSLatitudeRef")).upper() == "S":
            lat = -lat
        if _clean(data.get("GPSLongitudeRef")).upper() == "W":
            lon = -lon
        if abs(lat) > 90 or abs(lon) > 180:
            return None, None, altitude
        return lat, lon, altitude
    except Exception:
        return None, None, altitude


def _dms(values) -> float:
    numbers = [float(v) for v in values]
    if len(numbers) == 2:
        return numbers[0] + numbers[1] / 60.0
    return numbers[0] + numbers[1] / 60.0 + numbers[2] / 3600.0


def _lens_from_spec(spec) -> str:
    if not spec:
        return ""
    try:
        values = [float(v) for v in spec]
        if len(values) >= 4:
            focal = f"{values[0]:g}-{values[1]:g}mm" if values[0] != values[1] else f"{values[0]:g}mm"
            aperture = f"f/{values[2]:g}-{values[3]:g}" if values[2] != values[3] else f"f/{values[2]:g}"
            return f"{focal} {aperture}"
    except (TypeError, ValueError):
        pass
    return ""


def read_meta(path: str) -> PhotoMeta:
    """Read the EXIF fields PhotoBound displays. Never raises for missing EXIF."""
    path = str(path)
    try:
        with Image.open(path) as image:
            width, height = image.size
            exif = image.getexif()

            tags: dict = {}
            for key, value in exif.items():
                tags[TAGS.get(key, key)] = value
            try:
                ifd = exif.get_ifd(0x8769)
                for key, value in ifd.items():
                    tags[TAGS.get(key, key)] = value
            except Exception:
                pass
            lat, lon, altitude = _read_gps(exif)
    except Exception:
        return PhotoMeta(path=path)

    make = _clean(tags.get("Make"))
    model = _clean(tags.get("Model"))
    lens = _clean(tags.get("LensModel")) or _lens_from_spec(tags.get("LensSpecification"))
    f_number = _float(tags.get("FNumber"))
    if f_number is None:
        f_number = _float(tags.get("ApertureValue"))
    exposure_time = _float(tags.get("ExposureTime"))
    iso_value = tags.get("PhotographicSensitivity") or tags.get("ISOSpeedRatings")
    iso = None
    if iso_value is not None:
        try:
            iso = int(iso_value[0]) if isinstance(iso_value, (list, tuple)) else int(iso_value)
        except (TypeError, ValueError):
            iso = None
    focal_length = _float(tags.get("FocalLength"))
    focal_35mm_value = _float(tags.get("FocalLengthIn35mmFilm"))
    focal_35mm = int(round(focal_35mm_value)) if focal_35mm_value else None
    focal_plane_unit = None
    unit_value = _float(tags.get("FocalPlaneResolutionUnit"))
    if unit_value:
        focal_plane_unit = int(round(unit_value))

    raw_date = _clean(tags.get("DateTimeOriginal")) or _clean(tags.get("DateTime"))
    date_text = ""
    if raw_date:
        date_text = raw_date.replace(":", "-", 2).replace("T", " ")[:16]

    try:
        orientation = int(tags.get("Orientation") or 1)
    except (TypeError, ValueError):
        orientation = 1
    if orientation not in ORIENTATION_LABELS:
        orientation = 1

    return PhotoMeta(
        path=path,
        width=width,
        height=height,
        make=make,
        model=model,
        lens=lens,
        f_number=f_number,
        exposure_time=exposure_time,
        iso=iso,
        focal_length=focal_length,
        focal_35mm=focal_35mm,
        focal_plane_x=_float(tags.get("FocalPlaneXResolution")),
        focal_plane_y=_float(tags.get("FocalPlaneYResolution")),
        focal_plane_unit=focal_plane_unit,
        datetime=date_text,
        orientation=orientation,
        exposure_bias=_float(tags.get("ExposureBiasValue")),
        exposure_program=_int_tag(tags.get("ExposureProgram")),
        metering_mode=_int_tag(tags.get("MeteringMode")),
        white_balance=_int_tag(tags.get("WhiteBalance")),
        altitude=altitude,
        software=_clean(tags.get("Software")),
        artist=_clean(tags.get("Artist")),
        copyright=_clean(tags.get("Copyright")),
        gps_lat=lat,
        gps_lon=lon,
    )


def focal_text(meta: PhotoMeta, mode: str = "physical") -> str:
    """Format the focal length for the selected display mode.

    Falls back to the physical focal length when no equivalent value exists.
    """
    physical = f"{meta.focal_length:g}mm" if meta.focal_length else ""
    if not physical:
        return ""
    equivalent = meta.equivalent_focal_length
    if equivalent is None:
        return physical
    eq = f"{equivalent:.0f}mm eq."
    if mode == "both":
        return f"{physical} ({eq})"
    if mode == "equivalent":
        return eq
    return physical


def format_exposure(meta: PhotoMeta, focal_mode: str = "physical") -> str:
    focal = focal_text(meta, focal_mode)
    core = []
    if meta.f_number:
        core.append(f"f/{meta.f_number:g}")
    if meta.exposure_time:
        seconds = meta.exposure_time
        if seconds >= 1:
            core.append(f"{seconds:g}s")
        else:
            core.append(f"1/{round(1 / seconds)}s")
    if meta.iso:
        core.append(f"ISO{meta.iso}")
    exposure = "   ".join(core)
    if focal and exposure:
        return f"{focal}   {exposure}"
    return focal or exposure


def format_extras(meta: PhotoMeta, fields: dict) -> str:
    """Format the optional advanced capture fields as one compact line."""
    pieces = []
    if fields.get("exposure_compensation") and meta.exposure_bias is not None:
        pieces.append(_format_ev(meta.exposure_bias))
    if fields.get("metering") and meta.metering_mode:
        pieces.append(metering_label(meta.metering_mode, meta.brand_key))
    if fields.get("white_balance") and meta.white_balance is not None:
        label = WHITE_BALANCE_LABELS.get(meta.white_balance, "未知")
        pieces.append(f"白平衡 {label}")
    if fields.get("exposure_program") and meta.exposure_program:
        pieces.append(EXPOSURE_PROGRAM_LABELS.get(meta.exposure_program, "未知"))
    if fields.get("altitude") and meta.altitude is not None:
        pieces.append(f"海拔 {_format_altitude(meta.altitude)}")
    return " · ".join(pieces)


def _format_ev(value: float) -> str:
    if abs(value) < 0.05:
        return "0EV"
    text = f"{value:+.1f}".rstrip("0").rstrip(".")
    return f"{text}EV"


def _format_altitude(value: float) -> str:
    if abs(value - round(value)) < 0.05:
        return f"{int(round(value))}m"
    return f"{value:.1f}m"


def _normalize_exif_orientation(raw: bytes) -> bytes:
    """Set the IFD0 Orientation tag to 1 in place, keeping all other bytes."""
    try:
        start = 6 if raw.startswith(b"Exif\x00\x00") else 0
        tiff = raw[start:]
        if len(tiff) < 8:
            return raw
        if tiff[:2] == b"II":
            endian = "<"
        elif tiff[:2] == b"MM":
            endian = ">"
        else:
            return raw
        ifd_offset = struct.unpack_from(endian + "I", tiff, 4)[0]
        if ifd_offset + 2 > len(tiff):
            return raw
        count = struct.unpack_from(endian + "H", tiff, ifd_offset)[0]
        base = ifd_offset + 2
        for index in range(count):
            entry = base + index * 12
            if entry + 12 > len(tiff):
                break
            tag, value_type, value_count = struct.unpack_from(
                endian + "HHI", tiff, entry
            )
            if tag != 0x0112 or value_count != 1:
                continue
            if value_type not in (3, 4):
                return raw
            data = bytearray(raw)
            value_at = start + entry + 8
            if value_type == 3:
                struct.pack_into(endian + "H", data, value_at, 1)
            else:
                struct.pack_into(endian + "I", data, value_at, 1)
            return bytes(data)
    except (struct.error, ValueError, IndexError):
        return raw
    return raw


def read_source_exif(source_path: str) -> Optional[bytes]:
    """Return source EXIF with Orientation normalized to 1, or None."""
    try:
        with Image.open(source_path) as image:
            raw = image.info.get("exif")
            if not raw:
                exif = image.getexif()
                raw = exif.tobytes() if exif else None
            return _normalize_exif_orientation(raw) if raw else None
    except Exception:
        return None


def _decode_exif_bytes(value: bytes) -> str:
    data = value
    if data.startswith(b"ASCII\x00\x00\x00"):
        data = data[7:]
    elif data.startswith(b"UNICODE\x00"):
        try:
            return data[8:].decode("utf-16", "ignore").strip("\x00 ").strip()
        except Exception:
            return ""
    for encoding in ("utf-8", "gbk", "latin-1"):
        try:
            text = data.decode(encoding)
        except UnicodeDecodeError:
            continue
        text = "".join(ch for ch in text if ch.isprintable()).strip()
        if text:
            return text
    return f"<{len(value)} 字节二进制>"


def _tag_text(value) -> str:
    if value is None:
        return ""
    if isinstance(value, bytes):
        return _decode_exif_bytes(value)
    if isinstance(value, (list, tuple)):
        if len(value) > 16:
            return f"<{len(value)} 项>"
        return ", ".join(_tag_text(item) for item in value)
    if not isinstance(value, (int, str)):
        number = _float(value)
        if number is not None:
            return f"{number:g}"
    return str(value).replace("\x00", "").strip()


def _maker_note_bytes(exif) -> bytes:
    try:
        ifd = exif.get_ifd(0x8769)
        value = ifd.get(0x927C)
        if isinstance(value, (bytes, bytearray)) and value:
            return bytes(value)
    except Exception:
        pass
    try:
        value = exif.get(0x927C)
        if isinstance(value, (bytes, bytearray)) and value:
            return bytes(value)
    except Exception:
        pass
    return b""


@dataclass
class ShutterCountReport:
    total: Optional[int] = None
    mechanical: Optional[int] = None
    total_label: str = "总快门数"
    source: str = ""
    note: str = ""


def _ifd_raw_entries(data: bytes, offset: int, endian: str, base: int) -> dict:
    """Return tag -> (type, count, size, value_offset, raw_bytes)."""
    entries = {}
    if offset < 0 or offset + 2 > len(data):
        return entries
    try:
        count = struct.unpack_from(endian + "H", data, offset)[0]
        if count > 2000:
            return entries
        for index in range(count):
            entry = offset + 2 + index * 12
            if entry + 12 > len(data):
                break
            tag, value_type, value_count = struct.unpack_from(
                endian + "HHI", data, entry
            )
            size = {
                1: 1,
                2: 1,
                3: 2,
                4: 4,
                5: 8,
                6: 1,
                7: 1,
                8: 2,
                9: 4,
                10: 8,
                11: 4,
                12: 8,
            }.get(value_type, 1) * value_count
            if size <= 4:
                value_offset = entry + 8
            else:
                value_offset = base + struct.unpack_from(
                    endian + "I", data, entry + 8
                )[0]
            if value_offset < 0 or value_offset + size > len(data):
                raw = b""
            else:
                raw = data[value_offset:value_offset + size]
            entries[tag] = (value_type, value_count, size, value_offset, raw)
    except (struct.error, ValueError, IndexError):
        return entries
    return entries


def _entry_int(entry, endian: str) -> Optional[int]:
    if not entry:
        return None
    _, _, _, _, raw = entry
    if len(raw) == 2:
        return struct.unpack(endian + "H", raw)[0]
    if len(raw) == 4:
        return struct.unpack(endian + "I", raw)[0]
    return None


def _valid_count(value: Optional[int], allow_zero: bool = False) -> Optional[int]:
    if value is None:
        return None
    if value in (0xFFFF, 0xFFFFFFFF):
        return None
    if allow_zero:
        return value if 0 <= value <= 20_000_000 else None
    return value if 0 < value <= 20_000_000 else None


def _tiff_info(raw: bytes) -> tuple[bytes, str]:
    if not raw:
        return b"", "<"
    start = 6 if raw.startswith(b"Exif\x00\x00") else 0
    tiff = raw[start:]
    if len(tiff) < 8:
        return b"", "<"
    if tiff[:2] == b"II":
        return tiff, "<"
    if tiff[:2] == b"MM":
        return tiff, ">"
    return b"", "<"


def _maker_note_offset(raw_exif: bytes) -> int:
    """MakerNote value offset relative to the main TIFF header, or 0."""
    tiff, endian = _tiff_info(raw_exif)
    if not tiff:
        return 0
    try:
        ifd0_offset = struct.unpack_from(endian + "I", tiff, 4)[0]
        ifd0 = _ifd_raw_entries(tiff, ifd0_offset, endian, 0)
        exif_offset = _entry_int(ifd0.get(0x8769), endian)
        if not exif_offset:
            return 0
        exif_ifd = _ifd_raw_entries(tiff, exif_offset, endian, 0)
        maker = exif_ifd.get(0x927C)
        if maker and maker[2] > 4:
            return maker[3]
    except (struct.error, ValueError, IndexError):
        return 0
    return 0


def _nikon_entries(maker: bytes) -> Optional[dict]:
    if not maker:
        return None
    if maker.startswith(b"Nikon\x00\x02"):
        tiff = maker[10:]
    elif maker[:2] in (b"II", b"MM"):
        tiff = maker
    else:
        return None
    endian = "<" if tiff[:2] == b"II" else ">"
    try:
        ifd_offset = struct.unpack_from(endian + "I", tiff, 4)[0]
    except struct.error:
        return None
    entries = _ifd_raw_entries(tiff, ifd_offset, endian, 0)
    return entries or None


def _nikon_endian(maker: bytes) -> str:
    if maker.startswith(b"Nikon\x00\x02") and len(maker) >= 12:
        return "<" if maker[10:12] == b"II" else ">"
    return "<" if maker[:2] == b"II" else ">"


def _nikon_shutter_count(maker: bytes) -> Optional[int]:
    """Read Nikon MakerNote tag 0x00A7 when present and plausible."""
    entries = _nikon_entries(maker) or {}
    entry = entries.get(0x00A7)
    value = _entry_int(entry, _nikon_endian(maker))
    return _valid_count(value)


def _nikon_mechanical_count(maker: bytes) -> Optional[int]:
    entries = _nikon_entries(maker) or {}
    entry = entries.get(0x0037)
    value = _entry_int(entry, _nikon_endian(maker))
    return _valid_count(value, allow_zero=True)


CANON_RULES = [
    (
        re.compile(r"EOS R6 Mark II|EOS R8\b|EOS R50\b", re.I),
        (0x0D29,),
        0,
    ),
    (
        re.compile(r"EOS R5\b(?! Mark II)|EOS R6\b(?! Mark II)", re.I),
        (0x0AF1,),
        0,
    ),
    (re.compile(r"EOS RP\b", re.I), (0x0960, 0x095C), 0),
    (re.compile(r"EOS R7\b|EOS R10\b", re.I), (0x0C93,), 0),
    (re.compile(r"EOS R100\b", re.I), (0x0ACF,), 0),
    (re.compile(r"EOS R3\b", re.I), (0x0FA9,), 0),
    (re.compile(r"PowerShot G5 X Mark II", re.I), (0x0293,), 0),
    (re.compile(r"1Ds? Mark III$", re.I), (0x0176,), 1),
]


def _canon_report(meta: PhotoMeta, maker: bytes, endian: str, maker_abs: int):
    entries = _ifd_raw_entries(maker, 0, endian, -maker_abs) if maker else {}
    info = entries.get(0x000D)
    if not info or not info[4]:
        return None, "", ""
    block = info[4]
    for pattern, offsets, adjust in CANON_RULES:
        if not pattern.search(meta.model):
            continue
        for offset in offsets:
            if offset + 4 > len(block):
                continue
            value = struct.unpack_from(endian + "I", block, offset)[0]
            value = _valid_count(value)
            if value is not None:
                return value + adjust, "Canon MakerNote 0x000D CameraInfo", (
                    "总快门数，含电子快门与机械快门"
                )
    return None, "", ""


SONY_9050_RULES = [
    (
        "Tag9050d",
        re.compile(
            r"ILCE-(6700|7CM2|7CR)|ILME-FX2|ZV-(E1|E10M2)|ILCE-(1M2|7RM6)",
            re.I,
        ),
        0x0A,
        "机械快门次数",
    ),
    (
        "Tag9050c",
        re.compile(r"ILCE-(1\b|7M4|7RM5|7SM3)|ILME-FX3", re.I),
        0x3A,
        "总快门数",
    ),
    (
        "Tag9050b",
        re.compile(
            r"ILCE-(6100A?|6300|6400A?|6500|6600|7C|7M3|7RM2|7RM3A?|7RM4A?|7SM2|9\b|9M2)"
            r"|ILCA-99M2|ZV-E10\b",
            re.I,
        ),
        0x3A,
        "总快门数",
    ),
    (
        "Tag9050a",
        re.compile(
            r"ILCA-(68|77M2)|ILCE-(3000|3500|5000|5100|6000|7\b|7M2|7R|7S|QX1)"
            r"|NEX-|SLT-",
            re.I,
        ),
        0x32,
        "总快门数",
    ),
]


def _sony_report(meta: PhotoMeta, maker: bytes, endian: str, maker_abs: int):
    if not maker:
        return None, "", ""
    if maker.startswith(b"SONY DSC ") or maker.startswith(b"SONY CAM "):
        ifd_offset = 12
    elif maker[:2] in (b"II", b"MM"):
        ifd_offset = 0
    else:
        return None, "", ""
    entries = _ifd_raw_entries(maker, ifd_offset, endian, -maker_abs)
    block_entry = entries.get(0x9050)
    if not block_entry or not block_entry[4]:
        return None, "", ""
    block = block_entry[4]
    for name, pattern, offset, label in SONY_9050_RULES:
        if not pattern.search(meta.model):
            continue
        if name == "Tag9050d" and meta.model.upper().startswith(("ILCE-1M2", "ILCE-7RM6")):
            if not block.startswith(b"\x00\x00\x00\x00\x00"):
                continue
        if offset + 4 > len(block):
            continue
        value = struct.unpack_from("<I", block, offset)[0] & 0x00FFFFFF
        value = _valid_count(value)
        if value is not None:
            note = "总曝光次数，部分机型 16 位回绕"
            if label == "机械快门次数":
                note = "机械快门动作次数，不包含电子快门"
            return value, f"Sony MakerNote 0x9050（{name}）", note
    return None, "", ""


def _fuji_report(maker: bytes):
    if not maker or not maker.startswith(b"FUJIFILM") or len(maker) < 12:
        return None, "", ""
    try:
        ifd_offset = struct.unpack_from("<I", maker, 8)[0]
    except struct.error:
        return None, "", ""
    entries = _ifd_raw_entries(maker, ifd_offset, "<", 0)
    entry = entries.get(0x1438)
    if not entry or len(entry[4]) < 2:
        return None, "", ""
    value = struct.unpack_from("<H", entry[4], 0)[0] & 0x7FFF
    value = _valid_count(value, allow_zero=True)
    if value is None:
        return None, "", ""
    return value, "FujiFilm MakerNote 0x1438 ImageCount", (
        "ImageCount 拍摄张数，可能随固件升级重置，不等同机械快门次数"
    )


def _pentax_report(maker: bytes, endian: str):
    if not maker:
        return None, "", ""
    if maker.startswith(b"AOC\x00") and len(maker) >= 8:
        if maker[4:6] == b"II":
            endian = "<"
        elif maker[4:6] == b"MM":
            endian = ">"
        offset = 6
        base = 6
    elif maker.startswith(b"PENTAX \x00") and len(maker) >= 12:
        if maker[8:10] == b"II":
            endian = "<"
        elif maker[8:10] == b"MM":
            endian = ">"
        offset = 10
        base = 10
    else:
        return None, "", ""
    entries = _ifd_raw_entries(maker, offset, endian, base)
    date = entries.get(0x0006)
    time_entry = entries.get(0x0007)
    count_entry = entries.get(0x005D)
    if not date or not time_entry or not count_entry:
        return None, "", ""
    if len(date[4]) < 4 or len(time_entry[4]) < 3 or len(count_entry[4]) < 4:
        return None, "", ""
    try:
        value = (
            struct.unpack(">I", count_entry[4][:4])[0]
            ^ struct.unpack(">I", date[4][:4])[0]
            ^ (0xFFFFFFFF - struct.unpack(">I", time_entry[4][:3] + b"\x00")[0])
        )
    except struct.error:
        return None, "", ""
    value = _valid_count(value)
    if value is None:
        return None, "", ""
    return value, "Pentax MakerNote 0x005D ShutterCount", (
        "机械快门动作次数，不包含实时取景与视频拍摄，可能被维修重置"
    )


def _shutter_count_report(
    meta: PhotoMeta,
    maker: bytes,
    endian: str,
    maker_abs: int,
) -> ShutterCountReport:
    brand = meta.brand_key
    report = ShutterCountReport()
    if brand == "nikon":
        total = _nikon_shutter_count(maker)
        mechanical = _nikon_mechanical_count(maker)
        if total is not None or mechanical is not None:
            report.total = total
            report.mechanical = mechanical
            report.source = "Nikon MakerNote 0x00A7 / 0x0037"
            report.note = "总快门数含电子快门；机械快门次数来自 0x0037"
            return report
    elif brand == "canon":
        total, report.source, report.note = _canon_report(meta, maker, endian, maker_abs)
        if total is not None:
            report.total = total
            return report
    elif brand == "sony":
        value, report.source, report.note = _sony_report(meta, maker, endian, maker_abs)
        if value is not None:
            if report.note.startswith("机械"):
                report.mechanical = value
            else:
                report.total = value
            return report
    elif brand == "fujifilm":
        value, report.source, report.note = _fuji_report(maker)
        if value is not None:
            report.total = value
            report.total_label = "拍摄张数（ImageCount）"
            return report
    elif brand == "pentax":
        value, report.source, report.note = _pentax_report(maker, endian)
        if value is not None:
            report.mechanical = value
            return report

    labels = {
        "panasonic": "Panasonic",
        "lumix": "LUMIX",
        "olympus": "Olympus",
        "om": "OM System",
        "ricoh": "Ricoh",
        "leica": "Leica",
        "hasselblad": "Hasselblad",
    }
    name = labels.get(brand, meta.brand_name or meta.make or "该机型")
    report.note = f"该机型不支持或未提供（{name} MakerNotes 无可用快门次数字段）"
    return report


def _ifd_entries(ifd, prefix: str = "", names=TAGS) -> list:
    entries = []
    for key, value in (ifd or {}).items():
        name = names.get(key, f"0x{key:04X}")
        entries.append((key, f"{prefix}{name} (0x{key:04X})", value))
    return entries


def read_exif_groups(path: str) -> list[tuple[str, list[tuple[str, str]]]]:
    """Build grouped, human-readable EXIF details for the viewer dialog."""
    path = str(path)
    meta = read_meta(path)
    groups: list[tuple[str, list[tuple[str, str]]]] = []
    try:
        with Image.open(path) as image:
            stored_size = image.size
            exif = image.getexif()
            ifd0 = dict(exif.items())
            exif_ifd = dict(exif.get_ifd(0x8769))
            gps_ifd = dict(exif.get_ifd(0x8825))
            maker = _maker_note_bytes(exif)
            raw_exif = image.info.get("exif") or exif.tobytes()
    except Exception:
        return [("读取失败", [("EXIF", "无法读取该文件的 EXIF 信息。")])]

    _, endian = _tiff_info(raw_exif or b"")
    maker_abs = _maker_note_offset(raw_exif or b"")

    tags = {TAGS.get(key, key): value for key, value in ifd0.items()}
    exif_tags = {TAGS.get(key, key): value for key, value in exif_ifd.items()}
    gps_tags = {GPSTAGS.get(key, key): value for key, value in gps_ifd.items()}

    def put(group, label, value):
        text = _tag_text(value)
        if text:
            group.append((label, text))

    photo = []
    put(photo, "文件名", Path(path).name)
    put(photo, "文件路径", path)
    put(photo, "存储像素", f"{stored_size[0]} × {stored_size[1]}")
    put(photo, "显示像素", f"{meta.display_width} × {meta.display_height}")
    orientation_label = ORIENTATION_LABELS.get(meta.orientation, "未知")
    put(photo, "方向", f"{meta.orientation}（{orientation_label}）")
    put(photo, "软件", meta.software or tags.get("Software"))
    if "ColorSpace" in exif_tags:
        raw = _int_tag(exif_tags.get("ColorSpace"))
        label = COLOR_SPACE_LABELS.get(raw, "未知") if raw is not None else "未知"
        put(photo, "色彩空间", f"{raw}（{label}）")
    groups.append(("文件与方向", photo))

    camera = []
    put(camera, "厂商", meta.make)
    put(camera, "型号", meta.model)
    put(camera, "镜头", meta.lens)
    put(camera, "镜头规格", exif_tags.get("LensSpecification"))
    put(camera, "机身序列号", exif_tags.get("BodySerialNumber"))
    put(camera, "镜头序列号", exif_tags.get("LensSerialNumber"))
    put(camera, "机身固件", exif_tags.get("CameraFirmware") or exif_tags.get("FirmwareVersion"))
    groups.append(("相机与镜头", camera))

    exposure = []
    put(exposure, "拍摄时间", exif_tags.get("DateTimeOriginal") or tags.get("DateTime"))
    put(exposure, "数字化时间", exif_tags.get("DateTimeDigitized"))
    if meta.exposure_time:
        if meta.exposure_time >= 1:
            put(exposure, "曝光时间", f"{meta.exposure_time:g}s")
        else:
            put(exposure, "曝光时间", f"1/{round(1 / meta.exposure_time)}s")
    if meta.f_number:
        put(exposure, "光圈", f"f/{meta.f_number:g}")
    if meta.iso:
        put(exposure, "ISO", meta.iso)
    if meta.focal_length:
        put(exposure, "焦距", f"{meta.focal_length:g}mm")
    if meta.focal_35mm:
        put(exposure, "等效焦距", f"{meta.focal_35mm}mm（EXIF FocalLengthIn35mmFilm）")
    elif meta.equivalent_focal_length is not None:
        put(exposure, "等效焦距", f"{meta.equivalent_focal_length:.0f}mm（焦平面参数推算）")
    else:
        put(exposure, "等效焦距", "未提供")
    if meta.exposure_bias is not None:
        put(exposure, "曝光补偿", _format_ev(meta.exposure_bias))
    if meta.exposure_program is not None:
        label = EXPOSURE_PROGRAM_LABELS.get(meta.exposure_program, "未知")
        put(exposure, "曝光程序", f"{meta.exposure_program}（{label}）")
    if meta.metering_mode is not None:
        label = metering_label(meta.metering_mode, meta.brand_key)
        put(exposure, "测光模式", f"{meta.metering_mode}（{label}）")
    if meta.white_balance is not None:
        label = WHITE_BALANCE_LABELS.get(meta.white_balance, "未知")
        put(exposure, "白平衡", f"{meta.white_balance}（{label}）")
    if "Flash" in exif_tags:
        raw = _int_tag(exif_tags.get("Flash"))
        label = FLASH_LABELS.get(raw, "未知") if raw is not None else "未知"
        put(exposure, "闪光灯", f"{raw}（{label}）")
    put(exposure, "光源", exif_tags.get("LightSource"))
    put(exposure, "曝光模式", exif_tags.get("ExposureMode"))
    put(exposure, "场景拍摄类型", exif_tags.get("SceneCaptureType"))
    put(exposure, "快门速度值", exif_tags.get("ShutterSpeedValue"))
    put(exposure, "光圈值", exif_tags.get("ApertureValue"))
    put(exposure, "最大光圈", exif_tags.get("MaxApertureValue"))
    put(exposure, "亮度值", exif_tags.get("BrightnessValue"))
    groups.append(("曝光参数", exposure))

    location = []
    if meta.has_gps:
        lat = meta.gps_lat
        lon = meta.gps_lon
        put(location, "纬度", f"{abs(lat):.6f}°{'N' if lat >= 0 else 'S'}")
        put(location, "经度", f"{abs(lon):.6f}°{'E' if lon >= 0 else 'W'}")
        put(location, "经纬度", f"{lat:.6f}, {lon:.6f}")
    if meta.altitude is not None:
        put(location, "海拔", f"{meta.altitude:g}m")
    put(location, "GPS 日期", gps_tags.get("GPSDateStamp"))
    put(location, "GPS 时间", gps_tags.get("GPSTimeStamp"))
    put(location, "定位状态", gps_tags.get("GPSStatus"))
    put(location, "地图基准", gps_tags.get("GPSMapDatum"))
    put(location, "拍摄方向", gps_tags.get("GPSImgDirection"))
    if meta.location:
        put(location, "已解析地址", meta.location)
    groups.append(("位置信息", location))

    rights = []
    put(rights, "作者", meta.artist)
    put(rights, "版权", meta.copyright)
    put(rights, "图像描述", tags.get("ImageDescription"))
    put(rights, "用户注释", exif_tags.get("UserComment"))
    put(rights, "XP 作者", tags.get("XPAuthor"))
    groups.append(("作者与版权", rights))

    report = _shutter_count_report(meta, maker, endian, maker_abs)
    maker_group = []
    if maker:
        put(maker_group, "MakerNotes", f"已检测到（{len(maker)} 字节）")
    else:
        put(maker_group, "MakerNotes", "未检测到")
    if report.total is not None:
        put(maker_group, report.total_label, f"{report.total:,} 次")
    if report.mechanical is not None:
        put(maker_group, "机械快门次数", f"{report.mechanical:,} 次")
    if report.total is None and report.mechanical is None:
        put(maker_group, "快门次数", "该机型不支持或未提供")
    if report.source:
        put(maker_group, "来源", report.source)
    if report.note:
        put(
            maker_group,
            "说明",
            report.note if maker else "未检测到 MakerNotes，无法读取快门次数",
        )
    groups.append(("MakerNotes", maker_group))

    all_tags = []
    for key, label, value in _ifd_entries(ifd0):
        if key == 0x927C:
            continue
        all_tags.append((label, _tag_text(value)[:500]))
    for key, label, value in _ifd_entries(exif_ifd, "Exif · "):
        if key == 0x927C:
            continue
        all_tags.append((label, _tag_text(value)[:500]))
    for key, label, value in _ifd_entries(gps_ifd, "GPS · ", GPSTAGS):
        all_tags.append((label, _tag_text(value)[:500]))
    if all_tags:
        groups.append(("全部 EXIF 标签", all_tags))
    elif not ifd0 and not exif_ifd and not gps_ifd:
        groups.append(("提示", [("EXIF", "未检测到 EXIF 信息。")]))

    return groups


def copyright_text(meta: PhotoMeta, cfg) -> str:
    artist = (cfg.artist or "").strip() or meta.artist
    notice = (cfg.copyright or "").strip() or meta.copyright
    notice = notice.lstrip("© ").strip()
    pieces = [piece for piece in (artist, notice) if piece]
    if not pieces:
        return ""
    return "© " + " · ".join(pieces)


# ---------------------------------------------------------------------------
# Reverse geocoding (optional, network backed, cached on disk)
# ---------------------------------------------------------------------------

_GEO_CACHE: Optional[dict] = None


def _cache_file() -> Path:
    return config_dir() / "geocode_cache.json"


def _load_cache() -> dict:
    global _GEO_CACHE
    if _GEO_CACHE is None:
        try:
            with _cache_file().open("r", encoding="utf-8") as fh:
                data = json.load(fh)
            _GEO_CACHE = data if isinstance(data, dict) else {}
        except (OSError, ValueError):
            _GEO_CACHE = {}
    return _GEO_CACHE


def _save_cache(cache: dict) -> None:
    try:
        with _cache_file().open("w", encoding="utf-8") as fh:
            json.dump(cache, fh, ensure_ascii=False, indent=1)
    except OSError:
        pass


_NOMINATIM_LOCK = threading.Lock()
_NOMINATIM_LAST = 0.0


def _join_parts(parts, limit: int = 7) -> str:
    unique = []
    for part in parts:
        part = _clean(part).strip(",")
        if part and part not in unique:
            unique.append(part)
        if len(unique) >= limit:
            break
    return ", ".join(unique)


_ADMIN_FIELDS = (
    "city_district",
    "district",
    "county",
    "city",
    "state",
    "province",
    "region",
    "country",
)
_STREET_LEVEL_SUFFIXES = ("街道", "镇", "乡", "苏木", "社区", "街区", "小区", "村", "嘎查")
_PROVINCE_SUFFIXES = ("省", "自治区", "特别行政区")
_CITY_SUFFIXES = ("市", "自治州", "地区", "盟")


def _nominatim_label(data: dict) -> str:
    address = data.get("address") or {}
    road = _clean(
        address.get("road")
        or address.get("pedestrian")
        or address.get("footway")
        or address.get("path")
        or address.get("square")
    )
    number = _clean(address.get("house_number"))
    road_label = f"{road} {number}".strip() if road else ""

    admin_names = set()
    for field in _ADMIN_FIELDS:
        value = _clean(address.get(field))
        if value:
            admin_names.add(value)

    parts = [road_label] if road_label else []
    display = _clean(data.get("display_name"))
    if display:
        for piece in display.split(","):
            piece = piece.strip()
            if not piece or (piece.isdigit() and 4 <= len(piece) <= 6):
                continue
            if road and piece == road:
                continue
            if road and piece.startswith(road):
                suffix = piece[len(road) :].strip()
                if suffix and not number and any(ch.isdigit() for ch in suffix):
                    parts[0] = piece
                    continue
                if not suffix or piece.endswith(_STREET_LEVEL_SUFFIXES):
                    continue
            if piece.endswith(_STREET_LEVEL_SUFFIXES):
                continue
            if (
                piece in admin_names
                or piece.endswith(_PROVINCE_SUFFIXES)
                or piece.endswith(_CITY_SUFFIXES)
                or piece.endswith("国")
            ):
                if piece not in parts:
                    parts.append(piece)
    if len(parts) > (1 if road_label else 0):
        return _join_parts(parts)

    # Fallback when display_name is unavailable: keep road plus administrative levels.
    parts = [road_label] if road_label else []
    for field in _ADMIN_FIELDS:
        value = _clean(address.get(field))
        if value:
            parts.append(value)
    return _join_parts(parts)


def _nominatim_reverse(lat: float, lon: float, language: str) -> str:
    global _NOMINATIM_LAST
    params = urllib.parse.urlencode(
        {
            "format": "jsonv2",
            "lat": f"{lat:.6f}",
            "lon": f"{lon:.6f}",
            "zoom": "18",
            "addressdetails": "1",
            "accept-language": language,
        }
    )
    url = "https://nominatim.openstreetmap.org/reverse?" + params
    request = urllib.request.Request(
        url,
        headers={
            "User-Agent": "PhotoBound/1.0 (desktop photo framing app; bh8phg@qq.com)",
            "Accept-Language": language,
        },
    )
    with _NOMINATIM_LOCK:
        wait = 1.0 - (time.monotonic() - _NOMINATIM_LAST)
        if wait > 0:
            time.sleep(wait)
        try:
            with urllib.request.urlopen(request, timeout=8) as response:
                return _nominatim_label(json.load(response))
        except Exception:
            return ""
        finally:
            _NOMINATIM_LAST = time.monotonic()


def _transform_lat(x: float, y: float) -> float:
    ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * math.sqrt(abs(x))
    ret += (20.0 * math.sin(6.0 * x * math.pi) + 20.0 * math.sin(2.0 * x * math.pi)) * 2.0 / 3.0
    ret += (20.0 * math.sin(y * math.pi) + 40.0 * math.sin(y / 3.0 * math.pi)) * 2.0 / 3.0
    ret += (160.0 * math.sin(y / 12.0 * math.pi) + 320.0 * math.sin(y * math.pi / 30.0)) * 2.0 / 3.0
    return ret


def _transform_lon(x: float, y: float) -> float:
    ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * math.sqrt(abs(x))
    ret += (20.0 * math.sin(6.0 * x * math.pi) + 20.0 * math.sin(2.0 * x * math.pi)) * 2.0 / 3.0
    ret += (20.0 * math.sin(x * math.pi) + 40.0 * math.sin(x / 3.0 * math.pi)) * 2.0 / 3.0
    ret += (150.0 * math.sin(x / 12.0 * math.pi) + 300.0 * math.sin(x / 30.0 * math.pi)) * 2.0 / 3.0
    return ret


def _wgs84_to_gcj02(lat: float, lon: float) -> tuple[float, float]:
    """Convert EXIF WGS-84 coordinates to the GCJ-02 system used by Amap."""
    if lon < 72.004 or lon > 137.8347 or lat < 0.8293 or lat > 55.8271:
        return lat, lon
    dlat = _transform_lat(lon - 105.0, lat - 35.0)
    dlon = _transform_lon(lon - 105.0, lat - 35.0)
    radlat = lat / 180.0 * math.pi
    magic = math.sin(radlat)
    magic = 1 - 0.00669342162296594323 * magic * magic
    sqrtmagic = math.sqrt(magic)
    dlat = (dlat * 180.0) / ((6335552.717000426 / (magic * sqrtmagic)) * math.pi)
    dlon = (dlon * 180.0) / ((6378245.0 / sqrtmagic * math.cos(radlat)) * math.pi)
    return lat + dlat, lon + dlon


def _amap_reverse(lat: float, lon: float, key: str) -> str:
    gcj_lat, gcj_lon = _wgs84_to_gcj02(lat, lon)
    params = urllib.parse.urlencode(
        {
            "key": key,
            "location": f"{gcj_lon:.6f},{gcj_lat:.6f}",
            "extensions": "all",
            "output": "JSON",
        }
    )
    url = "https://restapi.amap.com/v3/geocode/regeo?" + params
    try:
        with urllib.request.urlopen(url, timeout=8) as response:
            data = json.load(response)
        if _clean(data.get("status")) != "1":
            return ""
        regeocode = data.get("regeocode") or {}
        component = regeocode.get("addressComponent") or {}

        parts = []
        street_number = component.get("streetNumber")
        if isinstance(street_number, dict):
            street = _clean(street_number.get("street"))
            number = _clean(street_number.get("number"))
            if street:
                parts.append(f"{street} {number}".strip())
        for field in ("district", "city", "province", "country"):
            value = component.get(field)
            if isinstance(value, str):
                parts.append(value)
        return _join_parts(parts)
    except Exception:
        return ""


def reverse_geocode(
    lat: float, lon: float, language: str = "zh-CN", amap_key: str = ""
) -> str:
    """Return a detailed human-readable address, or '' when unavailable."""
    amap_key = (amap_key or "").strip()
    coordinate = f"{lat:.6f},{lon:.6f}"
    cache = _load_cache()

    if amap_key:
        cache_key = f"amap:{coordinate}"
        if cache_key in cache:
            return cache[cache_key]
        label = _amap_reverse(lat, lon, amap_key)
        if label:
            cache[cache_key] = label
            _save_cache(cache)
            return label

    osm_key = f"osm:{coordinate}"
    if osm_key in cache:
        return cache[osm_key]
    label = _nominatim_reverse(lat, lon, language)
    if label:
        cache[osm_key] = label
        _save_cache(cache)
    return label
