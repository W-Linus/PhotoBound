"""Main PyQt5 window for PhotoBound."""

from __future__ import annotations

import sys
import traceback
from dataclasses import replace
from pathlib import Path

from PIL import Image, ImageOps
from PyQt5.QtCore import QSize, QStandardPaths, Qt, QTimer, QUrl
from PyQt5.QtGui import QColor, QDesktopServices, QIcon, QImage, QPixmap
from PyQt5.QtWidgets import (
    QAction,
    QApplication,
    QCheckBox,
    QColorDialog,
    QComboBox,
    QFileDialog,
    QFormLayout,
    QGridLayout,
    QGroupBox,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QListWidgetItem,
    QMainWindow,
    QMessageBox,
    QProgressDialog,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QSlider,
    QSpinBox,
    QSplitter,
    QStyle,
    QVBoxLayout,
    QWidget,
)

from .. import APP_AUTHOR_EMAIL, APP_AUTHOR_NAME, __version__
from ..config import AppConfig, default_export_dir, load_config, save_config
from ..exif_reader import BRAND_LABELS, BRAND_OPTIONS, PhotoMeta, read_meta
from ..fonts import FAMILIES
from ..renderer import Renderer, TEMPLATES, load_photo
from ..resources import resource_path
from ..update_checker import GITHUB_REPO
from ..workers import ExportWorker, GeocodeWorker
from .exif_dialog import ExifDialog
from .update_dialog import DownloadWorker, UpdateCheckWorker, UpdateDialog


IMAGE_EXTENSIONS = {".jpg", ".jpeg", ".png", ".tif", ".tiff", ".webp", ".bmp"}

STYLE = """
QMainWindow, QWidget#central { background: #f3f4f6; }
QWidget { font-family: "Microsoft YaHei UI", "Segoe UI"; font-size: 9.5pt; }
QGroupBox {
    font-weight: 600;
    font-size: 10pt;
    border: 1px solid #e0e1e5;
    border-radius: 8px;
    margin-top: 16px;
    padding: 14px 10px 10px 10px;
    background: #ffffff;
}
QGroupBox::title {
    subcontrol-origin: margin;
    left: 10px;
    padding: 0 4px;
    color: #444;
}
QPushButton {
    padding: 6px 10px;
    border: 1px solid #d5d7dd;
    border-radius: 6px;
    background: #ffffff;
}
QPushButton:hover { background: #f1f2f5; }
QPushButton:pressed { background: #e8eaee; }
QPushButton#primary {
    background: #1f6feb;
    border-color: #1f6feb;
    color: white;
    font-weight: 600;
}
QPushButton#primary:hover { background: #1a5fca; }
QPushButton:disabled { color: #a0a0a0; background: #f0f0f0; }
QComboBox, QSpinBox, QLineEdit {
    padding: 6px 7px;
    border: 1px solid #d5d7dd;
    border-radius: 6px;
    background: #ffffff;
}
QComboBox::drop-down { border: none; width: 20px; }
QListWidget {
    background: #ffffff;
    border: 1px solid #e0e1e5;
    border-radius: 8px;
    padding: 4px;
}
QListWidget::item { padding: 4px; border-radius: 6px; }
QListWidget::item:selected { background: #e6f0ff; color: #111; }
QSlider::groove:horizontal { height: 5px; background: #dfe1e6; border-radius: 3px; }
QSlider::sub-page:horizontal { background: #1f6feb; border-radius: 3px; }
QSlider::handle:horizontal {
    width: 16px; margin: -6px 0; border-radius: 8px; background: #1f6feb;
}
QScrollArea { border: none; }
"""


class PhotoEntry:
    def __init__(self, path: str):
        self.path = path
        self.meta: PhotoMeta = read_meta(path)
        self.preview_photo = None
        self.geocode_started = False


