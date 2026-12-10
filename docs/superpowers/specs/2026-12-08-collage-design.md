# DcimRaw（糖水片）拼图功能设计规格书

- **日期**：2026-12-08
- **分支**：`zwslife/拼图功能`
- **状态**：待评审

---

## 1. 功能目标与产品定位

为 DcimRaw（糖水片）新增**多图拼图创作功能**，在保持首页相册极简纯净的前提下，提供：
1. **零打扰相册原生入口**：从多选态自然进入拼图，支持「照片」与所有「相册」二级页。
2. **2–9 张完整拼图框架**：涵盖经典几何网格（41 套内置模板）与保留原图比例的竖拼 / 横拼长图拼接。
3. **时尚多风格相框体系**：既支持随时回归极简**纯白 / 暗房黑**，也内置**14 款首发时尚相框**（含杂志风、少儿风、新年风、胶片风、画册画廊、Y2K 金属、氛围极光），使拼图作品具有立体感与杂志/画廊质感。
4. **可动态扩展的相框包（Frame Pack）机制**：内置相框与外部/服务端扩展相框包 100% 共用同一套声明式 `manifest.json` 协议与渲染引擎；本次完整落地**本地 `.zip` 相框包导入、校验、缓存与卸载管理**，同时做好**服务端在线相框库拉取接口与 UI 占位**，便于后续无缝接入云端下发。

---

## 2. 入口交互与选图流程（已确认：方案 A）

### 2.1 多选态底部悬浮操作条
- **首页常态零改动**：首页底部保持现有 `照片 | 相册` 双 Tab 悬浮胶囊，右上角保持现有 `[来源 | 多选]` 双图标胶囊。
- **进入多选态**：用户在「照片」页或任意「相册」二级页（不含「最近删除」）长按照片、拖拽连选，或点击右上角 `SquareCheck` 进入多选模式：
  - 原首页底部 `GalleryHomeTabs` 隐藏（现有逻辑不变）。
  - 在原底部 Tab 位置，平滑浮出与现有 `FloatingToolbar` 同款液态玻璃胶囊操作条：
    - **主按钮（左）**：`拼图 (N)` — 当已选**有效照片数**在 `2..9` 之间时亮起糖水金 `#FFE050`（黑字 `#141206`）；`< 2` 张或 `> 9` 张时置灰并禁用，点击给出清晰轻提示（“请至少选择 2 张照片” / “最多支持 9 张照片拼图”）。
    - **次按钮（右）**：`删除`（沿用现有删除确认流程，取代原顶栏胶囊内的删除按钮，使顶栏多选态精简为 `已选择 N 张` + `全选` + `[✕]`）。
- **选中序标与媒体过滤**：
  - 选中照片时，右上角复选圆标展示**选择顺序数字 `1, 2, ..., N`**（基于 `LinkedHashSet` 保序），该顺序即进入拼图后的初始落位顺序（超过 9 张时恢复为勾选图标 `✓` 以兼容批量删除）。
  - 若选中集合中混有视频（`photo.isVideo == true`）：
    - `拼图 (N)` 中的 `N` 仅统计**非视频照片**数量。
    - 若有效照片为 `2..9` 张且包含视频，点击「拼图」时自动跳过视频并以 Toast 轻提示“已自动跳过 M 个视频”。
    - 支持本地 JPEG/PNG/HEIC/WebP 以及 **CR3 RAW** 照片，且若某张照片已有非破坏性调色/滤镜/裁切编辑记录（`PhotoEditStore`），拼图渲染时自动应用该编辑效果。

---

## 3. 拼图编辑页 UI 架构与交互

沿用 `EditorDarkroomTheme`（`#09090B` 暗房画布、`#111215` 功能面板、`#0D0E11` 底部 Dock、`#FFE050` 糖水金强调色），共 5 层空间结构：

