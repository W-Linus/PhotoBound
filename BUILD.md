# PhotoBound 打包说明

当前版本：`1.0.1`

## 1. 准备项目内环境

不要往 Anaconda base 里安装打包工具。项目内使用 `.venv`，并继承系统已安装的 PyQt5 / Pillow：

```powershell
python -m venv .venv --system-site-packages
.\.venv\Scripts\python -m pip install pyinstaller
```

如果系统里没有运行依赖，再在 venv 内补装：

```powershell
.\.venv\Scripts\python -m pip install PyQt5 Pillow
```

## 2. 图标

图标源文件由 `tools/make_icon.py` 生成，输出：

- `assets/app_icon.png`（窗口图标）
- `assets/app_icon.ico`（16/32/48/256 多尺寸，exe 图标）

修改设计后重新生成：

```powershell
.\.venv\Scripts\python tools\make_icon.py
```

## 3. 打包

在项目根目录执行：

```powershell
.\.venv\Scripts\python -m PyInstaller --noconfirm --clean --onefile --windowed `
  --name PhotoBound `
  --icon assets\app_icon.ico `
  --version-file version_info.txt `
  --add-data "assets;assets" `
  main.py
```

输出：

```text
dist\PhotoBound.exe
```

`assets` 会一起打进单文件 exe；程序通过 `photobound/resources.py` 自动区分开发目录和 PyInstaller 的 `_MEIPASS` 解包目录，字体与厂商 logo 不会缺失。

## 4. 运行路径

- 配置文件：`%APPDATA%\PhotoBound\config.json`
- 地理编码缓存：`%APPDATA%\PhotoBound\geocode_cache.json`
- 默认导出目录：exe 所在目录下的 `exports`
- 可用环境变量 `PHOTOBOUND_CONFIG_DIR` 临时指定配置目录

## 5. 版本号与重新构建

发版时同时修改：

- `photobound/__init__.py` 中的 `__version__`
- `version_info.txt` 中的 `filevers` / `prodvers`

然后重新执行第 3 步。单文件 exe 首次启动需要解包，通常会比开发模式慢几秒。

## 6. 启动检查

```powershell
Start-Process .\dist\PhotoBound.exe
Get-Process PhotoBound
```

正常运行时进程应保持存活，窗口标题显示 `PhotoBound 1.0.1`。

## 7. 分发前检查

已在临时目录中仅保留 exe，清除 `PYTHONHOME`、`PYTHONPATH`、Conda 与 Qt 插件相关环境变量，并把 `PATH` 限制为 Windows 系统目录后启动验证：

- 界面正常打开，标题为 `PhotoBound 1.0.1`。
- 成功添加照片并导出 JPG，导出尺寸和 EXIF 均正确。
- 运行时加载模块中没有 Anaconda / conda 路径。
- 包内包含 `python312.dll`、`Qt5Core/Gui/Widgets`、`platforms/qwindows.dll`、`styles/qwindowsvistastyle.dll`、`imageformats/qjpeg.dll` 等运行时与插件。

更新检查使用标准库 `urllib` 请求 GitHub Releases API，不需要额外依赖；打包后可直接使用。无头测试：

```powershell
$env:QT_QPA_PLATFORM = "offscreen"
.\.venv\Scripts\python -m unittest discover -s tests -v
```

## 8. 发布 Release 时的编码

Windows PowerShell 5.1 使用 `powershell -File` 执行无 BOM 的 UTF-8 脚本时，会按系统 ANSI（中文环境为 GBK）读取源文件。脚本里的中文 here-string 会在发送 JSON 之前就变成乱码，即使请求体随后按 UTF-8 编码也无法恢复。

发布时不要把中文 changelog 直接内联在 PowerShell 脚本里。将正文写入 UTF-8 文件，例如 `release-notes/vX.Y.Z.md`，再通过 API 或 `gh release edit --notes-file` 提交：

```powershell
$env:GITHUB_TOKEN = "<token>"
.\.venv\Scripts\python tools\update_release_notes.py vX.Y.Z release-notes\vX.Y.Z.md
Remove-Item Env:\GITHUB_TOKEN
```

发布后必须用 API 取回 `body` 检查中文，并确认 `name`、`tag_name` 和附件列表正常。不要用 PowerShell 管道直接打印中文正文作为唯一验证，管道编码也可能造成误判。