class MainWindow(QMainWindow):
    def __init__(self):
        super().__init__()
        self.setWindowTitle(f"PhotoBound {__version__}")
        self.setMinimumSize(1150, 760)
        self.resize(1440, 900)
        self.setAcceptDrops(True)
        icon_path = resource_path("assets", "app_icon.png")
        if icon_path.exists():
            self.setWindowIcon(QIcon(str(icon_path)))

        self.cfg: AppConfig = load_config()
        if not self.cfg.export_dir:
            self.cfg.export_dir = str(default_export_dir())

        self.renderer = Renderer()
        self.entries: dict[str, PhotoEntry] = {}
        self.order: list[str] = []
        self.current: PhotoEntry | None = None
        self._updating_brand = False
        self._preview_pixmap: QPixmap | None = None
        self._geocode_workers: set[GeocodeWorker] = set()
        self._export_worker: ExportWorker | None = None
        self._progress: QProgressDialog | None = None
        self._update_check_worker: UpdateCheckWorker | None = None
        self._download_worker: DownloadWorker | None = None
        self._download_progress: QProgressDialog | None = None

        self._preview_timer = QTimer(self)
        self._preview_timer.setSingleShot(True)
        self._preview_timer.setInterval(160)
        self._preview_timer.timeout.connect(self._refresh_preview)

        self._save_timer = QTimer(self)
        self._save_timer.setSingleShot(True)
        self._save_timer.setInterval(500)
        self._save_timer.timeout.connect(lambda: save_config(self.cfg))

        self._build_ui()
        self._apply_config()
        self._connect_signals()
        self.statusBar().showMessage("就绪 · 添加照片开始制作")
        if self.cfg.auto_check_updates:
            QTimer.singleShot(1200, lambda: self._check_updates(manual=False))

    # ------------------------------------------------------------------
    # UI construction
    # ------------------------------------------------------------------
    def _build_ui(self) -> None:
        self.setStyleSheet(STYLE)
        central = QWidget()
        central.setObjectName("central")
        self.setCentralWidget(central)
        root = QVBoxLayout(central)
        root.setContentsMargins(10, 10, 10, 6)

        splitter = QSplitter(Qt.Horizontal)
        splitter.setChildrenCollapsible(False)
        root.addWidget(splitter)

        splitter.addWidget(self._build_left_panel())
        splitter.addWidget(self._build_preview_panel())
        splitter.addWidget(self._build_right_panel())
        splitter.setStretchFactor(0, 0)
        splitter.setStretchFactor(1, 1)
        splitter.setStretchFactor(2, 0)
        splitter.setSizes([250, 800, 390])

        self.author_status = QLabel(f"{APP_AUTHOR_NAME} · {APP_AUTHOR_EMAIL}")
        self.author_status.setStyleSheet("color: #808080; font-size: 9pt; padding-right: 6px;")
        self.statusBar().addPermanentWidget(self.author_status)

        help_menu = self.menuBar().addMenu("帮助")
        self.check_update_action = QAction("检查更新", self)
        self.about_action = QAction("关于 PhotoBound", self)
        help_menu.addAction(self.check_update_action)
        help_menu.addAction(self.about_action)

    def _build_left_panel(self) -> QWidget:
        panel = QWidget()
        layout = QVBoxLayout(panel)
        layout.setContentsMargins(0, 0, 8, 0)
        layout.setSpacing(8)

        header = QHBoxLayout()
        title = QLabel("照片")
        title.setStyleSheet("font-size: 12pt; font-weight: 600;")
        self.count_label = QLabel("0 张")
        self.count_label.setStyleSheet("color: #888;")
        header.addWidget(title)
        header.addStretch(1)
        header.addWidget(self.count_label)
        layout.addLayout(header)

        buttons = QHBoxLayout()
        self.add_btn = QPushButton("添加照片")
        self.add_btn.setObjectName("primary")
        self.remove_btn = QPushButton("移除")
        buttons.addWidget(self.add_btn, 2)
        buttons.addWidget(self.remove_btn, 1)
        layout.addLayout(buttons)

        self.photo_list = QListWidget()
        self.photo_list.setIconSize(QSize(104, 68))
        self.photo_list.setSpacing(2)
        self.photo_list.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.Expanding)
        layout.addWidget(self.photo_list, 1)

        self.clear_btn = QPushButton("清空列表")
        layout.addWidget(self.clear_btn)

        hint = QLabel("支持多选导入，也可把照片直接拖进窗口")
        hint.setWordWrap(True)
        hint.setStyleSheet("color: #8a8a8a; font-size: 9pt;")
        layout.addWidget(hint)
        return panel

    def _build_preview_panel(self) -> QWidget:
        panel = QWidget()
        layout = QVBoxLayout(panel)
        layout.setContentsMargins(8, 0, 8, 0)
        layout.setSpacing(6)

        header = QHBoxLayout()
        title_box = QVBoxLayout()
        title_box.setSpacing(2)
        self.file_label = QLabel("未选择照片")
        self.file_label.setStyleSheet("font-weight: 600; font-size: 11pt;")
        self.file_label.setSizePolicy(QSizePolicy.Ignored, QSizePolicy.Preferred)
        self.meta_label = QLabel("")
        self.meta_label.setStyleSheet("color: #777; font-size: 9pt;")
        title_box.addWidget(self.file_label)
        title_box.addWidget(self.meta_label)
        header.addLayout(title_box, 1)
        self.exif_btn = QPushButton("查看 EXIF")
        self.exif_btn.setIcon(self.style().standardIcon(QStyle.SP_MessageBoxInformation))
        self.exif_btn.setIconSize(QSize(18, 18))
        self.exif_btn.setMinimumHeight(38)
        self.exif_btn.setCursor(Qt.PointingHandCursor)
        self.exif_btn.setStyleSheet(
            """
            QPushButton {
                background: #2563eb;
                color: #ffffff;
                border: none;
                border-radius: 8px;
                padding: 8px 18px;
                font-weight: 600;
                font-size: 10.5pt;
            }
            QPushButton:hover { background: #1d4ed8; }
            QPushButton:pressed { background: #1e40af; }
            QPushButton:disabled { background: #c9ced6; color: #f5f6f8; }
            """
        )
        self.exif_btn.setEnabled(False)
        header.addWidget(self.exif_btn, 0, Qt.AlignVCenter)
        layout.addLayout(header)

        self.preview_scroll = QScrollArea()
        self.preview_scroll.setWidgetResizable(True)
        self.preview_scroll.setAlignment(Qt.AlignCenter)
        self.preview_scroll.setStyleSheet(
            "QScrollArea { background: #1d1e20; border: 1px solid #2c2d30; border-radius: 8px; }"
        )
        self.preview_label = QLabel("添加照片后在此预览\n支持单张或批量")
        self.preview_label.setAlignment(Qt.AlignCenter)
        self.preview_label.setStyleSheet(
            "background: #1d1e20; color: #8b8d92; font-size: 12pt; border: none;"
        )
        self.preview_label.setSizePolicy(QSizePolicy.Expanding, QSizePolicy.Expanding)
        self.preview_scroll.setWidget(self.preview_label)
        layout.addWidget(self.preview_scroll, 1)

        footer = QHBoxLayout()
        self.preview_info = QLabel("实时预览")
        self.preview_info.setStyleSheet("color: #8a8a8a; font-size: 9pt;")
        footer.addWidget(self.preview_info, 1)
        self.open_export_btn = QPushButton("打开输出文件夹")
        footer.addWidget(self.open_export_btn)
        layout.addLayout(footer)
        return panel

    def _build_right_panel(self) -> QWidget:
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFixedWidth(392)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarAlwaysOff)
        content = QWidget()
        layout = QVBoxLayout(content)
        layout.setContentsMargins(0, 0, 4, 4)
        layout.setSpacing(4)

        # style group
        style_group = QGroupBox("版式与字体")
        style_layout = QVBoxLayout(style_group)
        style_layout.setSpacing(6)
        self.template_combo = QComboBox()
        for tid, name, _ in TEMPLATES:
            self.template_combo.addItem(name, tid)
        style_layout.addWidget(self.template_combo)
        self.template_desc = QLabel("")
        self.template_desc.setWordWrap(True)
        self.template_desc.setStyleSheet("color: #777; font-size: 9pt;")
        style_layout.addWidget(self.template_desc)

        self.font_combo = QComboBox()
        for fid, label, desc in FAMILIES:
            self.font_combo.addItem(f"{label}  ·  {desc}", fid)
        style_layout.addWidget(self.font_combo)
        layout.addWidget(style_group)

        # appearance group
        appearance = QGroupBox("外观")
        form = QVBoxLayout(appearance)
        form.setSpacing(8)
        margin_row = QHBoxLayout()
        margin_row.addWidget(QLabel("边距"))
        self.margin_slider = QSlider(Qt.Horizontal)
        self.margin_slider.setRange(50, 200)
        self.margin_value = QLabel("100%")
        self.margin_value.setStyleSheet("color: #666; min-width: 40px;")
        self.margin_value.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
        margin_row.addWidget(self.margin_slider, 1)
        margin_row.addWidget(self.margin_value)
        form.addLayout(margin_row)

        bg_row = QHBoxLayout()
        bg_row.addWidget(QLabel("背景色"))
        self.bg_button = QPushButton("#FFFFFF")
        self.bg_button.setMinimumWidth(96)
        bg_row.addWidget(self.bg_button, 1)
        for color in ("#FFFFFF", "#FAF7F2", "#EFEFEF", "#141414"):
            swatch = QPushButton()
            swatch.setFixedSize(26, 24)
            swatch.setToolTip(color)
            swatch.setStyleSheet(
                f"background:{color}; border:1px solid #c9c9c9; border-radius:5px;"
            )
            swatch.clicked.connect(lambda _=False, c=color: self._set_background(c))
            bg_row.addWidget(swatch)
        form.addLayout(bg_row)

        self.logo_check = QCheckBox("显示品牌 Logo")
        form.addWidget(self.logo_check)

        logo_style_row = QHBoxLayout()
        logo_style_row.addWidget(QLabel("Logo 风格"))
        self.logo_style_combo = QComboBox()
        self.logo_style_combo.addItem("彩色徽标", "color")
        self.logo_style_combo.addItem("简约字标", "simple")
        logo_style_row.addWidget(self.logo_style_combo, 1)
        form.addLayout(logo_style_row)

        logo_size_row = QHBoxLayout()
        logo_size_row.addWidget(QLabel("Logo 尺寸"))
        self.logo_scale_slider = QSlider(Qt.Horizontal)
        self.logo_scale_slider.setRange(70, 130)
        self.logo_scale_value = QLabel("85%")
        self.logo_scale_value.setStyleSheet("color: #666; min-width: 42px;")
        self.logo_scale_value.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
        logo_size_row.addWidget(self.logo_scale_slider, 1)
        logo_size_row.addWidget(self.logo_scale_value)
        form.addLayout(logo_size_row)

        self.auto_update_check = QCheckBox("启动时自动检查更新")
        form.addWidget(self.auto_update_check)

        brand_row = QHBoxLayout()
        brand_row.addWidget(QLabel("品牌"))
        self.brand_combo = QComboBox()
        self.brand_combo.addItem("自动识别", "")
        for key, label in BRAND_OPTIONS:
            self.brand_combo.addItem(label, key)
        brand_row.addWidget(self.brand_combo, 1)
        form.addLayout(brand_row)
        self.brand_hint = QLabel("")
        self.brand_hint.setWordWrap(True)
        self.brand_hint.setStyleSheet("color: #8a8a8a; font-size: 9pt;")
        form.addWidget(self.brand_hint)
        layout.addWidget(appearance)

        # blurred background controls
        blur_group = QGroupBox("模糊背景参数")
        blur_layout = QVBoxLayout(blur_group)
        blur_layout.setSpacing(6)
        blur_row = QHBoxLayout()
        self.blur_label = QLabel("模糊量")
        blur_row.addWidget(self.blur_label)
        self.blur_slider = QSlider(Qt.Horizontal)
        self.blur_slider.setRange(0, 100)
        self.blur_value = QLabel("35%")
        self.blur_value.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
        self.blur_value.setStyleSheet("color: #666; min-width: 42px;")
        blur_row.addWidget(self.blur_slider, 1)
        blur_row.addWidget(self.blur_value)
        blur_layout.addLayout(blur_row)

        darken_row = QHBoxLayout()
        self.darken_label = QLabel("加暗量")
        darken_row.addWidget(self.darken_label)
        self.darken_slider = QSlider(Qt.Horizontal)
        self.darken_slider.setRange(0, 100)
        self.darken_value = QLabel("30%")
        self.darken_value.setAlignment(Qt.AlignRight | Qt.AlignVCenter)
        self.darken_value.setStyleSheet("color: #666; min-width: 42px;")
        darken_row.addWidget(self.darken_slider, 1)
        darken_row.addWidget(self.darken_value)
        blur_layout.addLayout(darken_row)

        self.blur_hint = QLabel("仅「模糊背景」版式生效，背景始终取自当前照片。")
        self.blur_hint.setWordWrap(True)
        self.blur_hint.setStyleSheet("color: #8a8a8a; font-size: 9pt;")
        blur_layout.addWidget(self.blur_hint)
        layout.addWidget(blur_group)

        # fields group
        fields_group = QGroupBox("显示字段")
        fields_layout = QVBoxLayout(fields_group)
        fields_layout.setSpacing(6)
        grid = QGridLayout()
        grid.setHorizontalSpacing(12)
        grid.setVerticalSpacing(6)
        self.field_checks: dict[str, QCheckBox] = {}
        field_defs = [
            ("lens", "镜头型号"),
            ("camera", "相机型号"),
            ("exposure", "曝光参数"),
            ("datetime", "拍摄时间"),
            ("location", "位置信息"),
            ("copyright", "版权信息"),
            ("exposure_compensation", "曝光补偿"),
            ("metering", "测光模式"),
            ("white_balance", "白平衡"),
            ("exposure_program", "曝光程序"),
            ("altitude", "海拔高度"),
        ]
        for index, (key, label) in enumerate(field_defs):
            box = QCheckBox(label)
            self.field_checks[key] = box
            grid.addWidget(box, index // 2, index % 2)
        fields_layout.addLayout(grid)

        focal_row = QHBoxLayout()
        focal_row.addWidget(QLabel("焦距显示"))
        self.focal_combo = QComboBox()
        self.focal_combo.addItem("物理焦距", "physical")
        self.focal_combo.addItem("物理 + 等效 135", "both")
        self.focal_combo.addItem("仅等效 135", "equivalent")
        focal_row.addWidget(self.focal_combo, 1)
        fields_layout.addLayout(focal_row)

        loc_row = QHBoxLayout()
        loc_row.addWidget(QLabel("位置显示"))
        self.location_combo = QComboBox()
        self.location_combo.addItem("经纬度坐标", "coords")
        self.location_combo.addItem("逆地理编码（联网）", "address")
        loc_row.addWidget(self.location_combo, 1)
        fields_layout.addLayout(loc_row)

        key_row = QHBoxLayout()
        key_row.addWidget(QLabel("高德 Key"))
        self.amap_key_edit = QLineEdit()
        self.amap_key_edit.setPlaceholderText("可选，填写后优先走高德")
        self.amap_key_edit.setClearButtonEnabled(True)
        key_row.addWidget(self.amap_key_edit, 1)
        fields_layout.addLayout(key_row)
        self.location_hint = QLabel(
            "默认用 OpenStreetMap 按原始 GPS 解析道路、街区等细节；填写高德开放平台「Web 服务」Key 后优先走高德，失败自动回退。"
        )
        self.location_hint.setWordWrap(True)
        self.location_hint.setStyleSheet("color: #8a8a8a; font-size: 9pt;")
        fields_layout.addWidget(self.location_hint)
        layout.addWidget(fields_group)

        # copyright group
        copyright_group = QGroupBox("版权信息")
        copyright_layout = QVBoxLayout(copyright_group)
        copyright_form = QFormLayout()
        copyright_form.setLabelAlignment(Qt.AlignLeft)
        copyright_form.setSpacing(6)
        self.artist_edit = QLineEdit()
        self.artist_edit.setPlaceholderText("留空则使用照片 EXIF 作者")
        self.copyright_edit = QLineEdit()
        self.copyright_edit.setPlaceholderText("留空则使用照片 EXIF 版权")
        copyright_form.addRow("作者 / 署名", self.artist_edit)
        copyright_form.addRow("版权内容", self.copyright_edit)
        copyright_layout.addLayout(copyright_form)
        copyright_hint = QLabel("开启「版权信息」字段后显示；留空时自动回退到 EXIF。")
        copyright_hint.setWordWrap(True)
        copyright_hint.setStyleSheet("color: #8a8a8a; font-size: 9pt;")
        copyright_layout.addWidget(copyright_hint)
        layout.addWidget(copyright_group)

        # export group
        export_group = QGroupBox("导出")
        export_layout = QVBoxLayout(export_group)
        export_layout.setSpacing(8)
        quality_row = QHBoxLayout()
        quality_row.addWidget(QLabel("JPEG 质量"))
        self.quality_spin = QSpinBox()
        self.quality_spin.setRange(70, 100)
        self.quality_spin.setSuffix("  %")
        quality_row.addWidget(self.quality_spin)
        quality_row.addStretch(1)
        self.quality_hint = QLabel("保持原分辨率 · 4:4:4")
        self.quality_hint.setStyleSheet("color: #8a8a8a; font-size: 9pt;")
        quality_row.addWidget(self.quality_hint)
        export_layout.addLayout(quality_row)

        dir_row = QHBoxLayout()
        self.export_dir_edit = QLineEdit()
        self.export_dir_edit.setReadOnly(True)
        self.browse_dir_btn = QPushButton("浏览…")
        dir_row.addWidget(self.export_dir_edit, 1)
        dir_row.addWidget(self.browse_dir_btn)
        export_layout.addLayout(dir_row)

        export_buttons = QHBoxLayout()
        self.export_current_btn = QPushButton("导出当前")
        self.export_current_btn.setObjectName("primary")
        self.export_batch_btn = QPushButton("批量导出全部")
        export_buttons.addWidget(self.export_current_btn, 1)
        export_buttons.addWidget(self.export_batch_btn, 1)
        export_layout.addLayout(export_buttons)
        layout.addWidget(export_group)

        save_row = QHBoxLayout()
        self.save_btn = QPushButton("保存设置")
        self.saved_label = QLabel("配置自动保存")
        self.saved_label.setStyleSheet("color: #999; font-size: 9pt;")
        save_row.addWidget(self.save_btn)
        save_row.addWidget(self.saved_label, 1)
        layout.addLayout(save_row)
        layout.addStretch(1)

        scroll.setWidget(content)
        return scroll

    # ------------------------------------------------------------------
    # config <-> UI
    # ------------------------------------------------------------------
    def _apply_config(self) -> None:
        cfg = self.cfg
        index = self.template_combo.findData(cfg.template)
        self.template_combo.setCurrentIndex(index if index >= 0 else 0)
        index = self.font_combo.findData(cfg.font)
        self.font_combo.setCurrentIndex(index if index >= 0 else 0)
        self.margin_slider.setValue(int(round(cfg.margin_scale * 100)))
        self.margin_value.setText(f"{self.margin_slider.value()}%")
        self.blur_slider.setValue(int(cfg.blur_amount))
        self.blur_value.setText(f"{self.blur_slider.value()}%")
        self.darken_slider.setValue(int(cfg.blur_darken))
        self.darken_value.setText(f"{self.darken_slider.value()}%")
        self.logo_check.setChecked(cfg.show_logo)
        index = self.logo_style_combo.findData(cfg.logo_style)
        self.logo_style_combo.setCurrentIndex(index if index >= 0 else 0)
        self.logo_scale_slider.setValue(int(round(cfg.logo_scale * 100)))
        self.logo_scale_value.setText(f"{self.logo_scale_slider.value()}%")
        self.auto_update_check.setChecked(cfg.auto_check_updates)
        for key, box in self.field_checks.items():
            box.setChecked(bool(cfg.fields.get(key, False)))
        index = self.focal_combo.findData(cfg.focal_display)
        self.focal_combo.setCurrentIndex(index if index >= 0 else 0)
        index = self.location_combo.findData(cfg.location_mode)
        self.location_combo.setCurrentIndex(index if index >= 0 else 0)
        self.amap_key_edit.setText(cfg.amap_key)
        self._geocode_key = cfg.amap_key
        self.artist_edit.setText(cfg.artist)
        self.copyright_edit.setText(cfg.copyright)
        self.quality_spin.setValue(int(cfg.quality))
        self.export_dir_edit.setText(cfg.export_dir)
        self._update_bg_button()
        self._update_template_desc()
        self._update_location_enabled()
        self._update_blur_controls()
        self._update_brand_controls()

    def _connect_signals(self) -> None:
        self.add_btn.clicked.connect(self._choose_photos)
        self.remove_btn.clicked.connect(self._remove_selected)
        self.clear_btn.clicked.connect(self._clear_photos)
        self.photo_list.currentItemChanged.connect(self._on_selection_changed)
        self.open_export_btn.clicked.connect(self._open_export_dir)
        self.exif_btn.clicked.connect(self._show_exif)

        self.template_combo.currentIndexChanged.connect(self._on_template_changed)
        self.font_combo.currentIndexChanged.connect(self._on_font_changed)
        self.margin_slider.valueChanged.connect(self._on_margin_changed)
        self.blur_slider.valueChanged.connect(self._on_blur_amount_changed)
        self.darken_slider.valueChanged.connect(self._on_darken_amount_changed)
        self.bg_button.clicked.connect(self._choose_background)
        self.logo_check.toggled.connect(self._on_logo_toggled)
        self.logo_style_combo.currentIndexChanged.connect(self._on_logo_style_changed)
        self.logo_scale_slider.valueChanged.connect(self._on_logo_scale_changed)
        self.auto_update_check.toggled.connect(self._on_auto_update_toggled)
        self.brand_combo.currentIndexChanged.connect(self._on_brand_changed)
        self.check_update_action.triggered.connect(lambda: self._check_updates(manual=True))
        self.about_action.triggered.connect(self._show_about)

        for key, box in self.field_checks.items():
            box.toggled.connect(lambda checked, k=key: self._on_field_toggled(k, checked))
        self.focal_combo.currentIndexChanged.connect(self._on_focal_display_changed)
        self.location_combo.currentIndexChanged.connect(self._on_location_mode_changed)
        self.amap_key_edit.textChanged.connect(self._on_amap_key_changed)
        self.amap_key_edit.editingFinished.connect(self._on_amap_key_committed)

        self.artist_edit.textChanged.connect(self._on_copyright_changed)
        self.copyright_edit.textChanged.connect(self._on_copyright_changed)
        self.quality_spin.valueChanged.connect(self._on_quality_changed)
        self.browse_dir_btn.clicked.connect(self._choose_export_dir)
        self.export_current_btn.clicked.connect(lambda: self._export(current_only=True))
        self.export_batch_btn.clicked.connect(lambda: self._export(current_only=False))
        self.save_btn.clicked.connect(self._save_now)

    # ------------------------------------------------------------------
    # photo list
    # ------------------------------------------------------------------
    def _choose_photos(self) -> None:
        files, _ = QFileDialog.getOpenFileNames(
            self,
            "选择照片",
            "",
            "图片 (*.jpg *.jpeg *.png *.tif *.tiff *.webp *.bmp)",
        )
        if files:
            self.add_paths(files)

    def add_paths(self, paths: list[str]) -> None:
        self.statusBar().showMessage("正在读取照片…")
        QApplication.processEvents()
        first_new = None
        added = 0
        for path in paths:
            suffix = Path(path).suffix.lower()
            if suffix not in IMAGE_EXTENSIONS:
                continue
            resolved = str(Path(path).resolve())
            if resolved in self.entries:
                continue
            try:
                entry = PhotoEntry(resolved)
            except Exception:
                continue
            self.entries[resolved] = entry
            self.order.append(resolved)
            item = QListWidgetItem(
                QIcon(self._make_thumbnail(resolved)), Path(resolved).name
            )
            item.setData(Qt.UserRole, resolved)
            summary = entry.meta.camera_display or "未读取到相机信息"
            item.setToolTip(f"{resolved}\n{summary}\n{entry.meta.lens_display}")
            self.photo_list.addItem(item)
            added += 1
            if first_new is None:
                first_new = item
        self.count_label.setText(f"{len(self.order)} 张")
        if first_new is not None and self.photo_list.currentItem() is None:
            self.photo_list.setCurrentItem(first_new)
        if added:
            self.statusBar().showMessage(f"已添加 {added} 张照片")
        else:
            self.statusBar().showMessage("没有新增照片")

    def _make_thumbnail(self, path: str) -> QPixmap:
        canvas = Image.new("RGB", (120, 78), (228, 229, 233))
        try:
            with Image.open(path) as image:
                try:
                    image.draft("RGB", (260, 260))
                except Exception:
                    pass
                image = ImageOps.exif_transpose(image).convert("RGB")
                image.thumbnail((112, 70), Image.LANCZOS)
                x = (canvas.width - image.width) // 2
                y = (canvas.height - image.height) // 2
                canvas.paste(image, (x, y))
        except Exception:
            pass
        return self._pil_to_pixmap(canvas)

    def _remove_selected(self) -> None:
        items = self.photo_list.selectedItems()
        if not items:
            return
        for item in items:
            path = item.data(Qt.UserRole)
            self.entries.pop(path, None)
            if path in self.order:
                self.order.remove(path)
            self.photo_list.takeItem(self.photo_list.row(item))
        self.count_label.setText(f"{len(self.order)} 张")
        if not self.order:
            self._clear_preview()
        self.statusBar().showMessage("已移除所选照片")

    def _clear_photos(self) -> None:
        self.photo_list.clear()
        self.entries.clear()
        self.order.clear()
        self.count_label.setText("0 张")
        self._clear_preview()
        self.statusBar().showMessage("列表已清空")

    def _on_selection_changed(self, current: QListWidgetItem, _previous) -> None:
        if current is None:
            self.current = None
            self._clear_preview()
            return
        path = current.data(Qt.UserRole)
        entry = self.entries.get(path)
        if entry is None:
            return
        self.current = entry
        self.file_label.setText(Path(path).name)
        self.file_label.setToolTip(path)
        meta = entry.meta
        bits = [f"{meta.display_width} × {meta.display_height}"]
        if meta.camera_display:
            bits.append(meta.camera_display)
        if meta.datetime:
            bits.append(meta.datetime)
        if not meta.make and not meta.model:
            bits.append("未检测到 EXIF")
        self.meta_label.setText("  ·  ".join(bits))
        self.exif_btn.setEnabled(True)
        self._update_brand_controls()
        self._refresh_preview()

    def _clear_preview(self) -> None:
        self.current = None
        self._preview_pixmap = None
        self.preview_label.clear()
        self.preview_label.setText("添加照片后在此预览\n支持单张或批量")
        self.file_label.setText("未选择照片")
        self.meta_label.setText("")
        self.preview_info.setText("实时预览")
        self.exif_btn.setEnabled(False)
        self._update_brand_controls()

    def _show_exif(self) -> None:
        if self.current is None:
            QMessageBox.information(self, "未选择照片", "请先在左侧选择一张照片。")
            return
        dialog = ExifDialog(self.current.path, self)
        dialog.exec_()

    # ------------------------------------------------------------------
    # preview
    # ------------------------------------------------------------------
    def _schedule_preview(self) -> None:
        self._preview_timer.start()

    def _refresh_preview(self) -> None:
        entry = self.current
        if entry is None:
            return
        try:
            if entry.preview_photo is None:
                entry.preview_photo = load_photo(entry.path, max_width=1400)
            self._maybe_geocode(entry)
            canvas = self.renderer.render(entry.preview_photo, entry.meta, self.cfg)
            self._preview_pixmap = self._pil_to_pixmap(canvas)
            self._update_preview_scaled()
            self.preview_info.setText(
                f"实时预览 · {canvas.width} × {canvas.height} · 输出保持原分辨率"
            )
        except Exception as exc:
            traceback.print_exc()
            self.preview_label.setPixmap(QPixmap())
            self.preview_label.setText(f"预览失败：{exc}")
            self.preview_info.setText("预览失败")

    def _update_preview_scaled(self) -> None:
        if self._preview_pixmap is None or self._preview_pixmap.isNull():
            return
        viewport = self.preview_scroll.viewport().size()
        width = max(120, viewport.width() - 24)
        height = max(120, viewport.height() - 24)
        if self._preview_pixmap.width() > width or self._preview_pixmap.height() > height:
            pixmap = self._preview_pixmap.scaled(
                width, height, Qt.KeepAspectRatio, Qt.SmoothTransformation
            )
        else:
            pixmap = self._preview_pixmap
        self.preview_label.setPixmap(pixmap)

    @staticmethod
    def _pil_to_pixmap(image: Image.Image) -> QPixmap:
        image = image.convert("RGB")
        data = image.tobytes("raw", "RGB")
        qimage = QImage(
            data, image.width, image.height, image.width * 3, QImage.Format_RGB888
        ).copy()
        return QPixmap.fromImage(qimage)

    def _maybe_geocode(self, entry: PhotoEntry) -> None:
        if (
            not self.cfg.fields.get("location")
            or self.cfg.location_mode != "address"
            or not entry.meta.has_gps
            or entry.meta.location
            or entry.geocode_started
        ):
            return
        entry.geocode_started = True
        worker = GeocodeWorker(
            entry.path, entry.meta.gps_lat, entry.meta.gps_lon, self.cfg.amap_key, self
        )
        worker.result.connect(self._on_geocoded)
        worker.finished.connect(lambda w=worker: self._geocode_workers.discard(w))
        self._geocode_workers.add(worker)
        self.statusBar().showMessage("正在解析拍摄地点…")
        worker.start()

    def _on_geocoded(self, path: str, location: str) -> None:
        entry = self.entries.get(path)
        if entry is None:
            return
        if location:
            entry.meta.location = location
            if self.current is entry:
                self._refresh_preview()
            self.statusBar().showMessage(f"已解析位置：{location}")
        else:
            entry.geocode_started = False
            if self.current is entry:
                self._refresh_preview()
            self.statusBar().showMessage("位置解析失败，已回退为经纬度显示")

    # ------------------------------------------------------------------
    # control handlers
    # ------------------------------------------------------------------
    def _on_template_changed(self) -> None:
        template = self.template_combo.currentData()
        old = self.cfg.template
        if template == "dark" and self.cfg.background.upper() in {
            "#FFFFFF",
            "#FAF7F2",
            "#EFEFEF",
            "#F5F5F5",
        }:
            self._set_background("#141414", preview=False)
        elif old == "dark" and template != "dark" and self.cfg.background.upper() == "#141414":
            self._set_background("#FFFFFF", preview=False)
        self.cfg.template = template
        self._update_template_desc()
        self._update_blur_controls()
        self._schedule_preview()
        self._schedule_save()

    def _on_font_changed(self) -> None:
        self.cfg.font = self.font_combo.currentData()
        self._schedule_preview()
        self._schedule_save()

    def _on_margin_changed(self, value: int) -> None:
        self.cfg.margin_scale = value / 100.0
        self.margin_value.setText(f"{value}%")
        self._schedule_preview()
        self._schedule_save()

    def _on_blur_amount_changed(self, value: int) -> None:
        self.cfg.blur_amount = value
        self.blur_value.setText(f"{value}%")
        self._schedule_preview()
        self._schedule_save()

    def _on_darken_amount_changed(self, value: int) -> None:
        self.cfg.blur_darken = value
        self.darken_value.setText(f"{value}%")
        self._schedule_preview()
        self._schedule_save()

    def _update_blur_controls(self) -> None:
        enabled = self.template_combo.currentData() == "blur"
        for widget in (
            self.blur_slider,
            self.darken_slider,
            self.blur_value,
            self.darken_value,
            self.blur_label,
            self.darken_label,
            self.blur_hint,
        ):
            widget.setEnabled(enabled)

    def _update_template_desc(self) -> None:
        template = self.template_combo.currentData()
        for tid, _, desc in TEMPLATES:
            if tid == template:
                self.template_desc.setText(desc)
                break

    def _choose_background(self) -> None:
        color = QColorDialog.getColor(QColor(self.cfg.background), self, "选择背景色")
        if color.isValid():
            self._set_background(color.name().upper())

    def _set_background(self, value: str, preview: bool = True) -> None:
        self.cfg.background = value.upper()
        self._update_bg_button()
        if preview:
            self._schedule_preview()
        self._schedule_save()

    def _update_bg_button(self) -> None:
        color = self.cfg.background
        rgb = QColor(color)
        luminance = (0.2126 * rgb.red() + 0.7152 * rgb.green() + 0.0722 * rgb.blue()) / 255.0
        text = "#111111" if luminance > 0.55 else "#FFFFFF"
        self.bg_button.setText(color)
        self.bg_button.setStyleSheet(
            f"background:{color}; color:{text}; border:1px solid #c0c1c6; "
            "border-radius:6px; padding:5px;"
        )

    def _on_logo_toggled(self, checked: bool) -> None:
        self.cfg.show_logo = checked
        self._schedule_preview()
        self._schedule_save()

    def _on_logo_style_changed(self) -> None:
        self.cfg.logo_style = self.logo_style_combo.currentData() or "color"
        self._schedule_preview()
        self._schedule_save()

    def _on_logo_scale_changed(self, value: int) -> None:
        self.cfg.logo_scale = value / 100.0
        self.logo_scale_value.setText(f"{value}%")
        self._schedule_preview()
        self._schedule_save()

    def _on_auto_update_toggled(self, checked: bool) -> None:
        self.cfg.auto_check_updates = checked
        self._schedule_save()

    def _on_brand_changed(self) -> None:
        if self._updating_brand or self.current is None:
            return
        self.current.meta.brand_override = self.brand_combo.currentData() or ""
        self._update_brand_hint()
        self._schedule_preview()

    def _update_brand_controls(self) -> None:
        entry = self.current
        self._updating_brand = True
        self.brand_combo.blockSignals(True)
        if entry is None:
            self.brand_combo.setCurrentIndex(0)
            self.brand_combo.setEnabled(False)
        else:
            self.brand_combo.setEnabled(True)
            override = entry.meta.brand_override
            index = self.brand_combo.findData(override) if override else 0
            self.brand_combo.setCurrentIndex(index if index >= 0 else 0)
        self.brand_combo.blockSignals(False)
        self._updating_brand = False
        self._update_brand_hint()

    def _update_brand_hint(self) -> None:
        entry = self.current
        if entry is None:
            self.brand_hint.setText("选择照片后可手动指定品牌。")
            return
        auto = entry.meta.auto_brand_label or "未识别"
        override = entry.meta.brand_override
        if override:
            label = BRAND_LABELS.get(override, override.upper())
            self.brand_hint.setText(f"手动指定：{label}（自动识别：{auto}）")
        else:
            self.brand_hint.setText(f"自动识别：{auto}")

    def _on_field_toggled(self, key: str, checked: bool) -> None:
        self.cfg.fields[key] = checked
        self._update_location_enabled()
        if key == "location" and checked and self.current:
            self._maybe_geocode(self.current)
        self._schedule_preview()
        self._schedule_save()

    def _on_focal_display_changed(self) -> None:
        self.cfg.focal_display = self.focal_combo.currentData() or "physical"
        self._schedule_preview()
        self._schedule_save()

    def _on_location_mode_changed(self) -> None:
        self.cfg.location_mode = self.location_combo.currentData()
        if self.current:
            self._maybe_geocode(self.current)
        self._schedule_preview()
        self._schedule_save()

    def _on_amap_key_changed(self) -> None:
        self.cfg.amap_key = self.amap_key_edit.text().strip()
        self._schedule_save()

    def _on_amap_key_committed(self) -> None:
        key = self.amap_key_edit.text().strip()
        self.cfg.amap_key = key
        if key == self._geocode_key:
            return
        self._geocode_key = key
        for entry in self.entries.values():
            entry.meta.location = ""
            entry.geocode_started = False
        if self.current:
            self._maybe_geocode(self.current)
            self._refresh_preview()
        self._schedule_save()

    def _update_location_enabled(self) -> None:
        self.location_combo.setEnabled(self.field_checks["location"].isChecked())

    def _on_copyright_changed(self) -> None:
        self.cfg.artist = self.artist_edit.text()
        self.cfg.copyright = self.copyright_edit.text()
        self._schedule_preview()
        self._schedule_save()

    def _on_quality_changed(self, value: int) -> None:
        self.cfg.quality = value
        self._schedule_save()

    def _choose_export_dir(self) -> None:
        directory = QFileDialog.getExistingDirectory(
            self, "选择导出目录", self.cfg.export_dir or str(Path.home())
        )
        if directory:
            self.cfg.export_dir = directory
            self.export_dir_edit.setText(directory)
            self._schedule_save()
            self.statusBar().showMessage(f"导出目录：{directory}")

    def _open_export_dir(self) -> None:
        directory = Path(self.cfg.export_dir)
        try:
            directory.mkdir(parents=True, exist_ok=True)
        except OSError as exc:
            QMessageBox.warning(self, "无法打开", str(exc))
            return
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(directory)))

    def _save_now(self) -> None:
        save_config(self.cfg)
        self.saved_label.setText("已保存")
        self.statusBar().showMessage("设置已保存到配置文件")
        QTimer.singleShot(
            1500, lambda: self.saved_label.setText("配置自动保存")
        )

    def _schedule_save(self) -> None:
        self._save_timer.start()

    # ------------------------------------------------------------------
    # update check
    # ------------------------------------------------------------------
    def _check_updates(self, manual: bool = True) -> None:
        if not manual and not self.cfg.auto_check_updates:
            return
        if self._update_check_worker is not None and self._update_check_worker.isRunning():
            self.statusBar().showMessage("正在检查更新…", 4000)
            return
        self._update_check_worker = UpdateCheckWorker(__version__, GITHUB_REPO, self)
        worker = self._update_check_worker
        worker.result.connect(lambda result: self._on_update_result(result, manual))
        worker.finished.connect(lambda: self._on_update_check_finished(worker))
        worker.start()
        self.statusBar().showMessage("正在检查更新…", 0)

    def _on_update_check_finished(self, worker: UpdateCheckWorker) -> None:
        if self._update_check_worker is worker:
            self._update_check_worker = None
        worker.deleteLater()

    def _on_update_result(self, result, manual: bool) -> None:
        if result.status == "update" and result.release is not None:
            self.statusBar().showMessage(f"发现新版本 {result.release.version}", 6000)
            self._show_update_dialog(result)
            return
        if result.status == "latest":
            message = f"当前已是最新版本 {result.current_version}"
            self.statusBar().showMessage(message, 5000)
            if manual:
                QMessageBox.information(self, "检查更新", message + "。")
            return
        message = "检查更新失败，请检查网络后重试"
        self.statusBar().showMessage(message, 6000)
        if manual:
            detail = result.error or "无法连接 GitHub Releases"
            QMessageBox.warning(
                self,
                "检查更新",
                f"{message}。\n\n{detail}",
            )

    def _show_update_dialog(self, result) -> None:
        dialog = UpdateDialog(result, self)
        dialog.open_page_requested.connect(self._open_url)
        dialog.download_requested.connect(
            lambda release: self._download_from_dialog(dialog, release)
        )
        dialog.exec_()

    def _download_from_dialog(self, dialog: UpdateDialog, release) -> None:
        dialog.accept()
        self._download_release(release)

    @staticmethod
    def _open_url(url: str) -> None:
        QDesktopServices.openUrl(QUrl(url))

    @staticmethod
    def _unique_download_path(path: Path) -> Path:
        if not path.exists():
            return path
        stem, suffix = path.stem, path.suffix
        for index in range(2, 1000):
            candidate = path.with_name(f"{stem} ({index}){suffix}")
            if not candidate.exists():
                return candidate
        return path

    def _download_release(self, release) -> None:
        if self._download_worker is not None and self._download_worker.isRunning():
            self.statusBar().showMessage("已有下载任务正在进行", 4000)
            return
        asset = release.exe_asset
        if asset is None:
            QMessageBox.information(
                self,
                "下载更新",
                "该 Release 没有提供 exe 附件，请使用「打开下载页」。",
            )
            return
        download_dir = QStandardPaths.writableLocation(QStandardPaths.DownloadLocation)
        target_dir = Path(download_dir) if download_dir else Path.home() / "Downloads"
        try:
            target_dir.mkdir(parents=True, exist_ok=True)
        except OSError:
            target_dir = Path.home()
        target = self._unique_download_path(
            target_dir / f"PhotoBound-{release.version}.exe"
        )
        progress = QProgressDialog(
            f"正在下载 PhotoBound {release.version}…", "取消", 0, 100, self
        )
        progress.setWindowTitle("下载更新")
        progress.setWindowModality(Qt.WindowModal)
        progress.setAutoClose(False)
        progress.setAutoReset(False)
        worker = DownloadWorker(asset.url, target, self)
        self._download_worker = worker
        self._download_progress = progress
        progress.canceled.connect(worker.cancel)
        worker.progress.connect(self._on_download_progress)
        worker.finished_ok.connect(self._on_download_done)
        worker.failed.connect(self._on_download_failed)
        worker.finished.connect(self._on_download_finished)
        progress.show()
        worker.start()

    def _on_download_progress(self, downloaded: int, total: int) -> None:
        if self._download_progress is None:
            return
        if total > 0:
            self._download_progress.setRange(0, 100)
            self._download_progress.setValue(min(100, int(downloaded * 100 / total)))
        else:
            self._download_progress.setRange(0, 0)

    def _on_download_done(self, path: str) -> None:
        if self._download_progress is not None:
            self._download_progress.close()
        self.statusBar().showMessage("更新下载完成", 6000)
        QMessageBox.information(
            self,
            "下载完成",
            f"新版本已下载到：\n{path}\n\n关闭当前 PhotoBound 后运行新文件即可。",
        )

    def _on_download_failed(self, error: str) -> None:
        if self._download_progress is not None:
            self._download_progress.close()
        if "取消" in error:
            self.statusBar().showMessage("已取消下载", 4000)
            return
        self.statusBar().showMessage("更新下载失败", 6000)
        QMessageBox.warning(self, "下载失败", f"未能下载更新：\n{error}")

    def _on_download_finished(self) -> None:
        worker = self._download_worker
        self._download_worker = None
        self._download_progress = None
        if worker is not None:
            worker.deleteLater()

    def _show_about(self) -> None:
        QMessageBox.about(
            self,
            "关于 PhotoBound",
            f"<b>PhotoBound {__version__}</b><br><br>"
            "为照片添加相机、镜头、参数和位置信息，并保留原始 EXIF。<br><br>"
            f"{APP_AUTHOR_NAME} · {APP_AUTHOR_EMAIL}<br>"
            f"GitHub: https://github.com/{GITHUB_REPO}",
        )

    # ------------------------------------------------------------------
    # export
    # ------------------------------------------------------------------
    def _export(self, current_only: bool) -> None:
        if self._export_worker is not None and self._export_worker.isRunning():
            QMessageBox.information(self, "请稍候", "当前已有导出任务正在进行。")
            return
        if current_only:
            if self.current is None:
                QMessageBox.warning(self, "未选择照片", "请先在左侧选择一张照片。")
                return
            items = [(self.current.path, replace(self.current.meta))]
        else:
            if not self.order:
                QMessageBox.warning(self, "列表为空", "请先添加照片。")
                return
            items = [
                (path, replace(self.entries[path].meta))
                for path in self.order
                if path in self.entries
            ]
        directory = Path(self.cfg.export_dir)
        try:
            directory.mkdir(parents=True, exist_ok=True)
        except OSError as exc:
            QMessageBox.warning(self, "无法创建输出目录", str(exc))
            return

        cfg_copy = AppConfig.from_dict(self.cfg.to_dict())
        self.save_btn.setEnabled(False)
        self.export_current_btn.setEnabled(False)
        self.export_batch_btn.setEnabled(False)

        worker = ExportWorker(items, cfg_copy, self)
        self._export_worker = worker
        progress = QProgressDialog("正在导出…", "取消", 0, len(items), self)
        progress.setWindowTitle("PhotoBound 导出")
        progress.setWindowModality(Qt.WindowModal)
        progress.setMinimumDuration(0)
        progress.setAutoClose(False)
        progress.setAutoReset(False)
        progress.canceled.connect(worker.cancel)
        self._progress = progress

        worker.progress.connect(self._on_export_progress)
        worker.finished_ok.connect(self._on_export_done)
        worker.failed.connect(self._on_export_failed)
        worker.finished.connect(self._on_export_thread_finished)
        worker.start()
        progress.show()

    def _on_export_progress(self, current: int, total: int, name: str) -> None:
        if self._progress is not None:
            self._progress.setMaximum(total)
            self._progress.setValue(current)
            self._progress.setLabelText(f"正在导出 {current}/{total}\n{name}")

    def _on_export_done(self, written: list, errors: list) -> None:
        # Defer UI teardown until after the worker's signal has been delivered,
        # so the progress dialog is not destroyed re-entrantly.
        QTimer.singleShot(0, lambda: self._finish_export(list(written), list(errors)))

    def _finish_export(self, written: list, errors: list) -> None:
        self._close_progress()
        self._restore_export_buttons()
        message = f"已导出 {len(written)} 张照片\n输出目录：{self.cfg.export_dir}"
        if errors:
            message += "\n\n以下照片导出失败：\n" + "\n".join(errors[:6])
        QMessageBox.information(self, "导出完成", message)
        self.statusBar().showMessage(f"导出完成：{len(written)} 张")

    def _on_export_failed(self, message: str) -> None:
        QTimer.singleShot(0, lambda: self._finish_export_error(message))

    def _finish_export_error(self, message: str) -> None:
        self._close_progress()
        self._restore_export_buttons()
        QMessageBox.critical(self, "导出失败", message)
        self.statusBar().showMessage("导出失败")

    def _close_progress(self) -> None:
        if self._progress is not None:
            dialog = self._progress
            self._progress = None
            dialog.close()
            dialog.deleteLater()

    def _on_export_thread_finished(self) -> None:
        self._restore_export_buttons()

    def _restore_export_buttons(self) -> None:
        self.save_btn.setEnabled(True)
        self.export_current_btn.setEnabled(True)
        self.export_batch_btn.setEnabled(True)

    # ------------------------------------------------------------------
    # window events
    # ------------------------------------------------------------------
    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        QTimer.singleShot(0, self._update_preview_scaled)

    def dragEnterEvent(self, event) -> None:
        if event.mimeData().hasUrls():
            event.acceptProposedAction()

    def dropEvent(self, event) -> None:
        paths = [url.toLocalFile() for url in event.mimeData().urls() if url.isLocalFile()]
        if paths:
            self.add_paths(paths)
            event.acceptProposedAction()

    def closeEvent(self, event) -> None:
        if self._export_worker is not None and self._export_worker.isRunning():
            reply = QMessageBox.question(
                self,
                "正在导出",
                "导出任务尚未完成，确定要退出吗？",
                QMessageBox.Yes | QMessageBox.No,
                QMessageBox.No,
            )
            if reply != QMessageBox.Yes:
                event.ignore()
                return
            self._export_worker.cancel()
            self._export_worker.wait(3000)
        if self._download_worker is not None and self._download_worker.isRunning():
            reply = QMessageBox.question(
                self,
                "正在下载更新",
                "更新文件尚未下载完成，确定要退出吗？",
                QMessageBox.Yes | QMessageBox.No,
                QMessageBox.No,
            )
            if reply != QMessageBox.Yes:
                event.ignore()
                return
            self._download_worker.cancel()
            self._download_worker.wait(5000)
        if self._update_check_worker is not None:
            self._update_check_worker.wait(6500)
        for worker in list(self._geocode_workers):
            worker.wait(1000)
        save_config(self.cfg)
        event.accept()


def main() -> int:
    if hasattr(Qt, "AA_EnableHighDpiScaling"):
        QApplication.setAttribute(Qt.AA_EnableHighDpiScaling, True)
    if hasattr(Qt, "AA_UseHighDpiPixmaps"):
        QApplication.setAttribute(Qt.AA_UseHighDpiPixmaps, True)
    app = QApplication(sys.argv)
    app.setApplicationName("PhotoBound")
    app.setApplicationVersion(__version__)
    app.setOrganizationName("PhotoBound")
    icon_path = resource_path("assets", "app_icon.png")
    if icon_path.exists():
        app.setWindowIcon(QIcon(str(icon_path)))
    window = MainWindow()
    window.show()
    return app.exec_()