```text
┌─────────────────────────────────────────────┐
│ Layer 1 · 顶部栏 (50dp + statusBar)          │
│ [✕ 返回]    [拼图 · 4张 · 时尚封面]    [保存] │
├─────────────────────────────────────────────┤
│ Layer 2 · 中央实时拼图画布 (#09090B)          │
│  • 居中渲染带相框的拼图画布                    │
│  • 轻点格子选中(金框) → 底部浮出单格快捷条：    │
│    [旋转 90°] [镜像] [替换照片] [还原位置]     │
│  • 格内单指拖动 + 双指缩放（满铺不露白缝）      │
│  • 长按拖拽格子到另一格 → 实时交换两张照片      │
├─────────────────────────────────────────────┤
│ Layer 3 · 上下文悬浮层 (按 Tab 动态显隐)      │
│  • 「相框」Tab：分类筛选胶囊条                 │
│    [全部][极简][杂志][少儿][新年][胶片][画廊]   │
│    [氛围][+ 相框包]                           │
│  • 「调节」Tab：半透明滑杆条                   │
│    外边距 / 内间距 / 圆角 (带一键重置相框默认) │
├─────────────────────────────────────────────┤
│ Layer 4 · 上排横滑选择条 (84dp, #111215)      │
│  • 布局：当前张数对应的网格线框 + 竖/横长图    │
│  • 相框：当前分类下的相框预览卡 + 末尾[+更多包]│
│  • 比例：3:4 / 1:1 / 4:5 / 2:3 / 4:3 / 9:16  │
│          / 16:9（长图模式下提示自动原比例）    │
│  • 调节：纯色背景快捷色点(白/黑/暖纸/深灰/浅灰)│
├─────────────────────────────────────────────┤
│ Layer 5 · 底部主 Dock (56dp + navBar,#0D0E11) │
│   [⊞ 布局]   [❖ 相框]   [▭ 比例]   [⚙ 调节]  │
└─────────────────────────────────────────────┘
```

### 3.1 格内交互与手势规格
1. **格内构图调节**：每个格子维护独立的 `CellTransform(scale: Float = 1f, offsetX: Float = 0f, offsetY: Float = 0f, rotationQuarter: Int = 0, flipH: Boolean = false)`。
   - 默认以 `ContentScale.Crop`（CenterCrop）铺满格子，缩放范围 `1f..4f`，平移边界严格限制在图像边缘内，确保绝不拖出空白缝隙。
2. **长按拖拽互换**：长按格子 `280ms` 触发轻触震动与半透明浮起卡片，拖至目标格上方时目标格显示糖水金虚线框，松手交换两格对应的照片与编辑状态（并重置两格偏移使其在新格居中满铺）。
3. **轻点单格工具条**：轻点任意格子显示金框选中态，并在画布底部悬浮单格快捷胶囊：`旋转`（顺时针 90°）、`镜像`（水平翻转）、`替换`（弹出应用内轻量选图面板，复用 4 列缩略图网格从当前图库/相册挑选非视频照片替换，兼容本机与 OTG 目录）、`复位`（重置该格缩放偏移）；点击画布空白处取消选中。
4. **相框与调节联动规则**：选中任意相框时自动套用该相框 `defaults` 的外边距、内间距与圆角；在「调节」Tab 拖动滑杆仅微调当前会话参数（不修改相框原始配置），点「重置」一键恢复当前相框默认参数；点击「调节」底部的纯色色点可快捷切换纯白/暗房黑/暖纸/深灰/浅灰纯色底。

---

## 4. 多张图框架体系（2–9 张网格 + 长图拼接）

### 4.1 模板数学模型（归一化坐标）
- **网格模式（`CollageLayoutMode.GRID`）**：每个模板由归一化矩形列表 `slots: List<NormalizedRect>` 定义（坐标范围 `[0f, 1f]`），不绑定固定像素尺寸，可无缝适配任意画布比例（`3:4`、`1:1`、`4:5`、`2:3`、`4:3`、`9:16`、`16:9`）。内间距按邻接边统一内缩 `gap / 2`，外边缘保留 `outerPadding`，保证接缝像素级对齐。
- **长图拼接模式（`CollageLayoutMode.STITCH_VERTICAL` / `STITCH_HORIZONTAL`）**：
  - **竖拼长图**：统一画布内容宽度，每张图按各自真实（含旋转后）宽高比计算高度，自上而下依次排列，不裁切构图。
  - **横拼长图**：统一画布内容高度，每张图按各自宽高比自左向右依次排列。
  - 预览区自动支持单指滚动查看完整长图，相框背景/外框/标题栏同样完整包裹长卷。

