# PhotoBound 1.0.0

![PhotoBound 图标](assets/app_icon.png)

PhotoBound 是一个 Windows 桌面照片信息边框工具：读取照片 EXIF，把相机、镜头、曝光参数、拍摄时间、位置和版权信息排进画面边框，适合摄影作品归档与分享。

## 功能

- 拖放或批量添加照片，支持 JPG / JPEG / PNG / TIF / TIFF / WEBP / BMP。
- 实时预览边框效果，支持全分辨率导出和批量导出。
- 读取相机、镜头、焦距、光圈、快门、ISO、拍摄时间、GPS 等 EXIF。
- 可选显示拍摄位置，默认使用 OpenStreetMap，也可填写高德 Web 服务 Key 提高国内地址精度。
- 导出时原样保留照片 EXIF，不写入软件作者信息。
- 照片边框上的「署名 / 版权」为独立配置，只影响画面文字。
- 界面状态栏展示软件作者：`W_Linus BH8PHG · bh8phg@qq.com`。

## 6 种版式

| ID | 名称 | 特点 |
| --- | --- | --- |
| `classic` | 经典底栏 | 白色边框 + 底部双栏信息 |
| `top_bottom` | 上下双栏 | 顶部品牌栏 + 底部参数栏 |
| `thin` | 居中细边 | 细白边 + 底部紧凑参数 |
| `magazine` | 杂志留白 | 大留白 + 杂志式底部标题 |
| `dark` | 暗色版 | 深色底 + 圆角照片 + 高对比文字 |
| `blur` | 模糊背景 | 照片放大模糊铺底，模糊量和加暗量可调 |

## 字体与 Logo

内置字体：

- Barlow：常规、中等、半粗、粗体，主要用于参数和界面数字。
- Inter、Montserrat、Manrope：可变字体，可在界面切换。
- 中文回退：Windows 微软雅黑 / 黑体 / 宋体。

内置厂商 Logo：Apple、Canon、DJI、Fujifilm、Hasselblad、Leica、LUMIX、Nikon、OM System、Pentax、Sony。

Logo 会根据 EXIF 品牌自动匹配；Panasonic 使用 LUMIX Logo，无法匹配时不显示 Logo。字体授权文件位于 `assets/fonts/`。

## EXIF 与作者信息

- 导出时直接复制源照片的 EXIF 数据，不修改相机、镜头、曝光、GPS、Artist、Copyright 等字段。
- 软件作者信息只用于软件界面展示，不写入照片或成品 EXIF。
- 边框上的「署名」和「版权」是照片画面配置，可在界面单独填写；留空时按原有逻辑回退。
- GPS 坐标按原始精度读取；地址默认解析为「道路/门牌 + 区县 + 市 + 省 + 国家」，不输出街道办、社区等冗余层级。

## 安装与运行

推荐 Windows 10/11 + Python 3.12。

```powershell
python -m venv .venv --system-site-packages
.\.venv\Scripts\python -m pip install -r requirements.txt
.\.venv\Scripts\python main.py
```

也可以直接使用已打包的单文件程序：

```text
dist\PhotoBound.exe
```

## 打包

完整步骤见 [BUILD.md](BUILD.md)。简要命令：

```powershell
.\.venv\Scripts\python -m PyInstaller --noconfirm --clean --onefile --windowed `
  --name PhotoBound `
  --icon assets\app_icon.ico `
  --version-file version_info.txt `
  --add-data "assets;assets" `
  main.py
```

输出为 `dist\PhotoBound.exe`，已包含 Python 运行时、Qt5 插件、字体、Logo 和应用图标。图标生成脚本为 [tools/make_icon.py](tools/make_icon.py)。

## 配置与导出路径

开发运行：

- 配置：`config/config.json`
- 地址缓存：`config/geocode_cache.json`
- 默认导出：`exports/`

打包运行：

- 配置：`%APPDATA%\PhotoBound\config.json`
- 地址缓存：`%APPDATA%\PhotoBound\geocode_cache.json`
- 默认导出：exe 所在目录下的 `exports/`

可用环境变量 `PHOTOBOUND_CONFIG_DIR` 临时指定配置目录。

## 项目结构

```text
main.py                 程序入口
photobound/             界面、渲染、EXIF、地理编码与打包路径适配
assets/                 字体、Logo、应用图标
tools/make_icon.py      应用图标生成脚本
version_info.txt        Windows 版本资源
BUILD.md                打包与重新构建说明
```

本仓库不包含用户照片、导出成品或 `style-reference.png` 等素材；`PHG_*.jpg`、`exports/`、`dist/`、`build/`、`.venv/`、`__pycache__/` 均已忽略。
