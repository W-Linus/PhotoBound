# EXIF 快门次数、测光称呼与排版说明

本文档适用于 PhotoBound Windows 与 Android `1.0.3`，两端共用。快门次数来自厂商私有 MakerNotes，不同机型、固件和文件类型可能缺失或含义不同；读不到时统一显示“该机型不支持或未提供”，不根据相邻字节猜测。

## 1. 快门次数支持表

| 品牌 | 机型范围 | 字段 | 标签 / 位置 | 来源与说明 | 验证状态 |
| --- | --- | --- | --- | --- | --- |
| Nikon | 大部分 DSLR / Z / Nikon 1 | 总快门数（含电子快门） | MakerNote `0x00A7`，int32u | ExifTool Nikon TagNames；部分机型无此标签 | 真实样本实测：Z 9、Z f、D850、D5、1 J5 |
| Nikon | 支持机械计数的机型 | 机械快门次数 | MakerNote `0x0037`，int32u | ExifTool Nikon TagNames `MechanicalShutterCount`；Z 9 样本为 0，表示没有机械动作或该字段不适用 | 真实样本实测：Z 9、Z f、D850 |
| Canon | EOS R5 / R6 | 总快门数（含电子 + 机械） | MakerNote `0x000D` CameraInfo 偏移 `0x0AF1` | ExifTool Canon `CameraInfoR6` | 构造样本文档实现 |
| Canon | EOS R6 Mark II / R8 / R50 | 总快门数 | CameraInfo 偏移 `0x0D29` | ExifTool Canon `CameraInfoR6m2` | 构造样本文档实现 |
| Canon | EOS RP | 总快门数 | CameraInfo 偏移 `0x0960`（固件 ≥ 1.6.0）或 `0x095C`（1.0.1） | ExifTool Canon `CameraInfoRP`；实现会依次尝试两个偏移 | 构造样本文档实现 |
| Canon | EOS R7 / R10 | 总快门数 | CameraInfo 偏移 `0x0C93` | ExifTool Canon `CameraInfoR7` | 构造样本文档实现 |
| Canon | EOS R100 | 总快门数 | CameraInfo 偏移 `0x0ACF` | ExifTool Canon `CameraInfoR100` | 构造样本文档实现 |
| Canon | EOS R3 | 总快门数 | CameraInfo 偏移 `0x0FA9` | ExifTool Canon `CameraInfoR3` | 构造样本文档实现 |
| Canon | PowerShot G5 X Mark II | 总快门数 | CameraInfo 偏移 `0x0293`（JPEG）或 `0x0A95`（CR3） | ExifTool Canon `CameraInfoG5XII`；桌面端当前只处理可解码的 JPEG | 构造样本文档实现 |
| Canon | EOS-1D Mark III / 1Ds Mark III | 总快门数 | CameraInfo 偏移 `0x0176`，读取后 +1 | ExifTool Canon `CameraInfo1DmkIII`，`ValueConv => '$val + 1'` | 真实样本实测：1D Mark III、1Ds Mark III |
| Canon | EOS R1 / R5 Mark II / R6 Mark III / R50 V / 40D / 50D / 60D / 70D / 80D / 5D 系列 / 7D 等 | 无可用字段 | — | ExifTool 对应 CameraInfo 表未定义 `ShutterCount` | 真实样本验证 40D、80D 无字段 |
| Sony | ILCE-3000/3500/5000/5100/6000、ILCE-7/7M2/7R/7S/QX1、ILCA-68/77M2、NEX / SLT 系列 | 总曝光次数 | MakerNote `0x9050`（Tag9050a）偏移 `0x32`，int32u | ExifTool Sony `Tag9050a`，读取后 `& 0x00FFFFFF`；部分机型 16 位回绕 | 真实样本实测：ILCE-6000 |
| Sony | ILCE-6100/6300/6400/6500/6600/7C/7M3/7RM2/7RM3/7RM4/7SM2/9/9M2、ILCA-99M2、ZV-E10 | 总曝光次数 | MakerNote `0x9050`（Tag9050b）偏移 `0x3A`，int32u | ExifTool Sony `Tag9050b`；静音拍摄时可能不增加 | 真实样本实测：ILCE-7M3、ILCE-9M2、ILCA-99M2 |
| Sony | ILCE-1 / 7M4 / 7RM5 / 7SM3、ILME-FX3 | 总曝光次数 | MakerNote `0x9050`（Tag9050c）偏移 `0x3A`，int32u | ExifTool Sony `Tag9050c` | 真实样本实测：ILCE-1、ILCE-7M4、ILCE-7RM5 |
| Sony | ILCE-6700/7CM2/7CR、ILME-FX2、ZV-E1/E10M2、ILCE-1M2/7RM6（需区块前 5 字节为 0） | 机械快门次数 | MakerNote `0x9050`（Tag9050d）偏移 `0x0A`，int32u | ExifTool Sony `Tag9050d`；该表只统计机械快门 | 构造样本文档实现 |
| Fujifilm | 大部分 X / GFX 机型 | 拍摄张数（ImageCount，近似总快门） | MakerNote `0x1438`，int16u，读取后 `& 0x7FFF` | ExifTool FujiFilm TagNames；固件升级可能重置，不等同机械快门 | 真实样本实测：X-T5、X-T4、X-H2、X100V |
| Pentax | K 系列、645 系列等 | 机械快门动作次数 | MakerNote `0x005D`，4 字节加密；密钥来自 Date `0x0006` 与 Time `0x0007` | ExifTool Pentax `ShutterCount`，解密公式见下文；不含实时取景/视频，可能被维修重置 | 真实样本实测：K-5、K-3、645Z |
| Panasonic / LUMIX | 全部 | 无 | — | ExifTool Panasonic TagNames 未定义快门次数字段 | 真实样本验证无字段 |
| Olympus / OM System | 全部 | 无 | — | ExifTool Olympus TagNames 未定义快门次数字段 | 真实样本验证无字段 |
| Ricoh | GR / Caplio 等 | 无 | — | ExifTool Ricoh TagNames 未定义快门次数字段 | 真实样本验证无字段 |
| Leica | 全部 | 无 | — | Leica MakerNotes 在 ExifTool 中复用 Panasonic 标签表，其中没有 `ShutterCount` / `ImageCount` / `ActuationCount` | 真实样本验证无字段 |
| Hasselblad | 全部 | 无 | — | ExifTool Hasselblad TagNames 未定义快门次数字段 | 真实样本验证无字段 |

