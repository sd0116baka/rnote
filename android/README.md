# Rnote for Android — 0.2.3 平板版

基于上游 Rnote **0.15.0**（`ec11d95605e06278aa87888eab56f0232c1a9be4`）。
这一版首次提供 Android 平板应用。应用图标复用 iPad 版图标，并按 Android 自适应图标打包。

- 界面外壳：Kotlin + Jetpack Compose。
- 画布输入与绘制：自定义 `CanvasView`。
- 笔迹建模、笔迹分割与显示列表：复用上游 Rust `rnote-compose`，经 NDK 静态库与 JNI 调用。
- 文档模型与 `.rnote` 读写：Kotlin 实现，行为对齐 iPad 版。

## 外观

与 iPad 工作台/桌面版一致：Adwaita 浅色与深色配色、顶栏（居中标题与副标题）、标签栏、圆角 12dp/1dp 描边/阴影的浮动卡片、桌面调色板（描边/填充切换 + 9 色块）、分段式侧栏与行、页面阴影与边框。状态栏与导航栏使用透明背景并按深浅色切换图标。

符号图标直接复用上游 `crates/rnote-ui/data/icons/scalable/actions` 的 symbolic SVG（同一 GPL-3.0 仓库），由 Rust 核心解析成路径后按主题色绘制；上游没有的少数图标（标签总览、勾选等）保留手绘。

| 编辑器 | 工作区 | 设置 |
| --- | --- | --- |
| ![编辑器](docs/screenshots/editor.png) | ![工作区](docs/screenshots/workspace.png) | ![设置](docs/screenshots/settings.png) |

| 应用菜单 | 标签总览 | 深色主题 |
| --- | --- | --- |
| ![应用菜单](docs/screenshots/app-menu.png) | ![标签总览](docs/screenshots/tab-overview.png) | ![深色主题](docs/screenshots/dark.png) |

## 功能

