# DcimRaw 滤镜设计稿

[打开可交互原型](prototype.html) · [查看主设计稿](screens/design.png) · [查看手机画面](screens/mobile.png)

在统一工具菜单里加入「滤镜」，点缩略图即看当前照片套色，拖动强度滑杆完成调整。首版采用本地风格库，延续 DcimRaw 的浅灰画布、白色面板和墨青选中态，并复用编辑会话的顶栏。原型初始打开「柔光胶片 · 70」，右侧可切换四种审稿场景和深色外观。

## 像素蛋糕移动版交互拆解

在安卓手机上实测像素蛋糕 2.8.1（版本号 20801005，包名 `com.xiangtian.pixcake`）。测试使用自制色卡，覆盖选中、浏览分类、强度范围、换滤镜、撤销、对比、清除、面板确认与取消。

| 观察点 | 真机结果 |
| --- | --- |
| 滤镜入口 | 编辑底栏有独立「滤镜」，旁边还有「预设」和「调色」。进入滤镜后打开独立面板，底部可在「Pro滤镜」和「经典滤镜」之间切换。每个页签都有一行横滑分类和一行风格封面。 |
| 选中与浏览 | 经典滤镜点选后，封面描边、画布更新，出现「程度」滑杆。点另一个分类时，现有效果和读数保持，列表换成新分类。部分未下载项会出现下载标识。［[经典滤镜 · 70](evidence/pixcake-classic-70.png)］ |
| 强度与记忆 | 经典样本「新中式」首次为 70，实际拖到两端可达 0 和 100。先调至 31，再切「成长纪实」，切回「新中式」仍为 31。Pro 样本「富士CC」首次为 100，实测范围 0–200。［[切回经典滤镜 · 31](evidence/pixcake-classic-31.png) · [Pro 滤镜 · 200](evidence/pixcake-pro-200.png)］ |
| 对比与清除 | 按住画面右下的对比图标显示原图，松手恢复。对比期间强度和选中仍显示。经典强度到 0 时仍有选中框。点击分类行左侧的禁用图标清除滤镜，滑杆随之隐藏。［[按住对比](evidence/pixcake-hold-original.png)］ |
| 提交与撤销 | 面板内有撤销和重做。将强度从 0 拉至 100 后，撤销一步回到 0。底部 ✓ 回到编辑主界面，重新打开后仍选中同一款并保留读数。实测更改读数后点 ×，重新打开恢复进入时的读数。 |

