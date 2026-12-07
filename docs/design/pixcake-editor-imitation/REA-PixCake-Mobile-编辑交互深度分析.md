# 像素蛋糕移动端（PixCake Android v2.9.0-78）编辑交互 REA 深度分析

> [!NOTE]
> 本文档基于对官网发布的 Android 客户端安装包 `PixCake-v2.9.0-78.apk` 的只读静态逆向分析（REA + `aapt2` 资源/布局树解析 + `dexdump` 字节码分析）。所有结论均严格区分**直接观察证据**、**结构推断**与**未观测未知项**；样本全程未运行，不宣称动态运行时行为。

## 1. 分析样本与 REA 证据索引

| 项目 | 观测值 |
| --- | --- |
| 来源 | 官网软件接口 `https://api.pixcakeai.com/v1/web/software/info` (`app_type=110`) |
| 安装包 | `PixCake-v2.9.0-78.apk`（770,896,057 字节，约 735 MiB） |
| SHA-256 | `a05eb4d21c196a8871db4610467e377cea1f64c5be81448d2cf581593c35b4d1` |
| 包名 / 版本 | `com.xiangtian.pixcake` / `versionName=2.9.0` (`versionCode=20900078`) |
| SDK 声明 | `minSdk=28`（Android 9.0），`targetSdk=34`，`compileSdk=35` |
| 技术栈 | 原生 Android（Kotlin + XML DataBinding + ViewPager2/RecyclerView + 自定义 View + `libPixCookNative.so` 97.1 MB）；编辑页采用自研 Block 框架（`com.truesight.blockframework`）+ `panel/reborn` 新一代面板体系 |
| 包体规模 | 7,155 个 ZIP 条目（6,789 节点），6 个 DEX（约 52,584 类），913 个布局 XML，2,379 个 assets |

| REA 操作 | Evidence ID / 说明 |
| --- | --- |
| `rea inspect-artifact`（摘要视图） | `ev_0e1d8caabc7145977deb7b29d7e868ac344cd3e38827ec16717c249049652883` |
| `inspect_artifact` 父证据 | `ev_821914f8ab13679f80b0430ecc9a3a0aedeb7c246097650c6c28123928aa542b` |
| 容器成员盘点证据 | `ev_4d3549059251f7ae665f6f29f6f85b1f2d924905e17c9457a4baebac36df1bf0` |
| `rea inspect-apk-signature` | 受单文件 512 MiB 上限约束（`resource_constraint`，包体 735 MiB），签名校验未执行 |

---

## 2. 核心发现：为什么移动端像素蛋糕的编辑交互体验好？

通过对 `activity_edit`（`res/l-O.xml`）及 `com.xiangtian.pixcake.ui.edit.*` 模块的完整拆解，像素蛋糕移动端之所以「流畅、顺手、不遮图、切换快」，核心在于 **6 个精准的交互架构设计**：

### 2.1 六层垂直空间模型（画面优先，控件轻悬浮）

`activity_edit`（根背景纯黑 `#000000`）自顶向下 / 由底向上通过 `ConstraintLayout` 锚定为 6 层：

```mermaid
flowchart TD
    L1["1. 顶栏 EditToolbarView (50dp)\n常态: 返回 | 撤销·重做·更多·去创意·导出\n房间态: × | 还原·确定"]
    L2["2. 全屏画布 flCanvas (铺满底层)\nGLBaseView + FaceFrameOverlay + CanvasOverlay + CropView"]
    L3["3. 上下文浮条 flContextualToolHost (32dp)\n左: 局部撤回重做 / 作用域胶囊(全图▾) | 右: 44dp 按住对比"]
    L4["4. 可收起胶片带 clImageBar (72dp)\n收起: 左下 44dp 堆叠卡片 ↔ 展开: 56dp 圆角缩略图条"]
    L5["5. 半透明悬浮参数层 flPanelFloatingHost (#99000000)\n当前选中项的单行/堆叠滑杆，浮在画布下缘不挤压画布"]
    L6["6. 底部固定导航宿 clBottomHost (#000000)\n二级功能图标条(77dp) / 一级主分类栏(62dp) / 底部子分类栏"]

    L1 --- L2
    L2 --- L3
    L3 --- L4
    L4 --- L5
    L5 --- L6
```

**实测尺寸规范（直接来自 `resources.arsc`）：**

| 资源名 | 实测值 | 作用 |
| --- | --- | --- |
| `edit_toolbar_height` | `50dp` | 顶部操作栏高度 |
| `edit_canvas_control_height` | `32dp` | 画布下缘上下文浮条高度（对比按钮触控区 `44×44dp`） |
| `edit_image_bar_height` | `72dp` | 底部项目胶片带容器高度（展开条高 `56dp`，单卡 `44×56dp`，图 `40×40dp`） |
| `edit_primary_tab_height` | `62dp` | 最底层一级主菜单高度 |
| `edit_icon_function_item_width` / `height` | `70dp × 77dp` | 图标功能单元尺寸（图标 `32dp` + 文字 `14dp` + 已改圆点 `3dp`） |
| `edit_panel_bottom_tab_height` | `66dp` | 弹出式二级面板底部 Tab 栏高度 |
| `edit_panel_header_title_height` | `48dp` | 二级面板头部标题/内联 Tab 高度 |
| `edit_row_padding_vertical` | `4dp` | 单行滑杆垂直内边距 |

