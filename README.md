# PhotoBound 1.0.3

![PhotoBound 图标](assets/app_icon.png)

PhotoBound 是一个 Windows 桌面与 Android 照片信息边框工具：读取照片 EXIF，把相机、镜头、曝光参数、拍摄时间、位置和版权信息排进画面边框，适合摄影作品归档与分享。Windows 与 Android 当前版本均为 `1.0.3`。

## 功能

- 拖放或批量添加照片，支持 JPG / JPEG / PNG / TIF / TIFF / WEBP / BMP。
- 实时预览边框效果，支持全分辨率导出和批量导出。
- 读取相机、镜头、焦距、光圈、快门、ISO、拍摄时间、GPS 等 EXIF。
- 焦距支持「物理焦距 / 物理 + 等效 135 / 仅等效 135」三种显示方式，默认物理焦距；等效值优先读 EXIF，缺失时按焦平面参数推算，仍无数据则回退物理焦距。
- 品牌按 Make/Model 自动匹配，也可在界面手动指定；理光与宾得、松下与 LUMIX 分开识别。
- 彩色徽标 / 简约字标两种 Logo 风格可切换，简约字标会在浅色和深色背景上自动反色。
- Logo 尺寸滑杆默认 85%，可在 70%–130% 间调节，彩色和简约风格同时生效并持久化。
- 基于 GitHub Releases 检查更新，启动自动检查可关闭，也可从「帮助 → 检查更新」手动触发。
- 可选显示拍摄位置，默认使用 OpenStreetMap，也可填写高德 Web 服务 Key 提高国内地址精度。
- 可选显示曝光补偿、测光模式、白平衡、曝光程序、海拔等进阶参数，默认关闭；Android 端另含闪光灯与色彩空间。
- 测光模式按品牌显示对应称呼，例如尼康「矩阵测光」、佳能「评价测光」、索尼/富士「多重测光」。
- 预览区顶部提供显眼的「查看 EXIF」入口，弹窗展示完整 EXIF、GPS、方向、软件、作者/版权与像素尺寸，并尽量读取 Nikon、Canon、Sony、Fujifilm、Pentax 等厂商 MakerNotes 快门次数。
- 导出时保留照片 EXIF，并将 Orientation 归一化为 1，避免竖图被二次旋转。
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

## 附加字段与排版

- 附加参数使用统一分隔写法，例如 `0EV · 矩阵测光 · 白平衡 手动 · 光圈优先 · 海拔 4680.5m`。
- 经典底栏、上下双栏、暗色版把附加参数放在曝光三要素正下方，形成「三要素一行 / 附加参数一行」。
- 模糊背景版把参数与附加信息压缩为三行，收紧行距与上下留白，底栏高度随内容自适应。
- 六种版式的 logo 都与信息块整体垂直居中；同一信息栏先保证各行完整显示，再按统一比例缩小字号，避免左右或行间字号跳变。
- 快门次数支持表与测光称呼映射见 [docs/EXIF-shutter-count.md](docs/EXIF-shutter-count.md)。

## 焦距显示

「显示字段 → 焦距显示」提供三种模式：

| 模式 | 示例 | 说明 |
| --- | --- | --- |
| 物理焦距 | `50mm` | 默认，沿用原有显示方式 |
| 物理 + 等效 135 | `50mm (75mm eq.)` | 同时显示实际焦距与 35mm 等效值 |
| 仅等效 135 | `75mm eq.` | 只显示 35mm 等效值 |

等效焦距优先读取 EXIF `FocalLengthIn35mmFilm`；没有该标签时，使用 `FocalPlaneXResolution`、`FocalPlaneYResolution`、`FocalPlaneResolutionUnit` 与照片像素尺寸推算传感器对角线及裁切系数。两种数据都取不到时保持物理焦距，不生成估算值。信息栏会按实际文字宽度自适应缩放字号，长机型名、长焦距或双焦距模式下都不会出现省略号或文字被裁切，6 种版式与导出成品保持一致。

## 字体与 Logo

内置字体：

- Barlow：常规、中等、半粗、粗体，主要用于参数和界面数字。
- Inter、Montserrat、Manrope：可变字体，可在界面切换。
- 中文回退：Windows 微软雅黑 / 黑体 / 宋体。

内置相机 / 无人机品牌：Nikon、Canon、Sony、Fujifilm、Leica、Panasonic、LUMIX、Ricoh、Pentax、Olympus / OM System、Hasselblad、DJI。

内置手机品牌：Apple、Samsung、Huawei、Honor、Xiaomi、OPPO、vivo、OnePlus、realme、Google、Motorola、Nothing、Nokia。

品牌识别规则：

