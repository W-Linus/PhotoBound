"""Background workers for preview geocoding and batch export."""

from __future__ import annotations

from dataclasses import replace
from pathlib import Path

from PyQt5.QtCore import QThread, pyqtSignal

from .config import AppConfig
from .exif_reader import PhotoMeta, read_source_exif, reverse_geocode
from .renderer import Renderer, load_photo


class GeocodeWorker(QThread):
    result = pyqtSignal(str, str)

    def __init__(
        self, path: str, lat: float, lon: float, amap_key: str = "", parent=None
    ):
        super().__init__(parent)
        self.path = path
        self.lat = lat
        self.lon = lon
        self.amap_key = amap_key

    def run(self) -> None:
        location = reverse_geocode(self.lat, self.lon, amap_key=self.amap_key)
        self.result.emit(self.path, location)


class ExportWorker(QThread):
    progress = pyqtSignal(int, int, str)
    finished_ok = pyqtSignal(list, list)
    failed = pyqtSignal(str)

    def __init__(self, items: list, cfg: AppConfig, parent=None):
        """items: list of (path, PhotoMeta) tuples."""
        super().__init__(parent)
        self.items = items
        self.cfg = cfg
        self._cancelled = False

    def cancel(self) -> None:
        self._cancelled = True

    def run(self) -> None:
        try:
            out_dir = Path(self.cfg.export_dir)
            out_dir.mkdir(parents=True, exist_ok=True)
            renderer = Renderer()
            written = []
            errors = []
            total = len(self.items)
            for index, (path, meta) in enumerate(self.items, start=1):
                if self._cancelled:
                    break
                meta = replace(meta)
                try:
                    if (
                        self.cfg.fields.get("location")
                        and self.cfg.location_mode == "address"
                        and meta.has_gps
                        and not meta.location
                    ):
                        meta.location = reverse_geocode(
                            meta.gps_lat, meta.gps_lon, amap_key=self.cfg.amap_key
                        )
                    photo = load_photo(path)
                    canvas = renderer.render(photo, meta, self.cfg)
                    stem = Path(path).stem
                    output = out_dir / f"{stem}_{self.cfg.template}.jpg"
                    exif = read_source_exif(path)
                    renderer.save_jpeg(canvas, str(output), self.cfg.quality, exif)
                    written.append(str(output))
                except Exception as exc:  # keep batch going on a single failure
                    errors.append(f"{Path(path).name}: {exc}")
                self.progress.emit(index, total, Path(path).name)
            self.finished_ok.emit(written, errors)
        except Exception as exc:
            self.failed.emit(str(exc))