### 2.2 三级渐进式面板 + 悬浮滑杆（`BottomPanelLevel` & `SecondaryPanelPlacement`）

DEX 枚举实证：
- `BottomPanelLevel` = `MAIN` / `PRIMARY` / `SECONDARY`
- `SecondaryPanelRenderMode` = `DEFAULT` / `OPTION_BAR` / `CATEGORY_TABS`
- `SecondaryPanelPlacement` = `CONTENT` / `FLOATING`

**交互流转机制：**
1. **一级态（`MAIN` / `PRIMARY`）**：底部固定 `62dp` 主分类 Dock（如 `PRESET` 预设、`PALETTE` 色彩、`FILTER` 滤镜、`PORTRAIT` 人像、`TRANSFORM` 构图等），上方可展开一级功能图标行（`EditPrimaryCategoryFragment`，`77dp`）。
2. **二级态（`SECONDARY`）**：进入某主类（例如「色彩」）后：
   - 底部 `clBottomHost` 展示横向滚动的功能图标条（`EditSecondaryPanelFragment`，`rvSecondaryContent`）+ 底部导航栏 `EditPanelBottomBarView`（含 `×`/`取消`、横向子分类 Tab 与已编辑指示点、`✓`/`确认`）。
   - **关键杀手锏——`flPanelFloatingHost`（`#99000000` 半透明悬浮层）**：当点选某参数图标（如曝光、高光、饱和度或 HSL 单色），对应滑杆（`layout_edit_secondary_panel_floating`）**直接悬浮在二级图标行正上方**，而不是把图标行隐藏或替换成一张高大的不透明白/黑面板。
   - **收益**：用户左手/单手拇指在下方横滑点选 `曝光 → 高光 → 阴影 → 色温`，上方悬浮滑杆瞬间切换，**零「返回再点下一项」的折返成本**，同时画布始终保持最大可视面积。
3. **展开式复合滑杆（`edit_seekbar_expand_group` + `bottom_popup_item_seekbar`）**：
   - 主滑杆采用超紧凑单行布局：左 `62dp` 标题 + 中 `32dp` `RangeSeekBar` + 右 `32dp` 数值 + 可选 `16dp` 展开箭头 `iv_arrow`。
   - 对具有附属参数的工具（如暗角、颗粒、锐化），点击右侧箭头向上气泡展开子滑杆组（`rv_children_model` + 指向箭头 `iv_group_arrow`），默认不占屏，需要精调时一键展开。

### 2.3 画布上下文浮条与「作用域一体化」蒙版交互

从 `layout_edit_contextual_tool_content`（`res/ken.xml`）与 `layout_edit_contextual_tool_canvas_controls`（`res/VKG.xml`）可见，`flContextualToolHost` 悬浮在画布底缘上方，动态响应 `CanvasKind`（`PRIMARY` / `EFFECT` / `TRANSFORM_ROOM` / `MANUAL` / `STICKER` / `HISTORY`）：

1. **右侧固定对比按钮（`btnCompare`，`44×44dp`）**：紧贴画布右下角（操作区上方），按住看原图，松手恢复。
2. **左侧上下文作用域胶囊（`llSelector` + `SelectorType`: `PALETTE` / `PORTRAIT` / `CLOTHES`）**：
   - 在调色模式下显示当前作用域（默认「全图 ▾」，切换到蒙版后显示「主体 ▾」「天空 ▾」「自定义 ▾」等）。
   - 点击胶囊就地弹出 `226dp` 宽的 `popup_mask_list`（`MaskListPopupController`）：顶部为「全图调色」，中间为已有局部蒙版列表（带 `32dp` 蒙版缩略图、标题、副标题、选中对勾），底部固定 `52dp`「`+ 添加蒙版`」。
   - **设计精髓**：切换蒙版作用域后，底部**直接复用全套调色工具栏**，局部调色与全局调色零心智割裂。
3. **房间/手绘模式自动切换左侧撤回重做（`llUndoRedo` + `UndoRedoSource`: `MANUAL` / `ROOM`）**：
   - 进入画笔/液化/构图房间时，画布左下角直接提供 `32dp` 局部撤回/重做按钮，无需把手移到手机最顶部！

### 2.4 「房间事务」历史机制（`EditRoomHistoryStore`）

字节码中存在完整的房间历史事务引擎（`EditRoomHistoryStore`、`KeepStrategy`、`RollbackStrategy`、`[ROOM-ENTER]` / `[ROOM-REBASE]` / `[ROOM-CANCEL]`）：
- **普通调色（实时流）**：滑杆拖动即生效，松手记入主历史栈，顶栏保持 `toolbarNormal`（返回 / 撤销 / 重做 / 更多 / 导出）。
- **独立工具房（构图裁切、蒙版范围、手动画笔等）**：进入房间时顶栏切换为 `layout_edit_toolbar_tool`（左 `×`、右 `还原` + `确定`）；房内允许反复试错、局部撤回，点 `确定` 时 rebase 为一条干净的主历史记录，点 `×` 时按 `RollbackStrategy` 完整回滚，不影响进入前的其他调色。

