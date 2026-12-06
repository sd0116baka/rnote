# Rnote for iPad — 0.2.2 手指导航与笔绘制版

基于上游 Rnote **0.15.0**（`ec11d95605e06278aa87888eab56f0232c1a9be4`）。UIKit 按原项目的界面定义重建工具布局；笔迹、形状和高级构造器直接使用上游 Rust `rnote-compose`。PDF 导入使用上游同版 `hayro-svg`。

![原版布局与高级构造器](docs/screenshots/rnote-layout-advanced-shapes.png)

## 与桌面端共用的代码

构建 6 的 iPad Rust 核心直接编译桌面引擎的 `store/keytree.rs` 和 `store/stroke_order.rs`，按同一空间索引、图层和时间顺序查询可见笔画。笔迹与形状继续由上游 `rnote-compose` 合成。iPad 与桌面共用 `fileformats/rnoteformat/archive.rs` 写入压缩文档，iPad 自动保存通过不可变快照在后台执行。

UIKit 和 Core Graphics 负责 iPad 输入与显示。画布按文档坐标缓存透明图块，缩放时可复用后台生成的整页笔迹预览。完整向量数据用于编辑与导出。真机大页负载与测量边界见 [验证记录](docs/VALIDATION.md)。

## 本机笔记

在 App Menu 中点击 Notes（⌘L），以缩略图浏览应用 Documents 目录内的笔记。点文件夹进入下一层，点笔记返回编辑器。点右上的文件夹加号新建文件夹；用 Select 选择本层的一篇或多篇笔记，再用 Move 选择目标文件夹并点 Move Here。同名笔记会阻止移动。开发工具可以用启动参数 `--notes` 直接打开同一页面。

## 界面与操作

- 顶部悬浮配色栏：笔触色、填充色、九个色块与自定义颜色。
- 底部悬浮工具栏：**Brush / Shaper / Typewriter / Eraser / Selector / Tools**，以及撤销、重做。Marker 属于 Brush 的样式。
- 右侧参数栏：随工具切换。笔宽步进为 0.1，默认预设为 2 / 8 / 16；笔刷支持 Simple / Curved / Modeled 建模及压感曲线。
- 文档标签页：新建、切换、关闭、缩略图总览；每个文档有独立的内容、视图位置与撤销历史。
- 工作区/设置侧栏与专注模式；双指平移、捏合缩放，也可通过 Tools 移动画布。
- Typewriter 在画布上直接输入，不再打开文本弹窗。支持多行、字体选择、加粗、斜体、下划线、删除线与对齐；保存时可以继续输入。
- Selector 提供矩形、套索、逐个选择和相交路径模式。直接拖动选区移动，拖动四角缩放，拖动右侧圆形控制点旋转。
- Eraser 支持整笔删除和笔迹分割；Tools 提供插入纵向空白、移动视图、缩放和临时激光笔。
- 原项目图标直接复用。字体、颜色和 Files 选择对话框采用 iPad 系统组件。

详细对照见 [界面交互对齐表](docs/UI_PARITY.md)。

## 手指移动画布，Apple Pencil 绘制

0.2.2 默认启用：单指拖动画布，双指缩放，Apple Pencil 使用当前绘图/橡皮/选择工具。导航手势只接收手指输入，不接收 Pencil 触点。升级时会迁移旧版手指绘图默认值；之后显式选择的模式会跨重启保留。

在 **Workspace → Settings** 中点击 **Finger: Pan · Pencil: Draw** 可切回 **Finger & Pencil: Draw**。手指绘图模式下需要双指平移画布。

## 笔音效与手写笔手势

在 **Workspace → Settings** 中配置：

- **Pen Sounds**：默认关闭。开启后，Brush 的 Solid/Textured 使用上游铅笔素材，Marker 使用上游 15 段马克笔素材。笔尖移动时播放，停笔约 120 ms、抬笔、取消笔画、切换工具或进入后台时停止。遵循系统静音模式，与其他音频混音；音量可选 25/50/75/100%。
- **Pencil Double Tap / Pencil Squeeze**：分别映射为无操作、切换橡皮、上一个工具、选择、平移画布、撤销、重做或调色板。默认双击切换橡皮，捏合进入选择；设置在重启后保留。橡皮切回进入橡皮前的工具。
- 双击需要支持该手势的 Apple Pencil；捏合需要 Apple Pencil Pro 与 iPadOS 17.5 或更新版本。实体手势尚待真机测试。普通第三方笔侧键没有通用的 iPadOS 事件接口，不能承诺所有型号均可映射。
- **Sound Credits** 提供素材署名：InspectorJ 的 “Pencil, Writing, Close, A”（CC BY 3.0），以及 CC0 马克笔样本。复用 Rnote 提供的 WAV，未修改素材文件；原始授权见 [上游声音许可](../crates/rnote-engine/data/sounds/LICENSES.md)。

## 高级形状与标签页

13 种构造器全部接入原版状态机：直线、箭头、矩形、椭圆、双焦点椭圆、网格、2D 坐标系、3D 坐标系、象限坐标系、二次/三次贝塞尔曲线、折线、多边形。

3D 坐标系拖拽一次生成六条轴线。网格先确定单元格，再拖出网格范围。双焦点椭圆依次确定两个焦点和椭圆上的点。贝塞尔曲线按原版顺序确定控制点及终点。折线/多边形可以点“完成”或按回车结束，也可以取消未完成的构造。