- Make/Model 含 `PENTAX` 优先识别为宾得；含 `RICOH` 或 `GR` 系列识别为理光，尽管两家同属一家公司。
- `LUMIX` 标识或 `DMC-`、`DC-`、`GH`、`GX`、`LX`、`TZ`、`FZ`、`S1/S5` 等系列识别为 LUMIX；其他早期松下机型识别为 Panasonic。
- 手机品牌优先按 Make 判断，并兼容 `SM-`、`CPH`、`RMX`、`TA-` 等常见型号前缀。
- 自动识别不准时，可在「外观 → 品牌」中为当前照片手动指定；批量导出会分别使用每张照片的覆盖值。

Logo 风格：

- 彩色徽标：使用品牌官方彩色 logo；深色背景会自动加白色衬底。
- 简约字标：使用品牌官方 wordmark 本身，只显示品牌名，不拼接机型；渲染时转为单色，浅色背景自动用深色字、深色背景自动用白色字。
- 官方 logo / wordmark 来源与处理方式记录在 `assets/logos/SOURCES.txt`，未使用脚本绘制或占位图。
- 品牌无法匹配或没有对应 wordmark 时不显示 Logo，不再用字体拼凑替代。

Logo 商标归各品牌所有，仅用于照片信息识别。字体授权文件位于 `assets/fonts/`。

## 检查更新

- 启动时默认自动检查 `W-Linus/PhotoBound` 的最新 Release，可在「外观」中关闭。
- 手动入口：「帮助 → 检查更新」。
- 发现新版本时显示版本号、Release changelog，并提供「打开下载页」和「直接下载」。
- 直接下载会把 exe 保存到系统下载目录，文件名带版本号；完成后提示路径。
- 自动检查失败或已是最新时只在状态栏提示；手动检查失败时才显示一次轻量提示。

## EXIF 与作者信息

- 导出时直接复制源照片的 EXIF 数据，不修改相机、镜头、曝光、GPS、Artist、Copyright 等字段。
- 软件作者信息只用于软件界面展示，不写入照片或成品 EXIF。
- 边框上的「署名」和「版权」是照片画面配置，可在界面单独填写；留空时按原有逻辑回退。
- GPS 坐标按原始精度读取；地址默认解析为「道路/门牌 + 区县 + 市 + 省 + 国家」，不输出街道办、社区等冗余层级。

## Windows 安装与运行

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

## Windows 打包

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

## 安卓版

Android 版源码位于 [android/](android/)，与 Windows 版共用 6 种版式、品牌识别规则和官方 Logo 资源，当前版本 `1.0.3`（versionCode 9）。

- 系统要求：Android 8.0（API 26）及以上；compileSdk / targetSdk 35。
- 构建环境：JDK 17、Android SDK，项目自带 Gradle Wrapper 8.9。
- 构建命令：

```powershell
cd android
.\gradlew.bat assembleDebug
```

- Gradle 默认产物：`android\app\build\outputs\apk\debug\app-debug.apk`。
- Release 附件：`PhotoBound-1.0.3-debug.apk`，可从 GitHub Releases 下载。

1.0.3 安卓端与 Windows 同步：

- 按 EXIF Orientation 转正显示，导出时将 Orientation 归一化为 1，其余 EXIF 保留。
- 新增曝光补偿、测光模式、白平衡、曝光程序、海拔、闪光灯、色彩空间等可选字段。
- 新增「查看 EXIF」入口，并解析 Nikon、Canon、Sony、Fujifilm、Pentax 等厂商 MakerNotes 快门次数。
- 测光模式按厂商称呼显示，例如矩阵测光、评价测光、多重测光。
- 信息栏排版同步：附加参数放在三要素下方、模糊背景信息区压缩、logo 垂直居中、同栏统一缩放。
- 版本号 `1.0.3`，versionCode 9。

1.0.2 历史更新：

- 相册 / 文件双导入：Android 13 及以上使用系统 Photo Picker 多选，旧系统回退相册选择器；同时保留「浏览文件」SAF 文件入口。
- 预览固定：预览卡片位于参数滚动区域之外，滚动调整参数时保持可见。
- 预览性能：按长边 1100 像素采样解码，配合 LRU 位图缓存、输入防抖和任务标记，减少大图卡顿与过期结果覆盖。
- 逆地理编码：Photon 优先、Nominatim 备用；填写高德 Web 服务 Key 后优先走高德，失败自动回退。
- 导出入口：导出当前与批量导出全部位于预览下方，无需滚动到页面底部。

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
assets/                 字体、官方 Logo、应用图标
assets/logos/SOURCES.txt  品牌 Logo 来源与处理说明
android/                Android 版源码（Kotlin，Gradle 构建）
tools/make_icon.py      应用图标生成脚本
version_info.txt        Windows 版本资源
docs/EXIF-shutter-count.md 快门次数支持表、测光称呼与排版规则
BUILD.md                打包与重新构建说明
```

本仓库不包含用户照片、导出成品或 `style-reference.png`、`simple-logo-reference.png` 等素材；`PHG_*.jpg`、`exports/`、`展示/`、`dist/`、`build/`、`.venv/`、`__pycache__/` 以及 `android/app/build/`、`android/.gradle/`、`android/dist/` 等构建产物均已忽略。
