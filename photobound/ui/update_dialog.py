"""Update dialogs and background workers."""

from __future__ import annotations

import os
from pathlib import Path

import urllib.request

from PyQt5.QtCore import QThread, pyqtSignal
from PyQt5.QtWidgets import (
    QDialog,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QTextBrowser,
    QVBoxLayout,
)

from .. import __version__
from ..update_checker import UpdateResult, check_for_update


class UpdateCheckWorker(QThread):
    result = pyqtSignal(object)

    def __init__(self, current_version: str, repo: str, parent=None):
        super().__init__(parent)
        self.current_version = current_version
        self.repo = repo

    def run(self) -> None:
        self.result.emit(check_for_update(self.current_version, self.repo))


class DownloadWorker(QThread):
    progress = pyqtSignal(int, int)
    finished_ok = pyqtSignal(str)
    failed = pyqtSignal(str)

    def __init__(self, url: str, target: Path, parent=None):
        super().__init__(parent)
        self.url = url
        self.target = target
        self._cancelled = False
        self._part = target.with_name(target.name + ".part")

    def cancel(self) -> None:
        self._cancelled = True

    def run(self) -> None:
        try:
            request = urllib.request.Request(
                self.url,
                headers={"User-Agent": f"PhotoBound/{__version__}"},
            )
            with urllib.request.urlopen(request, timeout=30) as response:
                total = int(response.headers.get("Content-Length") or 0)
                downloaded = 0
                self.target.parent.mkdir(parents=True, exist_ok=True)
                with self._part.open("wb") as handle:
                    while True:
                        if self._cancelled:
                            raise RuntimeError("下载已取消")
                        chunk = response.read(128 * 1024)
                        if not chunk:
                            break
                        handle.write(chunk)
                        downloaded += len(chunk)
                        self.progress.emit(downloaded, total)
            os.replace(self._part, self.target)
            self.finished_ok.emit(str(self.target))
        except Exception as exc:
            try:
                if self._part.exists():
                    self._part.unlink()
            except OSError:
                pass
            self.failed.emit(str(exc))


class UpdateDialog(QDialog):
    open_page_requested = pyqtSignal(str)
    download_requested = pyqtSignal(object)

    def __init__(self, result: UpdateResult, parent=None):
        super().__init__(parent)
        release = result.release
        self.release = release
        self.setWindowTitle("发现新版本")
        self.setMinimumSize(580, 420)
        self.resize(640, 500)
        self.setStyleSheet(
            """
            QDialog { background: #f3f4f6; }
            QLabel { color: #222; }
            QTextBrowser {
                color: #222; background: #fafafa; border: 1px solid #dedfe3;
                border-radius: 7px; padding: 8px;
            }
            QPushButton {
                color: #222; padding: 6px 12px; border: 1px solid #d5d7dd;
                border-radius: 6px; background: #ffffff;
            }
            QPushButton:hover { background: #f1f2f5; }
            QPushButton#primary {
                color: #ffffff; background: #1f6feb; border-color: #1f6feb;
            }
            """
        )

        layout = QVBoxLayout(self)
        layout.setContentsMargins(18, 16, 18, 14)
        layout.setSpacing(10)

        title = QLabel(f"PhotoBound {release.version if release else ''}")
        title.setStyleSheet("font-size: 16pt; font-weight: 600;")
        layout.addWidget(title)

        current = QLabel(f"当前版本 {result.current_version}  →  新版本 {release.version if release else ''}")
        current.setStyleSheet("color: #666;")
        layout.addWidget(current)

        body = QTextBrowser()
        body.setOpenExternalLinks(True)
        body.setStyleSheet(
            "QTextBrowser { background:#fafafa; border:1px solid #dedfe3; "
            "border-radius:7px; padding:8px; }"
        )
        text = release.body if release else ""
        if hasattr(body, "setMarkdown"):
            body.setMarkdown(text or "该版本没有填写更新说明。")
        else:
            body.setPlainText(text or "该版本没有填写更新说明。")
        layout.addWidget(body, 1)

        asset = release.exe_asset if release else None
        if asset:
            size_mb = asset.size / (1024 * 1024) if asset.size else 0
            size_text = f" · {size_mb:.1f} MB" if size_mb else ""
            note = QLabel(f"可下载文件：{asset.name}{size_text}")
        else:
            note = QLabel("该 Release 没有提供 exe 附件，请打开下载页。")
        note.setWordWrap(True)
        note.setStyleSheet("color: #777; font-size: 9pt;")
        layout.addWidget(note)

        buttons = QHBoxLayout()
        later = QPushButton("稍后")
        later.clicked.connect(self.reject)
        page = QPushButton("打开下载页")
        page.clicked.connect(self._open_page)
        download = QPushButton("直接下载")
        download.setObjectName("primary")
        download.setEnabled(asset is not None)
        download.clicked.connect(self._download)
        buttons.addWidget(later)
        buttons.addStretch(1)
        buttons.addWidget(page)
        buttons.addWidget(download)
        layout.addLayout(buttons)

        self._page_button = page
        self._download_button = download

    def _open_page(self) -> None:
        if self.release:
            self.open_page_requested.emit(self.release.html_url)

    def _download(self) -> None:
        if self.release and self.release.exe_asset:
            self.download_requested.emit(self.release)