官方 Android 色彩指南也描述了套用滤镜和通过滑杆调整效果。本稿中的入口和状态以对应版本的真机实测为准。［[像素蛋糕 Android 官方色彩指南](https://wiki.pixcakeai.com/guide/16947.html#滤镜)］

### 安装包静态证据

REA 对同一手机拉取的 APK 做了归档检查。证据 ID 为 `ev_ba198e62dfdceab61f25a9fd2bf4e273b8809afbabb0d6916302f17c5d9aca3c`，APK SHA-256 为 `81b36d0e97fa24e9da792e27a9e837ce04d9278eec723ce26c2e4e78bbbd5c53`。

- `assets/EffectUIConfig/FilterConfig.json` 的随包经典目录包含分类、风格 ID、封面路径与 `defaultValue`。读取的七个不同风格默认值均为 70。「热门」重复引用分类里的同一风格 ID。
- 抽样的 `assets/effect/config/Filters/FT00000002/effect.json` 记录了滤镜资源路径与 `DefaultDegree: 70`。文件说明随包资源的配置。上表的强度范围、切换和对比行为来自真机操作。
- 已验证同一张照片在面板内切换风格的强度记忆。跨照片记忆、资源下载失败和 Pro 内部算法仍待验证。设计稿以经典滤镜的即时试色为参考。

## DcimRaw 界面与规则

| 场景 | 设计 |
| --- | --- |
| 入口 | 进入编辑时默认打开「滤镜」，它位于统一工具菜单首位。始终从同一菜单切换光线、滤镜及其他工具。面板标题行左边是当前工具，右边显示所用滤镜名。 |
| 未套用 | 「无滤镜」选中。首屏从「全部」开始。各分类把「无滤镜」放在首位。滑杆保留行高，禁用且数值为「—」，点选后照片位置稳定。旧编辑记录按未套用读入。 |
| 试色 | 左右浏览「全部／自然／胶片／黑白」。封面使用当前照片的相同构图，展示各风格的满强度效果。选中色框和角标用墨青色，辅助功能读出选中状态。当前分类没有已选款时，顶部仍显示已选名称，滑杆保留其强度。 |
| 强度 | 0–100 整数，首次套用从 70 起。同一张照片、同一次编辑会话内记住每款的最近强度。选另一款即替换，切回恢复该款读数。点正在使用的款式保持原值。强度 0 保留当前款式，继续拖动即可恢复。「无滤镜」清除滤镜，保留本次会话的试色记忆。 |
| 对比 | 复用画布右下「原图」按钮。按住显示未调色的原图，沿用当前裁切和旋转。松开、触摸取消或切后台时恢复。强度 0 和「无滤镜」均显示保留全局调色与蒙版的结果。 |
| 撤销与完成 | 选中、清除或一次滑杆拖动各记一步。撤销或重做同步恢复选中与强度。浏览分类、换工具或按住对比仅改变查看状态。顶部 ✓ 一起提交全部编辑，顶部 × 取消本次草稿，均回到照片预览。 |
| 首版范围 | 原型演示七款原创风格与一组强度。建议随 App 打包，让 RAW 和 JPEG 在离线编辑时使用相同入口与风格目录。AI 适配和多层滤镜留待后续评审。 |

### 布局与工程接入

- 面板目标高约 215dp，另计系统底部安全区。横向留白约 16dp，封面约 59dp，触控卡宽约 65dp。封面随屏幕宽度横滑，窄屏保持同一行。滑杆行保留整行触控区。系统大字号下优先保证文字、滑杆和工具菜单可达，再调节面板高度。深浅色使用现有主题变量。
- 入口对接 [EditorToolPicker](../../../app/src/main/java/com/dcimgallery/raw/ui/PorcelainEditor.kt)，编辑草稿、撤销、重做和原图按钮接续 [PhotoEditorScreen](../../../app/src/main/java/com/dcimgallery/raw/ui/PhotoEditorScreen.kt)。原型还可切到「光线」调整一条曝光滑杆，用来验证去滤镜后曝光依然存在。其余工具条目作为菜单布局参考。
- 建议在 `PhotoEdits` 增加可空滤镜字段，保存稳定滤镜 ID 与强度。每款的临时试色记忆随编辑会话结束清空，当前选中的 ID 与强度可随照片重新载入。复制调色参数时一并带上滤镜，继续按现有调色复制语义处理几何。
- 建议渲染顺序为解码 → 全局调色 → 局部蒙版 → 滤镜强度混合 → 几何输出。预览、缩略图和编辑后 JPEG 导出共用同一滤镜定义与混合规则。滤镜缩略图以当前裁切后的构图为基准，切换强度只更新主预览。以 [PhotoEditRender](../../../app/src/main/java/com/dcimgallery/raw/core/tone/PhotoEditRender.kt) 的导出通路与编辑预览入口共同验收。

### 审稿与验收重点

1. 打开编辑后在默认滤镜面板点柔光胶片，强度从 70 调到 30。换另一款、切换分类再回来，选中与读数能正确恢复。
2. 把强度拉到 0，检查仍有选中框。点「无滤镜」检查清除效果，撤销一次应回到上一款的 0，再撤销回到拖动前的值。
3. 先调曝光再选滤镜。按住对比时暂时查看原图，松开恢复。点「无滤镜」后仍能看见曝光调整。
4. 检查取消、完成、重新编辑的行为，以及窄屏横滑、深色外观和键盘对比。Android 落地后另在真机核对 RAW/JPEG 预览与导出一致性。

## Android 实现与素材

APK 内置素材导出目录的 204 款独立 LUT。编辑器可以浏览全部、按来源切换，再按来源内分类筛选。「热门」复用 PixCake 的 7 款原表。预览、缩略图和导出使用同一套 3D LUT。渲染先应用全局和局部调整，然后进行三线性采样和强度混合，最后应用照片几何变换。

| 来源 | 独立 LUT |
| --- | ---: |
| PixCake | 92 |
| LUT Archive | 64 |
| ColorReps | 48 |

滤镜封面随横滑列表加载，当前照片最多缓存 32 张封面。解析后的 LUT 共用 16 MiB 缓存。二进制素材使用源表的 Float32 精度。PixCake 的 64³ 表保存为 RGB8，运行时精确恢复导出 Cube 的四位小数。

以下六款继续使用原有名称与保存 ID。曾选用已移除滤镜的编辑记录仍可打开，并保留其他调整。

| 滤镜 | 导出目录中的源素材 | 稳定 ID |
| --- | --- | --- |
| 柔光胶片 | LUT Archive · Soft Veil | `soft-film-v1` |
| 日光白 | LUT Archive · Airy Day | `daylight-v1` |
| 森林绿 | LUT Archive · Green Negative | `forest-v1` |
| 琥珀 | LUT Archive · Golden Film | `amber-v1` |
| 雾银 | LUT Archive · Mono Classic | `mist-silver-v1` |
| 银盐 | LUT Archive · Silver Gelatin | `silver-v1` |

滤镜及同次编辑的调整随照片无损保存，重新编辑时可继续调强度。编辑后 JPEG 导出和分享会把滤镜应用到输出文件。随包保留 [LUT Archive 的 MIT 许可](../../../app/src/main/assets/filters/LICENSE-LUT-Archive.txt)、PixCake 的来源说明，以及 ColorReps 的来源说明、使用指南和免责声明。

使用 `python3 scripts/bundle_filter_luts.py <LUT_Cube_导出目录>` 生成目录和资源。构建后加上 `--apk <APK 路径>`，可核对目录、全部二进制表、重复引用、来源说明及 APK 的实际文件清单。

审稿原型可离线打开，使用浏览器色彩变换模拟风格和强度，编辑状态保存在当前页面会话中。

演示照片使用内置 ImageGen 生成，资源为 [greenhouse.jpg](assets/greenhouse.jpg)。生成提示词如下。

> Use case: photorealistic-natural. Generate a single vertical 4:5 editorial photograph for a camera RAW color editor design demo. Young adult East Asian woman with chin-length straight black hair, quiet relaxed expression looking off camera, ivory crewneck and a rich brick-red quilted jacket, standing at the edge of an old greenhouse beside deep olive green foliage with a little pale blue sky visible through the glass and beige plaster architecture. Mid-length three-quarter portrait, face around 40 percent from top, with room above and below, head and shoulders readable in a square crop. Soft late afternoon side light, gentle shadows, natural skin texture, neutral true-to-life color grading and a balanced exposure, detailed fabric texture, shot on 50mm lens. Visually refined photography with good range of skin, red, green, blue and neutral colors to demonstrate color transforms. No text, watermark, logos, frames, typography or UI.