- 新建、打开、保存 `.rnote` 文件，使用系统文件选择器（SAF）。
- 笔、标记笔、橡皮。橡皮有整笔删除（默认）和分割（Split strokes）两种模式，与桌面版一致；分割只去掉被覆盖的部分并保留其余笔迹。
- 橡皮有独立宽度，默认 12，范围 1–500，与桌面版 `EraserConfig` 一致。选中橡皮时在右侧面板调整。
- Shaper：13 种构造器（直线、箭头、矩形、椭圆、双焦点椭圆、网格、2D/3D 坐标系、象限、二次/三次贝塞尔、折线、多边形），带实时预览。折线与多边形用工具栏的 `Finish shape` 结束。
- Shaper 支持填充开关与填充色。
- 界面按桌面版（对齐 iPad 工作台）布局重建：顶栏左侧新建、标签总览、专注模式，中间标题，右侧保存、工作区、画布菜单、应用菜单；标签栏、画布；画布上叠加顶部取色器、右侧当前笔的参数面板、底部笔选择器（Brush / Shaper / Typewriter / Eraser / Selector / Tools 与撤销/重做）。
- Canvas 菜单：缩放、`Reset 100%`、`Page width`、`Fit content`、`Draw with touch`、`Snap positions`、笔音效、`Block pinch zoom`、`Respect borders`（粘贴保持在页面内）与清空文档。
- 专注模式：隐藏标签栏、侧栏与全部浮动面板，只保留画布；顶栏按钮再次点击退出。
- 左侧可折叠侧栏：Workspace（选择 SAF 文件夹，像桌面/Ipad 工作区一样列出子文件夹与 `.rnote` 文件，可进入子文件夹、返回上级，并保留最近文档）与 Settings（输入模式、橡皮、文档设置、笔音效、快捷键）。
- 指针导航与桌面一致：滚轮/触控板滚动平移画布，Shift+滚轮横向平移，Ctrl+滚轮缩放；鼠标中键拖动或按住空格拖动平移；按住 Ctrl 绘制形状时临时启用 1:1、水平、垂直约束。
- 硬件键盘快捷键，与桌面版一致：`Ctrl+Z` / `Ctrl+Shift+Z`、`Ctrl+S` / `Ctrl+O`、`Ctrl+T` / `Ctrl+W`、`Ctrl+C` / `Ctrl+X` / `Ctrl+V`、`Ctrl+B` / `Ctrl+I`、`Ctrl+1`–`Ctrl+6` 切换工具、`Ctrl+=` / `Ctrl+-` / `Ctrl+0`（100%）缩放、`Ctrl+A` 全选、`Ctrl+D` 复制选区、方向键微移选区（Shift 10 单位）、`Ctrl+Shift+P` 吸附、`Ctrl+Shift+O` 标签总览、`Ctrl+Tab` / `Ctrl+Shift+Tab` 切换标签、`F9` / `F10` 画布/应用菜单、`F11` 专注模式、数字键 `1`–`9` 选择调色板颜色、`Delete` 删除选区、`Esc` 取消。
- 多标签页：新建、切换、关闭标签；顶栏 `Tabs` 打开标签总览，以卡片网格显示各标签（活动标签高亮），可切换、关闭或新建。每个标签有独立文档、撤销历史与视图位置；关闭有改动的标签会先询问。
- Snap positions：形状起点与选择拖动可按页面网格、线条/点阵/等距图案吸附（与桌面 `snap_position` 规则一致），可在 Canvas 菜单与 Settings 开关。
- 笔音效：复用上游 Rnote 音频素材（brush 循环与 15 个 marker 样本），默认关闭；可在 Settings 或 Canvas 菜单开启并调音量；静音模式下不播放。素材许可见 [docs/SOUND_LICENSES.md](docs/SOUND_LICENSES.md)。
- XOPP 导入：读取 Xournal++ `.xopp`（gzip XML），按页纵向堆叠；pen 笔迹转为平滑笔刷、highlighter 进入高亮图层、文本转为文本对象、图片转为位图对象；导入到新标签页。
- SVG 导入：作为矢量图对象插入并保留原始数据。画布与 PDF 通过 Rust 核心把 SVG 转成矢量路径绘制：普通路径、线性/径向渐变（含焦点偏移）与内嵌图片的位置保持矢量/原位绘制；图案填充、滤镜/蒙版回退为 resvg 光栅化。SVG 导出内嵌原始矢量。
- PDF 导入：每一页渲染为位图对象，按桌面导入方式纵向排列。
- 位图对象（bitmapimage）显示、选择与导出；SVG 内嵌为 PNG，PDF 直接绘制。
- 文本工具：点击画布输入文本。支持字号、粗体、斜体、对齐；文本可被选择、移动、缩放、旋转、删除，并导出到 SVG 与 PDF。
- 选择工具：矩形、套索、逐个、相交路径四种模式。拖动选区移动，拖动角点缩放，拖动顶部手柄旋转；可删除、复制、粘贴。
- 导出 `.rnote`、SVG、PDF（矢量）与 PNG（位图）。SVG 含背景颜色与图案，可用 `Export SVG pages` 按页写入文件夹；PDF 含背景颜色与图案，连续纵向布局按页高拆分为多页；PNG 按页面范围以 2 倍像素渲染。导出对话框提供与桌面一致的 `Background`、`Pattern`、`Optimize for printing` 三个开关（默认均与桌面相同：背景与图案开、打印优化关）。
- 文档设置：布局（无限 / 固定尺寸 / 连续纵向 / 半无限）、背景颜色、图案（无 / 横线 / 网格 / 点阵 / 等距网格 / 等距点阵）、页面边框与页面尺寸。改动随文件保存。
- 形状笔迹在两种橡皮模式下都整笔删除；暂不支持的对象不会被误删。
- 撤销、重做，最多 99 步；平移、缩放和切换工具不写入历史。
- 旋转、分屏和窗口尺寸变化时保留当前文档、视图位置与撤销历史。
- 有未保存改动时按返回键先询问；确认后才离开应用。
- 应用进入后台时写入恢复副本。进程被系统回收后再次打开会恢复未保存内容，并标记为未保存。显式保存、打开或新建会删除该副本。
- 单指平移，双指捏合缩放，`Fit canvas` 回到适合视图。
- 默认输入模式与 iPad 版一致：**手指移动画布，手写笔使用当前工具绘制**。
- 右侧参数栏：笔宽预设 2 / 8 / 16，滑杆 0.1–32；8 个颜色色块。
- 无限画布与页面布局：页面边框、背景颜色、点阵或线纹背景。
- 打开官方 0.15 测试文件：414 个对象，410 个可绘制，4 个保留但不编辑。
- 打开旧版文件（0.5 至 0.15），读取时自动升级格式。
- 保存时同时写入 `android_title` 与 `ipad_title`；iPad 版可读取同一标题。
- 上游 `rnote-compose` 与 `resvg` 在 Android 侧以 Rust 静态库构建；SVG 光栅化不经过 Java 解析器。
- 保存保留 64 位整数原值（例如笔刷 seed），包括 0.5–0.14 旧文件升级后的值。上游 `rnote-cli` 能直接打开 Android 保存的文件。