标签页切换不会共用撤销栈；再次启动恢复已保存的打开文档。Ctrl/⌘T 新建标签页，Ctrl/⌘W 关闭当前页，Ctrl/⌘1–6 切换六类工具。

## SVG、大图和大文件

上一版的三条限制已调整：

| 项目 | 当前实现 |
| --- | --- |
| SVG 显示与 PDF 导出 | 普通路径、文字、渐变、裁剪等转换成矢量 PDF 指令；屏幕按当前缩放绘制，导出 PDF 也保留矢量，原始 SVG 仍保存在 `.rnote` 中 |
| PNG 导出 | 按扫描行/小块压缩写入，不再使用“总像素超过 8,000 万就拒绝”的判断；已验证 10001 × 8000 像素导出 |
| 文档大小 | 不再统一限定 256 MB，改为根据运行时可用内存计算解码预算，为 JSON 对象、几何与图像数据保留空间；不足时报告当前预算 |

这不代表无限大小。PNG 仍受格式尺寸、磁盘空间和单行内存需求约束；大文档仍需要足够内存。PDF 无法直接表达的 SVG 滤镜效果可能在局部栅格化，而不是把整个 SVG 压成一张预览图。

撤销使用共享未变对象的快照和渲染缓存，避免每画完一笔就序列化、压缩整篇文档。历史状态数量与上游的 100 个状态对齐。

## 文档与导入导出

- 读取 `.rnote` 0.5–0.15，保存为 0.15；官方六份历史样本均有兼容测试。
- PDF、SVG、位图导入；Rnote、PDF、SVG、PNG 导出。纵向页面布局按页导出 PDF。
- 原子保存、自动保存、错误提示；外部文档导入为本地副本。
- 支持单个文件/图片/文本拖入、剪贴板复制粘贴、外接键盘。
- 文档位于应用 Documents 中，可通过 Files 或导出菜单取出。
- App Menu 的 **Open Original Example** 可以打开并继续编辑官方示例。

`.rnote` 的 iPad 附加字段以 `ipad_` 开头，桌面端可忽略。文件里的笔迹、形状、位图和 SVG 保持上游格式。

## 构建与运行

需要 macOS、Xcode、iOS Simulator 和 Rust stable。最低部署版本 iPadOS 17；工程已生成，修改 `project.yml` 后用 XcodeGen 重新生成。

```sh
rustup target add aarch64-apple-ios-sim aarch64-apple-ios x86_64-apple-ios
# 可选：brew install xcodegen
./ios/scripts/build-and-run.sh [SIMULATOR_UDID]
```

也可以打开 `ios/RnotePad.xcodeproj`，选择 **RnotePad** scheme 和 iPad 模拟器。Release 模拟器构建支持 arm64 + x86_64，真机构建为 ARM64。

真机安装需要自己的开发者签名团队和 `CODE_SIGNING_ALLOWED=YES`。项目默认关闭签名，方便模拟器和无账号构建。

```sh
./ios/scripts/test.sh [SIMULATOR_UDID]
```

0.2.1 的模拟器/真机 Release 构建均已通过；新增自动化测试因模拟器启动及安装通信异常尚未执行完成。验证详情和此前界面截图见 [验证记录](docs/VALIDATION.md)。

## 本地构建与历史安装包

0.2.2 已通过开发签名覆盖安装到连接的 iPad；当前真机应用构建位于 `build-device-signed/Build/Products/Release-iphoneos/RnotePad.app`。下列 ZIP 是此前的 0.2.1 存档。

- [0.2.1 模拟器 Release 包](Artifacts/RnotePad-0.2.1-Simulator.zip)
- [0.2.1 iPadOS ARM64 未签名包](Artifacts/RnotePad-0.2.1-iPadOS-unsigned.zip)
- [SHA-256 校验值](Artifacts/SHA256SUMS-0.2.1.txt)

安装包位于本地 `Artifacts/`。模拟器包解压后可用 `xcrun simctl install booted RnotePad.app` 安装；真机包需要签名。旧版产物保留用于对照；最新源码和已连接真机使用 0.2.2。

## 当前验证范围

已经实现界面主结构、上述工具交互、高级形状、标签页以及文档/PDF 批注工作流。实体 Apple Pencil 的触感、端到端延迟、掌拒绝和硬件双击仍需真机验证。当前未接入 Xournal++ `.xopp` 和任意外部手写笔侧键协议；这些与本轮补齐的高级形状、标签页不同。

## 代码与许可

- `RnotePad/`：UIKit 界面、画布、文档、分块 PNG 与平台功能。
- `rnote-ios-core/`：原版绘图/构造器 C ABI、SVG/PDF 适配。
- `../crates/rnote-compose/`：增加平台无关的实时预览接口；桌面 Cairo 入口继续调用同一份实现。
- `Icons/`、`Fixtures/`、`Samples/`：上游图标、测试和示例资源。
- `project.yml`、`scripts/`：可复现构建与验证入口。

沿用 GPL-3.0-or-later。字体许可见 `../crates/rnote-engine/data/fonts/LICENSES.md`。依赖锁定在 `rnote-ios-core/Cargo.lock`。
