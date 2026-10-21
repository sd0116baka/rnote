# Android 验证记录 — 0.2.3

日期：2026-10-19。验证范围：Debug 构建、Android 平板模拟器。
本记录区分模拟器结果与真机结果。模拟器输入不等于真机手写笔验证。

验证期间模拟器出现 2 次系统服务无响应。重启模拟器并关闭窗口动画后，完整设备测试一次通过（约 55 秒）。

桌面互操作验证使用上游 `rnote-cli`（`cargo build -p rnote-cli --release`，需要 pango / gdk-pixbuf / librsvg）。

## 环境

| 项目 | 值 |
| --- | --- |
| 主机 | macOS 27.0，arm64 |
| JDK | 17（Homebrew openjdk@17） |
| Rust / Cargo | 1.99.0 |
| Android NDK | 28.2.13676358 |
| Gradle / AGP / Kotlin | 8.11.1 / 8.7.3 / 2.0.21 |
| Compose BOM | 2024.12.01 |
| compileSdk / minSdk / targetSdk | 35 / 26 / 35 |
| 模拟器 AVD | `rnote_tablet_api361`（Pixel Tablet） |
| 系统 | Android 16（API 36），arm64-v8a，2560×1600，320 dpi，4 GB RAM |
| adb serial | `emulator-5556` (reassigned to `emulator-5554` after restart) |

验证 APK：

- 路径：`/Users/saki/Desktop/daily/rnote-ipad/android/app/build/outputs/apk/debug/app-debug.apk`
- 大小：31,719,343 字节
- SHA-256：`5fd3c92f9cf19a2c2877321fd257d91b4452a64f53c5e745b299d79fd74d3dd0`
- 应用 ID：`org.rnote.android`，versionName 0.2.3，versionCode 6

## 构建与 JVM 测试

