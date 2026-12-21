"""Read-only EXIF details dialog."""

from __future__ import annotations

import html
from pathlib import Path

from PyQt5.QtCore import Qt
from PyQt5.QtWidgets import (
    QDialog,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QTextBrowser,
    QVBoxLayout,
)

from ..exif_reader import ORIENTATION_LABELS, read_exif_groups, read_meta


class ExifDialog(QDialog):
    def __init__(self, path: str, parent=None):
        super().__init__(parent)
        self.path = str(path)
        self.setWindowTitle(f"EXIF 信息 - {Path(self.path).name}")
        self.resize(820, 740)
        self.setMinimumSize(620, 480)
        self.setStyleSheet(
            """
            QDialog { background: #f5f6f8; }
            QLabel { color: #1f2328; }
            QTextBrowser {
                background: #ffffff;
                border: 1px solid #d8dbe0;
                border-radius: 8px;
                padding: 10px;
            }
            QPushButton {
                min-width: 88px;
                padding: 6px 16px;
                border: 1px solid #c9cdd4;
                border-radius: 6px;
                background: #ffffff;
                color: #1f2328;
            }
            QPushButton:hover { background: #eef2f7; }
            """
        )

        layout = QVBoxLayout(self)
        layout.setContentsMargins(14, 14, 14, 12)
        layout.setSpacing(8)

        self.header = QLabel(self._header_text())
        self.header.setStyleSheet("font-size: 12pt; font-weight: 600;")
        self.header.setWordWrap(True)
        layout.addWidget(self.header)

        self.browser = QTextBrowser()
        self.browser.setOpenExternalLinks(False)
        self.browser.setTextInteractionFlags(Qt.TextSelectableByMouse)
        self.browser.setHtml(self._build_html())
        layout.addWidget(self.browser, 1)

        buttons = QHBoxLayout()
        buttons.addStretch(1)
        self.close_btn = QPushButton("关闭")
        self.close_btn.setDefault(True)
        self.close_btn.clicked.connect(self.accept)
        buttons.addWidget(self.close_btn)
        layout.addLayout(buttons)

    def _header_text(self) -> str:
        meta = read_meta(self.path)
        bits = [Path(self.path).name]
        if meta.display_width and meta.display_height:
            bits.append(f"{meta.display_width} × {meta.display_height}")
        label = ORIENTATION_LABELS.get(meta.orientation, "未知")
        bits.append(f"方向 {meta.orientation}（{label}）")
        return "  ·  ".join(bits)

    def _build_html(self) -> str:
        groups = read_exif_groups(self.path)
        parts = [
            "<html><head><style>",
            "body { font-family: 'Microsoft YaHei', 'Segoe UI', sans-serif; color: #1f2328; }",
            "h2 { font-size: 11.5pt; margin: 18px 0 6px 0; padding-bottom: 4px;",
            "     border-bottom: 1px solid #e3e6ea; color: #1f2328; }",
            "table { width: 100%; border-collapse: collapse; }",
            "td { padding: 4px 6px; vertical-align: top; border-bottom: 1px solid #f0f1f3;",
            "     font-size: 10pt; line-height: 1.45; }",
            "td.key { width: 32%; color: #5b6270; }",
            "td.value { color: #111418; word-break: break-all; }",
            "</style></head><body>",
        ]
        for title, rows in groups:
            if not rows:
                continue
            parts.append(f"<h2>{html.escape(title)}</h2><table>")
            for key, value in rows:
                if not value:
                    continue
                parts.append(
                    "<tr><td class='key'>{}</td><td class='value'>{}</td></tr>".format(
                        html.escape(str(key)),
                        html.escape(str(value)).replace("\n", "<br>"),
                    )
                )
            parts.append("</table>")
        parts.append("</body></html>")
        return "".join(parts)
