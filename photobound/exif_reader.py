"""EXIF extraction and optional reverse geocoding."""

from __future__ import annotations

import json
import math
import re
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
    except (TypeError, ValueError):
        return None
    if math.isnan(number) or math.isinf(number):
        return None
    return number


def _read_gps(exif) -> tuple[Optional[float], Optional[float]]:
    try:
        gps = exif.get_ifd(0x8825)
    except Exception:
        return None, None
    if not gps:
        return None, None
    data = {GPSTAGS.get(k, k): v for k, v in gps.items()}
    try:
        lat_dms = data.get("GPSLatitude")
        lon_dms = data.get("GPSLongitude")
        if not lat_dms or not lon_dms:
            return None, None
        lat = _dms(lat_dms)
        lon = _dms(lon_dms)
        if _clean(data.get("GPSLatitudeRef")).upper() == "S":
            lat = -lat
        if _clean(data.get("GPSLongitudeRef")).upper() == "W":
            lon = -lon
        if abs(lat) > 90 or abs(lon) > 180:
            return None, None
        return lat, lon
    except Exception:
        return None, None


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
            lat, lon = _read_gps(exif)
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


def read_source_exif(source_path: str) -> Optional[bytes]:
    """Return the source EXIF payload unchanged, or None when unavailable."""
    try:
        with Image.open(source_path) as image:
            raw = image.info.get("exif")
            if raw:
                return raw
            exif = image.getexif()
            return exif.tobytes() if exif else None
    except Exception:
        return None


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