暂不支持：矢量图原生编辑（仅显示/变换/删除）；文本的 ranged 属性未应用，命中测试与包围盒仍用估算值（渲染使用真实布局）。
XOPP 导入与桌面导入行为一致：`fill` 属性、PDF/pixmap 页面背景、xopp 图层结构不保留（上游 `from_xoppstroke` 解析但不使用 fill，`load_from_xopp_bytes` 只对 solid 背景设 pattern=none 并拍平图层）；不同页高按平均页高作为页面格式（上游同样用 `doc_height / pages`）。
文本排版使用 Rust 核心的 cosmic-text（与画布/PDF/SVG 共享基线、换行与字符簇位置）；通用字体族（sans-serif / serif / monospace）映射到系统字体族，避免回退字体造成的异常字距。命中测试、选择与导出边界使用设备上的真实布局测量（JVM 单元测试无原生核心时回退估算）。`ranged_text_attributes` 的字体样式、字重、文字颜色、下划线与删除线会应用到画布、PDF 与 SVG；区段字号（range font size）也会生效（混合字号排版为 LTR 近似，按词/CJK 字符换行；RTL 文本回退到整段字号）。
标签页只在内存中保留，进程被回收时仅恢复当前标签的未保存内容。
含图案填充或滤镜/蒙版的 SVG 在画布与 PDF 中回退为光栅化；普通路径、线性/径向渐变（含焦点）与内嵌图片按原位置绘制。粗笔（rough）与纹理（textured）笔刷没有完整渲染支持，显示为简化笔迹。

## 输入模式

在 **Settings → Input** 中切换：

- `Finger: Pan · Pencil: Draw`：默认。手指只移动画布，手写笔绘制。
- `Finger & Pencil: Draw`：手指与手写笔都绘制；双指平移画布。

模式跨重启保存。模拟器没有物理手写笔时，用第二项验证绘制。

## 构建

需要：

- JDK 17。
- Android SDK：platform 35、build-tools。
- Android NDK `28.2.13676358`（`local.properties` 或 `ANDROID_NDK_HOME` 指向 SDK 下的 NDK 目录）。
- Rust 工具链与 `aarch64-linux-android` target（`rustup target add aarch64-linux-android`）。

```sh
cd android
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew :app:assembleDebug
```

Gradle 任务 `buildRustCore` 调用 `scripts/build-core.sh`，自动交叉编译 Rust 静态库。
产物：`android/app/build/outputs/apk/debug/app-debug.apk`。

Debug 与 Release 使用同一 `applicationId`（`org.rnote.android`）。日常验证使用 Debug。

## 安装与启动