说明：

- “总快门数”表示厂商提供的累计曝光/快门动作计数，可能包含电子快门；只有 Nikon 与 Sony Tag9050d 明确区分出机械快门字段。
- Fujifilm 的 `ImageCount` 是拍摄张数，不是严格的机械快门次数；文档与界面均按“拍摄张数（ImageCount）”显示。
- Pentax `ShutterCount` 更接近机械快门动作次数，但不包含实时取景和视频拍摄。

## 2. 快门次数解析细节

### Nikon

- MakerNote 以 `Nikon\0\x02` 开头，TIFF 头位于偏移 10，IFD 偏移相对于该 TIFF 头。
- `0x00A7`：总快门数（int32u）。
- `0x0037`：机械快门次数（int32u），仅部分机型提供。

### Canon

- MakerNote 是裸 IFD，无文件头；字节序与主 EXIF 一致。
- MakerNote `0x000D` 为 CameraInfo 数据块，块内按机型使用固定偏移读取 int32u。
- CameraInfo 值偏移相对于主 TIFF 头，而非 MakerNote 起点；实现中先用主 TIFF 的 Exif IFD 定位 MakerNote 的绝对偏移，再换算到 MakerNote 内部。
- 1D Mark III / 1Ds Mark III 的原始值需要 +1。

### Sony

- 现代机型 MakerNote 以 `SONY DSC ` 开头，IFD 位于偏移 12；值偏移相对于主 TIFF 头。
- `0x9050` 数据块按机型选择 Tag9050a/b/c/d 子表，读取后统一 `& 0x00FFFFFF`。
- 9050a/b/c 是总曝光次数；9050d 是机械快门次数。
- 9050d 对 ILCE-1M2/7RM6 还要求区块前 5 字节为 0，否则不解析。

### Fujifilm

- MakerNote 以 `FUJIFILM` 开头，偏移 8 处为 4 字节小端 IFD 指针。
- `0x1438` 为 int16u，最高位可能是标志位，读取后 `& 0x7FFF`。

### Pentax

- AOC 结构：`AOC\0` + 字节序标记，IFD 位于偏移 6。
- PENTAX 结构：`PENTAX \0` + 字节序标记，IFD 位于偏移 10。
- 解密公式（大端无符号 32 位）：

```text
shutter = enc32 ^ date32 ^ (0xFFFFFFFF - time32)
```

其中 `date32` 来自 `0x0006` 的 4 字节，`time32` 来自 `0x0007` 的 3 字节并在末尾补 `0x00`。

### 数值校验

统一拒绝 `0xFFFF`、`0xFFFFFFFF` 和超过 20,000,000 的值；机械快门允许 0（例如 Nikon Z 9 样本），总快门要求大于 0。无法通过校验时不显示数字。

## 3. 测光模式厂商称呼