### 2.5 高级控件微交互（字节码实证）

| 控件 | 类名与布局 | REA 实证交互细节 |
| --- | --- | --- |
| 专业滑杆 | `com.xiangtian.pxwidget.seekbar.RangeSeekBar` | ① 4 种模式 `SliderType`: `TWOWAY`（中点零位双向填色）、`NORMAL`、`AMOUNT`、`STEP`；<br>② **轻点微调**：`handlePureClick` 存在 `singleTapIncrementDelta`，轻点滑轨左右按最小步长微调而非瞬间跳位；<br>③ **双击复位**：内建 `GestureDetector` 支持双击恢复默认值，并配有首次引导气泡 `popup_slider_reset_guide`（「试试双击恢复默认值」）；<br>④ **色彩渐变轨道**：`PaletteFactory` 为 8 色 HSL（`#e51a1a` 红、`#e66719` 橙、`#d5d558` 黄、`#4cdf4a` 绿、`#32d3db` 浅绿、`#2f4cee` 蓝、`#8827c6` 紫、`#e51ad0` 洋红）配置色相/饱和/明度渐变轨。 |
| 旋转/透视刻度尺 | `ScaleRulerView` (`bottom_popup_item_rotate`) | ① 高 `46dp`，上方居中 `14dp` 实时一位小数读数（`0.0°`）；<br>② 激活中心针为品牌黄 `#FFE050`，其余刻度 `#FF4B4B4B`，两侧边缘透明度渐隐（`setAlphaConfiguration`）；<br>③ `Scroller` 惯性滚动 + `setRoundValueToTick` 刻度对齐 + `VibrationEffect.createOneShot` 逐格震动；<br>④ `setOnDoubleClickListener` 支持双击归零。 |
| 功能项已改指示 | `EditIconFunctionItemView` (`view_edit_icon_function_item`) | 每个 `70×77dp` 图标正下方预留 `3dp` 圆点 `vIconFunctionEditedDot`，凡当前参数 ≠ 默认值即点亮，一眼识别已调整项；底部子分类 Tab 同样带 `3dp` 已改圆点 `edit_panel_header_tab_edited_dot`。 |
| 缩放防遮挡 | `EditGestureOverlayLogicBlock` | 监听 `GLBaseView.setOnCanvasScaleGestureListener`，双指缩放/平移查看细节时调用 `applyHidden` 自动淡出悬浮控件与浮条，松手后平滑恢复（`forceRestore`）。 |
| 滤镜面板 | `bottom_popup_item_filter_panel` + `FilterConfig.json` | 顶行左置固定 `20dp`「清除/无滤镜」按钮 + 竖分割线 + 横向分类 Tab；下方 `80dp` 缩略图横排，选中后上方浮出强度滑杆（默认强度多为 `70`）。 |
| 胶片缩略图带 | `ImageBarBlock` (`layout_block_bottom_image_bar`) | 收起态为左下 `44×44dp` 堆叠卡片（显示当前图与后两张叠影）；展开态为 `56dp` 圆角胶片带，含 `40×40dp` 方图、`RAW` 角标、`3dp` 已修点、左 `+` 导入、右收起。 |

### 2.6 `PaletteFactory` 调色信息架构（DEX 实证）

`PaletteFactory` 将色彩模块按作用域（`PALETTE_COMMON` / `PALETTE_MAIN_BODY` / `PALETTE_BACKGROUND`）与能力分为以下子项：
- **光影 (`light_adjust_cate`, `OPTION_BAR`)**：曝光、对比度、高光、阴影、白色、黑色
- **色彩 (`palette_color`)**：白平衡预设 (`palette_white_balance_preset`)、色温、色调、自然饱和度 (`palette_vibrance`)、饱和度 (`palette_saturation`)、褪色 (`palette_fade`)、HSL（8 色 × 色相/饱和度/明度）、色彩分级（阴影/中间调/高光/全局）
- **质感与效果**：纹理/清晰度/去朦胧 (`palette_texture`)、暗角 (`palette_vignette`)、颗粒 (`grain`：强度/大小/粗糙度/色彩/高光/中间调/阴影)
- **细节**：锐化 (`palette_sharpen` + `detail_masking`)、降噪 (`palette_noise_reduction`)
- **滤镜 (`filter`)**：分类 Tab + 缩略图横排 + 强度滑杆

---

## 3. 局限与未观测项（Unknowns）

1. 本次分析为纯静态只读分析，未在真机启动 `com.xiangtian.pixcake`，因此动效精确曲线（缓动参数）、各动画毫秒值与实时震动强度等级属于推断或待实机校准项。
2. `com.xiangtian.pixcake` 内含云端 AI 工具箱、商业人像精修（液化/美妆/服装/消除笔）、账号计费与联机拍摄等复杂商业模块；这些不属于 DcimRaw 本地 RAW 看图修图的产品范围，在模仿设计稿中已做克制裁剪。