```sh
adb -s <serial> install -r android/app/build/outputs/apk/debug/app-debug.apk
adb -s <serial> shell am start -n org.rnote.android/.MainActivity
```

覆盖安装保持包名、签名与数据目录。不要为安装卸载应用。包内版本：`0.2.3`（versionCode 6），minSdk 26，targetSdk 35。

## 自动化接口（仅 Debug）

Debug 构建注册导出的广播接收器：

- 组件：`org.rnote.android/.automation.AutomationReceiver`
- action：`org.rnote.android.AUTOMATION`
- extra：`command`，值为一条 JSON 命令

它调用与界面相同的 `EditorState` 和 `CanvasView` 方法。Release 构建不包含该接收器。

```sh
adb -s <serial> shell 'am broadcast -n org.rnote.android/.automation.AutomationReceiver \
  -a org.rnote.android.AUTOMATION --es command "{\"type\":\"state\"}"'
```

JSON 要经过 adb 的两层 shell，内层双引号必须转义。命令执行后读取结果：

```sh
adb -s <serial> shell run-as org.rnote.android cat files/automation-state.json
```

同一结果写入 logcat，标签为 `RNOTE_AUTOMATION`。

| `type` | 其他字段 | 行为 |
| --- | --- | --- |
| `new` | — | 新建空文档 |
| `newTab` / `selectTab` / `closeTab` | `selectTab`/`closeTab` 需要 `index` | 标签页操作 |
| `stroke` | `points`: `[[x,y],...]`，可选 `pressure` | 追加一条世界坐标笔迹 |
| `erase` | `x`, `y`，可选 `tolerance` | 按当前橡皮模式擦除；省略 `tolerance` 时使用橡皮宽度的一半 |
| `undo` / `redo` | — | 撤销 / 重做 |
| `pan` | `dx`, `dy`（屏幕像素） | 平移视图 |
| `zoom` | `factor`，可选 `x`, `y` | 以指定屏幕点缩放 |
| `save` | `path` | 保存；路径须在应用 `files/` 或 `cache/` 内 |
| `open` | `path` | 打开；路径限制同上 |
| `state` | — | 只返回状态 |
| `tool` | `name`: `pen` / `marker` / `shaper` / `eraser` / `select` / `text` / `hand` | 切换工具 |
| `setInputMode` | `mode`: `finger_pan` / `finger_and_pencil` | 切换输入模式并保存 |
| `setEraserStyle` | `name`: `trash` / `split` | 切换橡皮模式 |
| `setEraserWidth` | `width`: 1–500 | 设置橡皮宽度 |
| `shape` | `kind`, `points`: `[[x,y],...]`, 可选 `finish` | 用上游构造器画一个形状；折线/多边形需要 `finish` |
| `setShapeKind` | `kind`: 13 种之一 | 选择构造器 |
| `setShapeFill` | `fill`: 布尔 | 开关填充 |
| `setFillColor` | `color`: ARGB 整数 | 设置填充色 |
| `setInkColor` | `color`: ARGB 整数 | 设置笔迹颜色 |
| `fit` | 无 | 适配内容到视图（等同画布菜单 Fit content） |
| `setDocument` | `layout`, `pattern`, `background`, `patternColor`, `showBorders`, `pageWidth`, `pageHeight`, `dpi` | 修改文档设置 |
| `export` | `format`: `svg` / `pdf`, `path`; 可选 `withBackground`, `withPattern`, `optimizePrinting` 覆盖导出选项 | 导出到应用目录内的文件 |
| `exportSvgPages` | `path` | 按页导出 SVG 到应用目录内的文件夹 |
| `importPdf` | `path` | 导入 PDF，逐页生成位图对象 |
| `importSvg` | `path` | 导入 SVG，生成矢量图对象 |
| `importXopp` | `path` | 导入 XOPP，写入新标签页 |
| `setPenSounds` | `enabled`, 可选 `volume`: 0–1 | 开关笔音效并保存 |
| `setCanvasOptions` | `blockPinchZoom`, `respectBorders`, `snapPositions`, `shapeConstraints` | 画布选项，和界面开关一样保存（`shapeConstraints` 对应按住 Ctrl） |
| `setExportOptions` | `withBackground`, `withPattern`, `optimizePrinting` | 导出选项，和导出对话框一样保存 |
| `text` | `text`, `x`, `y`, 可选 `size` | 创建文本对象 |
| `editText` | `text`, `x`, `y` | 修改位置处的文本 |
| `setTextStyle` | `size`, `bold`, `italic`, `alignment` | 设置文本样式 |
| `select` | `mode`: `rectangle` / `lasso` / `single` / `intersecting_path`, `points` | 按模式选中对象 |
| `setSelectorMode` | `mode` | 切换选择模式 |
| `moveSelection` | `dx`, `dy`（世界单位） | 平移选区 |
| `scaleSelection` | `factor` | 以选区中心缩放 |
| `rotateSelection` | `angle`（弧度） | 以选区中心旋转 |
| `deleteSelection` / `copySelection` / `pasteClipboard` / `clearSelection` | — | 选区与剪贴板操作 |
| `selectAll` | — | 选中所有可绘制对象 |
| `duplicateSelection` | — | 原地复制选区并选中副本 |
| `nudgeSelection` | `dx`, `dy` | 按文档单位移动选区 |