EXIF `MeteringMode` 标准值：1 平均、2 中央重点、3 点测光、4 多点、5 图案/评价、6 局部、255 其他。边框与“查看 EXIF”按品牌使用下表称呼。

| EXIF 值 | Nikon | Canon | Sony | Fujifilm | Panasonic / LUMIX | Olympus / OM | Pentax / Ricoh | Leica | Hasselblad | 通用 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 平均测光 | 平均测光 | 整个屏幕平均测光 | 平均测光 | 平均测光 | 平均测光 | 平均测光 | 平均测光 | 平均测光 | 平均 |
| 2 | 中央重点测光 | 中央重点平均测光 | 中心测光 | 中央重点测光 | 中央重点测光 | 中央重点测光 | 中央重点测光 | 中央重点测光 | 中央重点测光 | 中央重点 |
| 3 | 点测光 | 点测光 | 点测光 | 点测光 | 点测光 | 点测光 | 点测光 | 点测光 | 点测光 | 点测光 |
| 4 | 多点测光 | 多区测光 | 多点测光 | 多点测光 | 多点测光 | 多点测光 | 多点测光 | 多点测光 | 多点测光 | 多点 |
| 5 | 矩阵测光 | 评价测光 | 多重测光 | 多重测光 | 多区测光 | 数码 ESP 测光 | 多区测光 | 多区测光 | 评价测光 | 图案 / 评价 |
| 6 | 局部测光 | 局部测光 | 局部测光 | 局部测光 | 局部测光 | 局部测光 | 局部测光 | 局部测光 | 局部测光 | 局部 |
| 255 | 其他 | 其他 | 其他 | 其他 | 其他 | 其他 | 其他 | 其他 | 其他 | 其他 |

## 4. 数据来源

- [ExifTool Nikon TagNames](https://exiftool.org/TagNames/Nikon.html)
- [ExifTool Canon TagNames](https://exiftool.org/TagNames/Canon.html)
- [ExifTool Sony TagNames](https://exiftool.org/TagNames/Sony.html)
- [ExifTool FujiFilm TagNames](https://exiftool.org/TagNames/FujiFilm.html)
- [ExifTool Pentax TagNames](https://exiftool.org/TagNames/Pentax.html)
- [ExifTool Panasonic TagNames](https://exiftool.org/TagNames/Panasonic.html)
- [ExifTool Olympus TagNames](https://exiftool.org/TagNames/Olympus.html)
- [ExifTool Ricoh TagNames](https://exiftool.org/TagNames/Ricoh.html)
- [ExifTool Hasselblad TagNames](https://exiftool.org/TagNames/Hasselblad.html)
- [ExifTool 源码 Nikon.pm](https://github.com/exiftool/exiftool/blob/master/lib/Image/ExifTool/Nikon.pm)
- [ExifTool 源码 Canon.pm](https://github.com/exiftool/exiftool/blob/master/lib/Image/ExifTool/Canon.pm)
- [ExifTool 源码 Sony.pm](https://github.com/exiftool/exiftool/blob/master/lib/Image/ExifTool/Sony.pm)
- [ExifTool 源码 Pentax.pm](https://github.com/exiftool/exiftool/blob/master/lib/Image/ExifTool/Pentax.pm)
- [Exiv2 MakerNote 结构表](https://exiv2.org/makernote.html)
- [ExifTool 样本图片库](https://exiftool.org/sample_images.html)

## 5. EXIF 查看、附加字段与排版

### EXIF 查看

- Windows 与 Android 均在预览区顶部提供显眼的「查看 EXIF」入口，未选择照片时禁用。
- 弹窗展示基础信息、曝光参数、位置信息、作者与版权、MakerNotes 快门次数以及全部 EXIF 标签。
- MakerNotes 分组会显示总快门数、机械快门次数、来源标签和说明；无可用字段时如实标注。

### 附加字段

- Windows 与 Android 共用：曝光补偿、测光模式、白平衡、曝光程序、海拔。
- Android 端另含：闪光灯、色彩空间。
- 附加参数统一使用 ` · ` 分隔，例如 `0EV · 矩阵测光 · 白平衡 手动 · 光圈优先 · 海拔 4680.5m`。

### 排版规则

- 经典底栏、上下双栏、暗色版：附加参数放在曝光三要素正下方，形成「三要素一行 / 附加参数一行」。
- 模糊背景版：参数与附加信息压缩为三行，收紧行距和上下留白，底栏高度随内容自适应。
- 六种版式的 logo 均与信息块整体垂直居中，不贴底、不与文字重叠。
- 同一信息栏内先保证各行完整显示，再按统一比例缩小字号，避免左右两栏或行间字号跳变。
- 长内容只缩字号、不截断；照片本身不压缩，画布尺寸随信息栏高度合理变化。