```sh
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

- `BUILD SUCCESSFUL`。
- JVM 单元测试 92 项，0 失败：文档默认值、添加/撤销/重做、编码解码往返、保存后重载可编辑、未知对象保留、版本拒绝、官方 fixture 读取与往返、0.15 之前笔迹路径升级、双平台标题键；编辑状态历史、橡皮单检查点、橡皮不删除保留对象、视图状态记录与重置、恢复副本写入/恢复/丢弃、流式保存/打开、分割橡皮几何与状态、Shaper 状态与样式、文档设置与保存、SVG 导出（路径、颜色、变换、背景与等距图案）、64 位整数保存保真；选择几何（矩形/套索/相交路径/单个/点在多边形）、文本解析/排版/变换、键盘快捷键映射、位图对象解析与图层顺序、旧格式升级与大整数保真、矢量图解析与内嵌导出、吸附规则、打印优化的颜色规则、Camera 与 InputPolicy。

## 设备测试

```sh
adb -s emulator-5556 install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s emulator-5556 shell am instrument -w org.rnote.android.test/androidx.test.runner.AndroidJUnitRunner
```

结果：47 项全部通过（`OK (47 tests)`）。

- `NativeCoreTest`（10 项）：JNI 库加载、版本、三种建模模式、笔迹显示列表、颜色、200 次分配/释放无崩溃；13 种 Shaper 构造器的预览与结束条件；多边形等待 Return 事件；变换平移笔迹与缩放形状时保留 64 位整数；SVG 光栅化、尺寸读取、矢量路径转换（渐变回退）与文本布局。
- `EditorBehaviorTest`（48 项）：合成 `TOOL_TYPE_STYLUS` 事件绘制并撤销/重做；手写笔橡皮删除并撤销；默认模式手指平移不修改文档与历史；手指绘制模式下手指绘制；双指捏合只改变缩放；橡皮与撤销；保存/重载后继续编辑；自动化与界面共用状态；输入模式跨 Activity 重建保存；Activity 重建后文档与历史保留；视图位置跨重建保留；自动化 `new` / `open` 与界面一样适配视图；有未保存改动时返回键不结束 Activity；进入后台后未保存内容可恢复；分割橡皮切断笔迹并支持一次撤销；橡皮模式与宽度跨重建保留；Shaper 一次构造一次撤销；多边形需要 `finish` 才提交；文档设置写入状态与文件；SVG/PDF 导出文件有效；悬停显示工具光标；选区移动/缩放/旋转/复制/粘贴/删除；文本创建/编辑/导出与橡皮忽略文本；标签页文档互相独立；快捷键动作执行正确；PDF 导入生成位图对象并可导出；SVG 导入生成矢量图对象并可导出；笔音效开关与音量跨重建保留；工作区文件夹设置可保存；连续布局导出多页 PDF；阻止双指缩放与粘贴遵守页面边界；矢量图导出为无位图的矢量 PDF；多页 SVG 按页写文件；文本导出为带字符簇位置的 `<tspan>`；XOPP 导入生成新标签页；PDF 导出含背景图案；导出选项控制背景/图案/打印优化；文本命中/选择使用真实布局宽度；区段文本属性应用到导出；SVG 渐变在 PDF 中保持矢量；内嵌图片与区段字号可用；`.rnote` 与 PNG 导出有效；快捷键扩展与选区命令；指针导航、形状约束、内联文本与自定义颜色。

## 端到端验证

| 步骤 | 方法 | 结果 |
| --- | --- | --- |
| 覆盖安装、启动 | `adb install -r`、`am start` | 启动成功；版本 0.2.3（6）；无崩溃日志 |
| 新建文档 | `new` 自动化命令 | `elementCount=0`，历史为空 |
| 手指绘制 | Finger & Pencil 模式下 `input swipe` | 0 → 1；再次滑动 → 2 |
| 默认模式平移 | `Finger: Pan` 下 `input swipe` | 对象数与文档修订号不变；屏幕同一点的世界坐标改变 |
| 双指缩放 | 合成双指 `MotionEvent`（设备测试） | 缩放增大；对象数与历史不变 |
| 手指橡皮 | Finger & Pencil 模式下选中橡皮并 `input swipe` | 1 → 0 |
| 界面撤销/重做 | 点击底部 `Undo`、`Redo` | 2 → 1 → 2；`canRedo` 状态同步变化 |
| 保存 `.rnote` | 点击 `Save`，系统选择器保存 | `Downloads/Untitled.rnote` 写入 1211 字节；焦点返回应用 |
| 打开 `.rnote` | `New` 后点击 `Open`，选择该文件 | 恢复 1 个对象；历史为空；视图自动适合内容 |
| 输入模式持久化 | `Settings` 切换为默认模式，强制停止后重启 | 重启后仍为 `FINGER_PAN_PENCIL_DRAW` |
| 旋转保留文档 | 画 1 笔后旋转模拟器为竖屏（1600×2560） | 对象数与历史不变；旋转回横屏后仍为 1 个对象 |
| 旋转保留视图 | 缩放到 5.78 后旋转为竖屏 | 旋转前后 `zoom` 都是 5.78 |
| 视图设备测试 | `viewSurvivesConfigurationChange` | 平移并缩放后重建 Activity，`cameraDescription()` 完全一致 |
| 自动化视图一致 | 设备测试 `automationNewAndOpenFitTheViewLikeTheUi` | 自动化 `new` / `open` 与界面一样重新适配视图 |
| 后台恢复 | 画 1 笔后按 HOME，`am kill` 杀进程，再启动 | 启动前存在 `files/autosave.rnote`；重启后恢复 1 个对象、`dirty=true`、无历史 |
| 恢复副本清理 | 恢复后执行显式保存，再列出 `files/` | `autosave.rnote` 被删除；`dirty=false` |
| 恢复设备测试 | `unsavedWorkIsRecoveredAfterTheAppStops` | 停止前台后重新启动，未保存内容恢复 |
| 应用图标 | 检查 APK 资源与 `aapt dump badging` | 含自适应图标 XML 与 432 px 前景图；图形位于 72 dp 安全区内；各密度指向 `ic_launcher.xml` |
| 分割橡皮（自动化） | 长笔迹上设 `split`、宽度 30，在世界坐标擦除 | 对象数 1 → 2；一次撤销回到 1 |
| 分割橡皮（触摸） | 手指在笔迹中部竖划 | 对象数 1 → 2；截图在 x 1179–1224 出现 45 px 空隙，两侧笔迹保留 |
| 橡皮设置界面 | 选中橡皮，检查右侧面板与 Settings | 面板显示 `Eraser width`；对话框显示 `Input` 与 `Eraser`（`Trash strokes` / `Split strokes`） |
| 橡皮模式持久化 | 设备测试 `eraserStyleAndWidthSurviveRecreation` | 重建后仍为 `split_colliding_strokes`、宽度 30 |
| Shaper 矩形 | 选 Shaper 与 Rect，手指从 (500,400) 拖到 (1200,900) | 提交 1 个对象；截图四条边在行 399/900 与列 499/1201 |
| Shaper 折线 | 画一笔后点击 `Finish shape` | 构造中显示按钮；点击后提交，对象数 2 → 3 |
| 桌面打开（重存 fixture） | `rnote-cli test /tmp/roundtrip2.rnote` | 通过 |
| 桌面导出对比 | `rnote-cli export doc-pages --format svg` 原始 fixture 与 Android 重存文件 | 两份 SVG 完全一致：4,446,208 与 114,764 字节 |
| 桌面打开（新建文件） | Android 新建形状与笔迹后 `rnote-cli test` | 通过 |
| 64 位整数保真 | 单元测试与 fixture 重存 | `seed 12126857806287394736` 原样保留，不再变成 `1.21e+19` |
| 文档设置 | `setDocument` 改为固定尺寸、无图案、黑色背景、显示边框 | 状态为 `fixed_size` / `none` / `showBorders=true`；截图画布区域主色为纯黑 |
| 文档设置保存 | 单元测试 `documentConfigChangesSurviveASave` | 布局、图案、边框与页面尺寸在保存后仍保留 |
| 导出（自动化） | 矩形 + 笔迹后导出 SVG 与 PDF | SVG：2 个 path、viewBox `-50 -50 894 1223`；PDF：`%PDF-`、1 页、MediaBox 670×917 pt |
| 导出（界面） | 顶部 `Export` → `SVG` / `PDF` → 系统选择器保存 | `Downloads/Untitled.svg`（1329 字节）与 `Downloads/Untitled.pdf`（`%PDF-1.4`，1056 字节） |
| 导出设备测试 | `exportWritesSvgAndPdf` | 两种格式文件存在且结构有效 |
| 等距图案 | 设为固定尺寸、白色背景，切换 `isometric_grid` / `isometric_dots` | 图案区非纯色像素：无图案 1,800；等距网格 122,287；等距点阵 4,090 |
| 悬停光标 | 设备测试 `hoverDrawsTheToolCursor` | 悬停点附近绘制出深色工具光标 |
| 选择（触摸） | 手指框选第一条笔迹 | 状态 `selectionCount=1`；截图选区框像素位于 x 389–1010、y 753–809 |
| 移动选区（触摸） | 在选区内拖动 300 px | 笔迹 x 范围 389–1010 → 688–1310；另一条笔迹不变；撤销后回到 399–1000 |
| 选择面板 | 选中 Select 工具后检查右侧面板 | 显示 `Selection`、四种模式、`Selected: 0`、`Delete`、`Copy` |
| 选区设备测试 | `selectionMovesScalesCopiesAndDeletes` | 移动后的导出 SVG 以 `M 300.0000` 开头；缩放/旋转/复制/粘贴/删除状态一致 |
| 文本（界面） | Text 工具点击画布 → 输入 `Hello` → OK | 新建 1 个文本对象；截图中字形位于点击位置附近（x 603–676、y 906–930） |
| 文本（设备测试） | `textIsCreatedEditedExportedAndIgnoredByTheEraser` | SVG 含 `<text>` 与位置矩阵；移动/编辑/撤销一致；橡皮不删除文本 |
| 文本排版与变换 | 单元测试 `TextTest` | 解析样式、换行、平移/缩放/旋转矩阵正确 |
| 标签页（界面） | 点 `+` 新建标签，标签 1 画 1 笔、标签 2 画 2 笔，切换查看 | 标签条显示两个带 `•` 的标签；标签 1 为 1 个对象、标签 2 为 2 个对象 |
| 关闭标签 | 点标签 2 的 `×` | 显示 `Discard changes?`；`Discard` 后剩 1 个标签、对象数为 1 |
| 标签页设备测试 | `tabsKeepIndependentDocuments` | 新建/切换/关闭后各标签对象数保持独立 |
| 键盘（注入） | `input keycombination 113 54` 发送 Ctrl+Z；Ctrl+T、Ctrl+4、Ctrl+B | 对象数 1→0；新建标签 2；工具切到 ERASER；`textBold=true` |
| 键盘映射（单元） | `ShortcutsTest` | Ctrl 组合键与 Delete/Esc 映射正确 |
| 桌面布局 | uiautomator 层级与截图 | 顶栏 `Save`；标签栏；顶部 `Ink` / `Fill` 取色条；右侧 Brush 页（Width 2/8/16）；底部六个笔按钮与 Undo/Redo |
| 左侧侧栏 | 点顶栏菜单按钮 | Workspace/Settings 两个页签；Workspace 显示 `Open`、`New tab`、`Recent documents` |
| 设置页 | 切到 Settings | 显示 `Input`、`Eraser`（Trash/Split）、`Document`（Infinite/Fixed size）、`Background`、`Pattern` 等 |
| 叠加层下绘制 | 关闭侧栏后手指画一笔 | 对象数 1；画布中部为空、笔迹像素存在 |
| 专注模式 | 点顶栏星形按钮 | 仅剩标题与 `Save`；标签栏、取色条、笔面板、笔选择器隐藏；再次点击恢复 |
| 笔音效（界面） | Settings 打开 Pen sounds 后画一笔 | 状态 `penSounds=true`；logcat 出现 MediaPlayer 与 AudioFlinger 混音记录 |
| 笔音效（设备测试） | `penSoundSettingsPersistAndStrokesPlayWithoutCrash` | 默认关闭；开启 0.7 后重建仍保留；绘制不崩溃 |
| 文本 shaping（Rust） | `text_layout_shapes_lines_and_clusters` | 1 行时字符簇 x 递增；窄宽度自动换行；居中产生偏移 |
| 文本 shaping（设备） | `textLayoutShapesLinesAndClusters`、`textExportUsesShapedClusterPositions` | 共享布局返回基线与簇位置；SVG 中 11 个 `<tspan>` 按 x 递增且保留可读文本 |
| 中文与多行 | 自动化添加中英文文本后截图 | 拉丁文本 10,067 个深色像素；中文多行均出现字形（行带 855–1146） |
| 多页 SVG（界面） | App 菜单 → Export SVG pages → 选 `Documents/rnote-workspace` | 目录中出现 `Untitled - page 1/2/3.svg` |
| 多页 SVG（设备测试） | `svgPagesExportWritesOneFilePerPage` | 连续布局写出 ≥2 个带裁剪的 SVG；无限布局写出 1 个 |
| 矢量 PDF | 导入纯色 SVG 后导出 PDF | 设备测试 `vectorImagesExportAsVectorPdf`：PDF 不含 `/Subtype /Image`，含内容流 |
| SVG 路径转换 | `rnote_svg_paths` Rust 测试与设备测试 | 纯色 SVG 生成 fill 命令；渐变 SVG 返回 `fallback=true` |
| 指针导航（单元） | `InputPolicyTest.wheelPansAndCtrlWheelZooms`、`mouseButtonsAndSpaceFollowTheDesktop` | 滚轮平移/Shift 横移/Ctrl 缩放；中键平移、主键绘制、空格覆盖 |
| 指针导航（设备测试） | `spaceAndMiddleMousePanInteractions` | 空格拖动与鼠标中键拖动改变相机偏移且不产生笔迹 |
| 形状约束（设备测试） | `shaperConstraintsFollowTheCtrlModifier` | Ctrl 约束下矩形为 100×100；关闭后为 100×90 |
| 内联文本（手动） | 文本工具点击画布 | 原位弹出编辑框与 Cancel/Done；输入并 Done 后对象数 1 |
| 自定义颜色 / 搜索（手动） | 调色板 Custom colour、Workspace 搜索框 | 十六进制输入可应用；搜索实时过滤文件夹/文件/最近文档 |
| 桌面快捷键扩展（单元） | `ShortcutsTest.desktopSelectionAndMenuAccelerators` 等 | Ctrl+A/D、方向键、F9/F10/F11、Ctrl+Shift+P/O、数字键颜色映射正确 |
| 选区命令（设备测试） | `selectionCommandsSelectDuplicateAndNudge` | selectAll=2、duplicate 后 2 个对象、nudge 10 单位生效、clearSelection=0 |
| 快捷键动作（设备测试） | `keyboardShortcutsUndoRedoAndSwitchTabs` | 撤销/重做、新标签、全选、复制选区、吸附开关、颜色快捷键、Ctrl+Tab 切换 |
| `.rnote`/PNG 导出（设备测试） | `rnoteAndPngExportsAreValid` | `.rnote` 为 gzip（1f 8b）且可解码；PNG 有签名、可解码且笔迹可见 |
| SVG 径向渐变焦点（Rust） | `svg_radial_gradients_keep_their_focal_point` | 输出 radial 渐变且 fx/fy 与圆心不同 |
| SVG 内嵌图片（Rust） | `svg_embedded_images_become_draw_commands` | 图片转为 image 命令，不再整体回退 |
| SVG 内嵌图片（设备测试） | `embeddedSvgImagesAreDrawnInPdf` | `svgPaths` 不回退；导出 PDF 渲染后中心为红色 |
| 区段字号（Rust） | `text_layout_applies_ranged_font_sizes` | 区段字符 fontSize=64、区段外 32，基线上移 |
| 区段字号（设备测试） | `rangedFontSizesAreApplied` | 文本包围盒增高；SVG tspan 带 `font-size="96.0000"` |
| SVG 渐变（Rust） | `svg_paths_convert_solid_geometry_and_gradients` | 线性渐变不再标记回退，输出 `type=linear` 与 2 个 stop |
| SVG 渐变（设备测试） | `gradientSvgStaysVectorInPdf` | 导出 PDF 无 `/Subtype /Image`；`PdfRenderer` 渲染后左侧偏红、右侧偏蓝 |
| 区段文本属性（Rust） | `text_layout_applies_ranged_attributes` | 0–5 字符区段返回 italic/weight/color/underline；区段外字符无覆盖字段 |
| 区段文本属性（设备测试） | `rangedTextAttributesAreApplied` | SVG 含 `font-style="italic"`、`font-weight="700"`、`fill="#ff0000"` |
| 区段文本属性（手动） | 打开 0.15 fixture 导出 SVG | “Rnote!” 的 6 个字符各输出 `font-style="italic"` 的 `<tspan>` |
| 文本包围盒（设备测试） | `textBoundsUseTheShapedLayout` | `iii` 在 100 号字下宽度 <80（估算约 156）；在真实包围盒内可选中，超出真实宽度但落在估算范围内不再选中 |
| 导出选项（单元） | `SvgExportTest.backgroundAndPatternOptionsAreRespected`、`PrintOptimizerTest` | 关闭背景/图案后 SVG 相应元素消失；打印优化把浅色笔迹变深、背景变白、深色图案提亮 |
| 导出选项（设备测试） | `exportOptionsControlTheSvgBackgroundAndPattern` | 图案关时无 `url(#rnote-pattern)`；背景关时无 `<rect`；打印优化后背景为 `#ffffff` 且选项持久化 |
| PDF 背景图案（设备测试） | `pdfExportIncludesTheBackgroundPattern` | 用 `PdfRenderer` 渲染导出页：有网格时非白像素 > 500，改为 `pattern=none` 后明显减少 |
| PDF 背景图案（手动） | 导出固定 300×300、grid 图案后用 qlmanage 预览 | 预览中出现 #CCE5FF 网格线像素 |
| XOPP 行为对齐（代码核对） | 阅读上游 `crates/rnote-engine/src/strokes/stroke.rs` 与 `engine/snapshot.rs` | fill 解析但不应用；仅 solid 背景处理；图层拍平；页高取平均。与 Android 导入一致 |
| XOPP 导入（设备测试） | `xoppImportAddsStrokesTextAndImages` | 新标签页；2 笔迹 + 1 文本 + 1 图片；SVG 含 path/text/PNG；撤销清空 |
| XOPP 导入（界面） | 自动化导入后保存，交给上游 `rnote-cli test` | 通过（连续纵向，800×2133.3 文档） |
| Snap positions（单元） | `snapPositionsFollowsThePatternAndDocumentGrids` 等 | 点阵/线条/页面边距吸附正确；等距吸附点落回六边形晶格 |
| Snap positions（设备测试） | `snapPositionsSnapTheShaper` | 开启后线起点吸附到 (10,20) 附近，关闭后保持 213 附近 |
| 画布选项（设备测试） | `blockPinchZoomKeepsTheCameraFixed`、`respectBordersPastingStaysInsideThePage` | 阻止时捏合不改变缩放，关闭后生效；5000 单位偏移粘贴后内容仍在 595×842 页面内 |
| 多页 PDF | 连续纵向、页高 400，在 y=900 画一笔后导出 PDF | 设备测试 `continuousLayoutExportsMultiplePdfPages`：页数 ≥ 2 |
| 工作区文件夹 | 侧栏 → Choose folder → 选 `Documents/rnote-workspace` → 允许 | 显示 `Folder: rnote-workspace`、`▸ subfolder` 与两个 `.rnote` 文件；打开后 414 个对象 |
| 工作区子文件夹 | 点 `▸ subfolder`，再点 `Parent folder` | 进入后显示 `Folder: subfolder`、`nested.rnote` 与 `Parent folder`；返回后恢复根目录列表 |
| 标签总览卡片 | 点顶栏 `Tabs` | 对话框显示 `Open tabs`、活动标签卡片（`Active tab`）与 `+ New tab` |
| 外观（桌面风格） | 逐页截图核对 | Adwaita 顶栏/标签栏、浮动卡片圆角与阴影、符号图标工具条、描边/填充调色板、分段侧栏、页面阴影与边框 |
| 上游图标资产 | Rust `upstream_icon_asset_parses_to_commands` 与截图 | `new_tab.svg` 解析为 fill 命令（fallback=false）；顶栏/笔选择器/侧栏使用上游 symbolic 图标 |
| 通用字体族 | Rust `text_layout_uses_generic_font_metrics` | `a b` 的空格前进 < 12（此前回退字体为 32），句子字距正常 |
| 自动化新命令 | `setInkColor` / `fit` | 与调色板选择、Canvas 菜单 Fit content 使用同一状态与方法 |
| 深色主题 | `cmd uimode night yes` 后截图 | 顶栏/卡片/侧栏切换为深色，文字与图标反色，状态栏图标为浅色 |
| 标签总览 | 点顶栏 `Tabs`；再用 `+ New tab` 新建；点第一个条目 | 显示 `Open tabs`、标签条目与 `+ New tab`；新建后标签数 2；点条目切回标签 0 |
| PDF 导入（界面） | App 菜单 → Import PDF → 选择 2 页测试 PDF | 对象数 2、可绘制 2、选中 2；截图红色内容像素 270,912 |
| PDF 导入（设备测试） | `pdfImportAddsImagePagesAndExportsThem` | 2 页导入；SVG 含 2 个 `<image>` 与 PNG data URI；撤销后回到 0 |
| 位图互操作 | 导入后保存，交给上游 `rnote-cli test` | 通过（14,363 字节，2 个位图页） |
| 旧格式 0.14.2 往返 | 打开 fixture 后保存，`rnote-cli test` | 通过（修复前因 u64 seed 变浮点而失败） |
| 旧格式 0.5.13 往返 | 打开 fixture 后保存，`rnote-cli test` 并比较 SVG | test 通过；导出 SVG 与原始 fixture 大小一致（4,019,078 / 114,814 字节） |
| SVG 导入（界面） | App 菜单 → Import SVG → 选择红色 SVG | 1 个矢量图对象；截图红色像素 2,560,750 |
| 官方 fixture 全支持 | 打开 0.15 fixture | 414 个对象，414 可绘制，0 保留占位 |
| 位图 + 矢量导出 | 导出官方 fixture 为 SVG | 含 2 个 SVG data URI 与 1 个 PNG data URI；文件 6,690,479 字节 |
| 位图 + 矢量往返 | 重存官方 fixture 后 `rnote-cli test` | 通过 |
| Shaper 设备测试 | `shaperCommitsOneConstructionAndUndoRemovesIt`、`polygonWaitsForFinishBeforeItIsCommitted` | 一次撤销删除整个构造；多边形先等待 `finish` |
| 界面重建保留文档 | 设备测试 `ActivityScenario.recreate()` | 文档、对象数与修订号不变；`canUndo=true` |
| 新建确认 | 画 1 笔后点击 `New` | 显示 `Discard changes?`；`Cancel` 保留 1 笔；`Discard` 清空 |
| 返回键保护 | 画 1 笔后按返回键 | 显示 `Discard changes?`；`Cancel` 后仍为 1 个对象且可撤销 |
| 返回键离开 | 保存后按返回键 | 返回桌面，应用界面不再在前台 |
| 返回键设备测试 | `backPressKeepsDirtyDocument` | 有改动时返回不结束 Activity，对象数不变 |
| 官方 0.15 fixture | 推入应用 `files/`，`open` 命令 | 414 个对象；410 个可绘制；4 个保留（文本 1、位图 1、矢量图 2） |
| 官方 fixture 再保存 | `save` 后拉回文件并比较 | 版本 0.15.0；各类对象数量同上；相机一致；应用重新打开仍为 414 个对象 |
| 旧版 fixture | 打开 0.5.13 测试文件 | 408 个对象；404 个可绘制；4 个保留；无崩溃 |
| 原生核心状态 | `state` 命令 | `nativeCoreAvailable=true`，`nativeCoreVersion=0.1.0` |
| iPad 标题兼容 | 保存后读取文件 JSON | `android_title` 与 `ipad_title` 都为 `Untitled`；仅含 `ipad_title` 的文件也能读出标题 |

渲染检查：打开 0.15 fixture 的截图中，画布有白色页面与点阵背景，画布区域检测到 9902 个深色笔迹像素；4 个不支持对象显示橙色占位（混合色 RGB 255,244,224）。界面层级检查确认标题、`New` / `Open` / `Save` / `Settings`、宽度 2 / 8 / 16、颜色区、`Pen` / `Marker` / `Eraser` / `Undo` / `Redo` / `Fit canvas`。

再保存说明：写回文件时，引擎组件数组从 981 个槽位压缩为 415 个。空槽位没有笔迹内容；对象、绘制顺序和图层保留。组件版本字段重写为当前写入格式。

Release 清单检查：`processReleaseMainManifest` 通过；合并后的 Release 清单不包含 `AutomationReceiver`。

## 未验证项

- 真机手写笔：书写延迟、压感、倾斜、掌拒、悬停、第三方笔侧键。
- 真机文件选择器以外的云盘 provider；本次只验证本机 Downloads。
- 横竖屏旋转、分屏和多窗口。
- 大型文档性能；本次最大 fixture 为 414 个对象。
- 纹理（textured）与粗笔（rough）笔刷的完整渲染；当前显示简化笔迹。
- Release 签名 APK 的安装；按要求只验证 Debug。

## 2026-10-21 上游同步复核

- 合并上游 `main` 到 Rnote 移动端分支。Android/iOS Rust 核心锁文件更新到同一 Piet 与 Kurbo 版本，解决上游更新后的类型不兼容。
- Android Rust 核心：30 项通过；iOS Rust 核心：4 项通过。两份锁文件使用 `--locked` 重跑通过。
- Android Debug `assembleDebug` 成功；JVM 单元测试任务由 Gradle 判定为有效缓存。最近一次实际运行的 92 项通过记录见上一节。
- 合并后 Android `NativeCoreTest`：12 项通过；Android 平板 AVD 上已用同一应用 ID 覆盖安装并启动 0.2.3。
- iPad 工程的 iOS Simulator Debug 构建通过；未安装或修改用户 iPad。
- 本次 APK 大小 31,719,343 字节，SHA-256 为 `5fd3c92f9cf19a2c2877321fd257d91b4452a64f53c5e745b299d79fd74d3dd0`。

## 2026-10-20 复核

- `:app:testDebugUnitTest --rerun-tasks`、`:app:assembleDebug` 成功。JVM 单元测试 92 项通过，0 失败。Debug APK 的 SHA-256 与验证记录相同。
- Android 16 平板 AVD 上直接运行 `AndroidJUnitRunner`：**60 项通过，0 失败**。
- AVD 设备序列号在重启后从 `emulator-5556` 变为 `emulator-5554`。按当前设备标识用 `adb install -r` 覆盖安装后，应用成功启动，版本为 0.2.3（versionCode 6）。SHA-256：`453344f95a0a13f6bd9160da42d4e1a2520e37dfbcbfa5612793132fa28d79d3`。
- 完整 `connectedDebugAndroidTest` Gradle 任务在 AVD 的 60 项通过后，还尝试安装到另一台已连接的实体设备，并因该设备拒绝安装而返回失败。为保护该设备，后续测试只指定平板 AVD；该物理设备未被修改。
- Gradle 设备测试流程后，AVD 中原有的 `org.rnote.android` 包和私有数据目录已不存在。覆盖安装日志显示 `firstInstallTime` 已重置，原标签与应用内恢复数据无法恢复。Downloads 中原先导出的 `.rnote`、PDF、SVG 文件仍保留。当前 APK 已重装并在 AVD 前台运行。
- 模拟器启动时弹出 Android System UI 无响应提示。选择 Wait 后提示消失，Rnote 继续显示且位于前台；故障来自模拟器系统进程，本次未观察到 Rnote 崩溃。

## 复现命令

```sh
cd android
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
export ANDROID_HOME=/opt/homebrew/share/android-commandlinetools
export PATH="$JAVA_HOME/bin:$PATH"

./gradlew :app:assembleDebug :app:testDebugUnitTest
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
adb -s emulator-5554 shell am start -n org.rnote.android/.MainActivity
```

自动化示例：

```sh
adb -s emulator-5554 shell 'am broadcast -n org.rnote.android/.automation.AutomationReceiver \
  -a org.rnote.android.AUTOMATION --es command "{\"type\":\"state\"}"'
adb -s emulator-5554 shell run-as org.rnote.android cat files/automation-state.json
```