`new` 与 `open` 和界面按钮一样，会清理绘制缓存并重新适配视图。

结果字段：`ok`、`error`（失败时）、`title`、`elementCount`、`supportedCount`、`unsupportedCount`、`canUndo`、`canRedo`、`dirty`、`tool`、`inputMode`、`eraserStyle`、`eraserWidth`、`shapeKind`、`shapeFill`、`fillColor`、`inkColor`、`shapeInProgress`、`layout`、`pattern`、`showBorders`、`pageWidth`、`pageHeight`、`exportFormats`（rnote/svg/pdf/png）、`selectorMode`、`selectionCount`、`clipboardCount`、`textSize`、`penSounds`、`penSoundVolume`、`blockPinchZoom`、`respectBorders`、`snapPositions`、`shapeConstraints`、`exportWithBackground`、`exportWithPattern`、`exportOptimizePrinting`、`textBold`、`textItalic`、`textAlignment`、`tabCount`、`activeTab`、`tabTitles`、`zoom`、`documentRevision`、`nativeCoreAvailable`、`nativeCoreVersion`。

限制：应用必须在前台。进程被杀后，先执行 `am start` 再发命令；系统会阻止后台启动界面。打开较大的文件需要等待解析完成，再读取状态文件。

## 桌面互操作验证

上游 CLI 可以直接校验 Android 保存的文件：

```sh
# 一次性准备（需要 pango、gdk-pixbuf、librsvg）
brew install pango gdk-pixbuf librsvg
cargo build -p rnote-cli --release

./target/release/rnote-cli test <android-saved.rnote>
./target/release/rnote-cli export doc-pages --output-dir /tmp/out --export-format svg <android-saved.rnote>
```

## 测试

```sh
./gradlew :app:testDebugUnitTest            # 86 项 JVM 单元测试
./gradlew :app:assembleDebugAndroidTest     # 设备测试 APK
adb -s <serial> install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s <serial> shell am instrument -w org.rnote.android.test/androidx.test.runner.AndroidJUnitRunner  # 49 项
```

有真机同时连接时，不要直接运行 `connectedDebugAndroidTest`，它会安装到所有设备。本文档使用上面的 `am instrument` 方式指定模拟器。

## 模拟器与真机验证

模拟器验证结果见 [docs/VALIDATION.md](docs/VALIDATION.md)。

模拟器输入不等于真机手写笔验证。以下项目仍待真机测试：书写延迟、压感与倾斜手感、掌拒、悬停、第三方笔侧键。