### 4.2 内置 41 套模板分布
| 张数 | 网格模板 | 长图模板 | 合计 |
| --- | --- | --- | --- |
| 2 张 | 左右均分、上下均分、左大右小(2:1)、上大下小(2:1) | 竖拼长图、横拼长图 | 6 套 |
| 3 张 | 左1右2、上1下2、上2下1、电影三格(三横)、三列竖排 | 竖拼长图、横拼长图 | 7 套 |
| 4 张 | 田字 2×2、上1下3、左1右3、错落画册、四格横条 | 竖拼长图 | 6 套 |
| 5 张 | 上2下3、左1右4、上1下4、主图居中(2+1+2) | 竖拼长图 | 5 套 |
| 6 张 | 2×3 经典、3×2 横格、左上主图(1+5)、1+2+3 | 竖拼长图 | 5 套 |
| 7 张 | 上1+下6、2+3+2、2×2主图+5 | 竖拼长图 | 4 套 |
| 8 张 | 2×4 网格、3+2+3、顶大图+7 | 竖拼长图 | 4 套 |
| 9 张 | 3×3 九宫格、中心主图、2+3+4 | 竖拼长图 | 4 套 |

---

## 5. 时尚相框体系与动态扩展相框包架构

### 5.1 首发内置 14 款相框（6 大分类）
内置相框打包在 `app/src/main/assets/collage/frames/builtin/`，全部由声明式 `manifest.json` + 轻量纹理/矢量定义构成：

| 分类 (`category`) | 相框名称 | 视觉构成要素 |
| --- | --- | --- |
| **极简 (`minimal`)** | 纯白 | 纯白 `#FFFFFF` 背景 + 干净留白（默认可选） |
| **极简 (`minimal`)** | 暗房黑 | 深黑 `#0E0F12` 背景 + 纯净留白 |
| **杂志 (`magazine`)** | 时尚封面 | 米白纸底 + 顶部大字衬线刊头 `TANGSHUI` & 期号栏 + 底栏细分割线与导语 |
| **杂志 (`magazine`)** | 画报特辑 | 暖灰白画册纸底 + 顶栏 `ISSUE 08 / SPECIAL FEATURE` + 底部斜体页码 |
| **少儿 (`kids`)** | 童趣涂鸦 | 奶油黄彩色波点底 + 粗白边圆角照片卡 + 四角彩色涂鸦贴纸 + 顶底童趣标语 |
| **少儿 (`kids`)** | 积木派对 | 马卡龙粉黄蓝绿柔彩外框 + 白色圆角内卡纸 + 俏皮底部装饰栏 |
| **新年 (`festival`)** | 朱砂鎏金 | 朱砂红丝绸渐变底 + 双层烫金细边框 + 四角中式回纹金角饰 + 宋体吉祥题字 |
| **新年 (`festival`)** | 红运年画 | 喜庆暖红底 + 奶油白描边照片卡 + 顶部双灯笼装饰 + 底部新春贺词 |
| **胶片 (`film`)** | 35mm 胶卷 | 炭黑底 + 左右等距胶片齿孔 + 暖琥珀 `TANGSHUI 400 · 01A` 边印 |
| **画廊 (`gallery`)** | 棉麻画册 | 温润水彩棉麻纸纹 + 底部加宽画册留白 + 细线框与衬线日期铭文 |
| **画廊 (`gallery`)** | 胡桃木画廊 | 胡桃木纹宽外框 + 象牙白斜切内卡纸（Bevel Mat）+ 立体内嵌阴影 |
| **画廊 (`gallery`)** | 香槟金线框 | 奶油棉麻底 + 双层香槟金细线 + 四角精致几何角花 |
| **氛围 (`mood`)** | 液态银 Y2K | 拉丝银钛金属质感底板 + 利落黑边 + 工业风 `RAW // SERIES 04` 标号 |
| **氛围 (`mood`)** | 柔光极光 | 桃金×丁香雾紫柔光渐变雾面底 + 半透明白描边与柔和浮雕阴影 |

> 后续可通过生图模型产出高精无缝纹理/边框贴图（如真实水彩纸纹、胡桃木纹、丝绸暗纹、手绘贴纸 PNG），直接放入内置或外部相框包目录，无需改任何渲染代码。

### 5.2 统一声明式相框包协议（Frame Pack v1）
无论是内置目录 `assets/collage/frames/builtin/`，还是外部导入 / 服务端下载后解压的 `filesDir/collage/frames/<packId>/`，都遵循同一目录结构：

```text
<packId>/
├── manifest.json            # 包元信息 + 相框定义数组
├── thumbs/                  # (可选) 列表缩略图 WebP/PNG
├── textures/                # (可选) 背景/外框平铺或铺满纹理 WebP/PNG
└── ornaments/               # (可选) 四角贴纸 / 9-slice 边框 PNG
```

#### `manifest.json` 核心结构
```json
{
  "schemaVersion": 1,
  "packId": "cny-2027-pack",
  "packName": "2027 新春限定相框包",
  "packVersion": 1,
  "minEngineVersion": 1,
  "frames": [
    {
      "id": "cny-gold-silk",
      "name": "朱砂鎏金",
      "category": "festival",
      "thumbnail": "thumbs/cny_gold.webp",
      "defaults": {
        "outerPaddingRatio": 0.042,
        "cellGapRatio": 0.018,
        "cellCornerRadiusRatio": 0.006
      },
      "background": {
        "type": "gradient",
        "colors": ["#A91B1B", "#831111", "#630B0B"],
        "angleDegrees": 170,
        "textureAsset": "textures/silk_grain.webp",
        "textureMode": "tile",
        "textureAlpha": 0.25
      },
      "outerBorder": {
        "thicknessRatio": 0.028,
        "color": "#851212",
        "textureAsset": null,
        "innerMatColor": null,
        "innerBevelShadow": false
      },
      "cellStyle": {
        "borderWidthDp": 1.0,
        "borderColor": "#8CE9C46A",
        "shadowElevationDp": 0.0
      },
      "headerBand": {
        "heightRatio": 0.075,
        "title": "丙午迎春 · 喜乐常安",
        "subtitleLeft": null,
        "subtitleRight": null,
        "fontStyle": "serif",
        "textColor": "#F4D58D",
        "dividerColor": null
      },
      "footerBand": {
        "heightRatio": 0.068,
        "leftText": "岁岁平安 · 新春大吉",
        "rightText": null,
        "fontStyle": "serif",
        "textColor": "#F4D58D",
        "dividerColor": null
      },
      "ornaments": [
        { "type": "doubleLine", "color": "#E9C46A", "insetRatio": 0.018 },
        { "type": "cornerBrackets", "color": "#F4D58D", "insetRatio": 0.03, "sizeRatio": 0.055 }
      ]
    }
  ]
}
```

支持的 `ornaments[].type` 枚举（扩展时未知 type 安全忽略，保证向后兼容）：
- `sprockets`：两侧或上下等距胶片齿孔
- `doubleLine`：单/双层装饰内框线
- `cornerBrackets`：四角几何/中式回纹角标
- `polkaDots`：程序化多色波点底纹
- `gridLines`：手账方格细线底纹
- `sticker`：加载包内 PNG/WebP 贴纸，锚定至 `top_left | top_right | bottom_left | bottom_right | top_center | bottom_center`，按画布短边比例 `sizeRatio` 等比缩放，在任意画布比例下绝不拉伸变形
- `nineSliceBorder`：加载包内 9 宫格切片边框图（指定 `capInsetRatio`），四边自适应拉伸、四角保真

### 5.3 动态扩展机制：本地外部导入 + 服务端拉取占位
1. **统一仓库层（`FramePackRepository`）**：
   - 启动/进入拼图时并行加载：
     - 内置包：`AssetManager` 读取 `assets/collage/frames/builtin/manifest.json`
     - 已安装扩展包：扫描 `context.filesDir/collage/frames/*/manifest.json`
   - 对外暴露 `StateFlow<List<InstalledFramePack>>` 与扁平化/按分类分组的 `List<CollageFrameSpec>`，安装或卸载包后立即热刷新 UI。
2. **本地外部相框包导入（本次完整实现）**：
   - 入口：相框分类栏 `+ 相框包` 或卡片末尾 `+ 更多包` → 弹出 `FramePackManagerSheet`（复用现有 `PhotoActionSheet` 风格）。
   - 支持点击「导入本地相框包（.zip）」→ 调起系统 `ActivityResultContracts.OpenDocument(arrayOf("application/zip", "application/octet-stream"))`。
   - `FramePackInstaller` 执行严格安全校验：
     - Zip-Slip 路径穿越拦截（拒绝包含 `..` 或绝对路径条目）
     - 单包解压总大小上限（`30 MB`）与文件数上限（`120` 个），防 Zip Bomb
     - 解析并校验 `manifest.json`（`schemaVersion <= ENGINE_VERSION`、必填字段、引用资源存在性）
     - 原子安装：先解压到临时目录，校验通过后原子替换至 `filesDir/collage/frames/<packId>/`
   - 已安装外部包支持在管理面板中查看包名/版本/包含相框数，并一键**卸载删除**（内置包不可删除）。
3. **服务端在线相框库拉取（接口就绪 + UI 占位）**：
   - 定义清晰接口 `RemoteFrameCatalogSource`：
     - `suspend fun fetchCatalog(endpointUrl: String): Result<RemoteFrameCatalog>`
     - `suspend fun downloadPack(entry: RemoteFramePackEntry, onProgress: (Float) -> Unit): Result<File>`（预留 SHA-256 校验后交由同一个 `FramePackInstaller` 解压安装）
   - 本次提供 `PlaceholderRemoteFrameCatalogSource` 默认实现，并在 `FramePackManagerSheet` 顶部展示「在线相框库」区块（占位态提示“在线相框库即将上线，后续接入服务端后可一键下载更多主题包”，并保留「刷新/检查更新」占位交互）。
   - **权限与合规说明**：按方案 B 在 `AndroidManifest.xml` 声明 `android.permission.INTERNET` 并同步更新 `publishing/vivo/02-隐私政策.md`（说明网络权限仅用于后续用户主动拉取在线相框包，应用仍不上传照片/视频或做统计上报）；同时注意 `scripts/audit_vivo_release.py` 有一条历史断言 `assert 'android.permission.INTERNET' not in permissions` 与 vivo 单机免备案流程相关，开发阶段需与发布脚本核对确认是否同步更新该断言或将 `INTERNET` 放至正式接通服务端时启用。

---

## 6. 渲染与高画质导出管线

### 6.1 预览与导出同源渲染（所见即所得）
核心抽象 `CollageCanvasDrawer`（纯 Android `Canvas` 绘制核心，无 Compose 依赖）：
- **预览渲染**：将各格照片按解码后的屏幕适配尺寸（长边上限 `1280px`，若已有 `PhotoEdits` 则走 `PhotoEditRender` 应用调色/滤镜/裁切）缓存在 `CollageSession` 中；Compose 层通过 `Canvas` 调用 `CollageCanvasDrawer` 绘制背景、外框、标题/底栏、装饰层，各照片格叠加交互手势层实现 60fps 流畅缩放/平移/拖拽交换。
- **高画质 JPEG 导出（`CollageExporter`）**：
  - 在 `Dispatchers.Default` 后台协程执行：
    - 网格模式：画布长边目标 **`2800px`**（按当前所选比例计算精确宽高，如 `3:4` 为 `2100×2800`）。
    - 长图拼接模式：竖拼统一宽度 `1600px`（总高上限 `12000px` 防 OOM，超限时等比缩放）；横拼统一高度 `1600px`（总宽上限 `12000px`）。
  - 按格子最终输出像素尺寸，逐张解码原图（CR3 走 `RawDecodeRepository`、普通图走 `ImageDecoder/BitmapFactory` 带 EXIF 旋转校正）并应用该图已有 `PhotoEdits`，复用同一个 `CollageCanvasDrawer` 渲染完整相框与照片至目标 `Bitmap`，避免 OOM（每张源图绘制完立即释放临时 Bitmap）。
  - 编码为 Quality `95` JPEG 写入系统相册 `Pictures/CR3相册`（命名为 `Collage_yyyyMMdd_HHmmss.jpg`），兼容 API 29+ `MediaStore` 与 API 26–28 `WRITE_EXTERNAL_STORAGE` 授权流程；导出成功后触发图库刷新并 Toast 提示，同时清理临时内存。

---

## 7. 模块边界与文件规划

遵循“小而清晰、单职责、易单测”的隔离原则，新增代码集中在两个独立子包内，对现有代码侵入极小：

### 7.1 核心引擎层 `com.dcimgallery.raw.core.collage`
- `CollageLayout.kt`：归一化格子模型、41 套 2–9 张内置网格与竖/横长图模板表、几何排版计算（纯 Kotlin，可跑 JVM 单测）。
- `CollageFrameModels.kt`：相框包与分层装饰数据模型（`CollageFramePack`、`CollageFrameSpec`、背景/外框/头尾栏/装饰层枚举）与 `org.json` 解析器（纯 Kotlin/Android JSON，可单测）。
- `FramePackRepository.kt`：统一扫描内置 `assets/collage/frames/` 与本地 `filesDir/collage/frames/`，管理包列表、纹理 Bitmap 缓存（LRU）、增删热刷新。
- `FramePackInstaller.kt`：`.zip` 安全校验（Zip-Slip、大小/文件数上限、manifest 校验）与原子安装/卸载。
- `RemoteFrameCatalogSource.kt`：服务端相框库接口、数据模型与当前占位实现。
- `CollageCanvasDrawer.kt`：统一 Android `Canvas` 渲染引擎（背景材质/波点/网格、外框与斜面卡纸、照片格裁切与变换、齿孔/双线/角标/贴纸/9-slice、刊头与底栏排版），预览与导出 100% 复用。
- `CollageExporter.kt`：高分辨率源图加载（兼容 CR3 与 `PhotoEdits`）、分步合成、JPEG 写入 `Pictures/CR3相册`。

### 7.2 UI 交互层 `com.dcimgallery.raw.ui.collage`
- `CollageViewModel.kt`（或作为轻量 Session 控制器由 `AppRoot` 托管）：管理当前拼图照片列表、源图预览加载、布局/相框/比例/间距/圆角状态、单格变换与交换、导出状态。
- `CollageEditorScreen.kt`：全屏暗房拼图编辑页（5 层布局、4 Tab Dock、分类相框面板、手势画布与单格快捷浮条）。
- `FramePackManagerSheet.kt`：相框包管理底部弹窗（在线相框库占位区 + 本地 `.zip` 导入 + 已安装外部包列表与卸载）。

### 7.3 现有文件最小改动点
- `app/src/main/java/com/dcimgallery/raw/ui/GridScreen.kt`：多选态底部浮出液态玻璃操作条（`拼图 (N)` + `删除`），右上角选中标改为序标 `1..9`。
- `app/src/main/java/com/dcimgallery/raw/ui/AppRoot.kt`：接入拼图编辑页全屏路由与旧版写权限回调。
- `app/src/main/java/com/dcimgallery/raw/MainViewModel.kt`：保证拖拽多选保序（`LinkedHashSet`），提供进入拼图所需的 `PhotoEntity` 列表与 `PhotoEdits` 快照读取。
- `app/src/main/assets/collage/frames/builtin/manifest.json`：14 款首发内置相框声明配置。

---

## 8. 错误处理与边界场景

| 场景 | 处理策略 |
| --- | --- |
| 选中含视频 | 自动过滤视频；有效照片 2–9 张则进入拼图并 Toast 提示跳过数量；有效照片 `< 2` 张则禁用按钮并提示 |
| 选中 > 9 张 | 多选照常支持批量删除，拼图按钮置灰并提示“最多支持 9 张照片拼图” |
| CR3 RAW 解码较慢 | 拼图页先即时显示内嵌预览缩略图保证秒开，后台异步升级为高清预览；导出时等待完整解码 |
| 外部 `.zip` 相框包损坏/恶意路径 | `FramePackInstaller` 拦截并清理临时目录，弹窗/Toast 明确提示失败原因，不影响已有相框 |
| 扩展包声明高版本 `minEngineVersion` | 安装时明确拒绝并提示“需要更新应用版本以使用此相框包” |
| 导出过程内存紧张 | 逐张解码、缩放至格内目标尺寸后立即绘制并 `recycle()`；长图自动限高/限宽 `12000px` |
| 编辑未保存返回 | 若用户修改过布局/相框/构图，点返回弹二次确认（沿用 `PhotoActionSheet` 暗房样式） |

---

## 9. 验证与测试策略

1. **JVM 单元测试（`app/src/test`）**：
   - 模板几何校验：验证 2–9 张全部 41 套模板槽位数量等于张数、所有归一化矩形在 `[0,1]` 内且互不越界重叠。
   - `manifest.json` 解析与边界测试：验证内置 14 款相框 JSON 解析正确、缺失可选字段走默认值、未知 ornament type 安全跳过。
   - `FramePackInstaller` 安全测试：验证正常 `.zip` 原子安装与卸载、Zip-Slip (`../evil`) 拦截、超大包拦截、损坏 JSON 拦截。
2. **Android 集成与实机/构建验证**：
   - `./gradlew :app:testDebugUnitTest :app:assembleDebug` 全部通过。
   - 覆盖多选入口（照片页 + 相册页 + 含视频混选）、2–9 张全部网格与长图切换、14 款相框切换与间距/圆角调节、单格缩放/拖动/长按互换、导入本地 `.zip` 示例相框包热加载与卸载、高分辨率 JPEG 导出并在相册即时可见。
