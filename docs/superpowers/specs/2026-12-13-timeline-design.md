# 糖水片 · 时间轴功能设计规格

- **日期**：2026-12-13
- **分支**：`zwslife/时间轴`
- **交互原型**：[docs/design/timeline/index.html](../../design/timeline/index.html)（已在浏览器与移动端响应式验证，含浅色暖纸感与暗色两套模式）

---

## 1. 目标与核心定位

在底部悬浮导航栏新增独立的 **「时间轴」** Tab（与「照片」「相册」并列），将用户图库按拍摄时间与拍摄城市组织为**日级手账卡片流**，提供区别于「照片」平铺四列网格和「相册」分类归档的时光回顾体验。

### 已确认产品决策
1. **入口与定位**：底部 3-Tab 悬浮胶囊，顺序为 **「照片」｜「时间轴」｜「相册」**，右侧保留金色 `+` 新建相册按钮。
2. **内容形态**：按年/月吸顶分隔 + 左轨时间线 + 右侧日级手账卡片（自适应 1/2/3/4+ 图精选拼贴）；点图直达当天大图预览，点卡片标题栏或 `+N` 展开当天完整 4 列网格。
3. **位置粒度与无定位策略**：统一展示到**城市**级别，直接复用现有 Room `photo_cities` 离线城市索引；无 GPS 定位的照片（相机 RAW、视频、截图等）按日期保留在时间轴中，位置栏干净省略不占位。
4. **定位与筛选范围**：年/月吸顶分隔 + 右侧快速时间拖动定位条 + 顶部轻量「年份 / 热门城市」筛选胶囊。

---

## 2. 导航与视觉设计

详细视觉布局、色彩、间距、深浅色与交互状态以确认稿 [docs/design/timeline/index.html](../../design/timeline/index.html) 为准，关键规范如下：

### 2.1 底部 3-Tab 悬浮胶囊
- 复用 `AlbumsScreen.kt` 中的 `GalleryHomeTabs` 视觉体系（暖白/深灰磨砂胶囊 + 金色渐变滑块 `#FFE478 → #FFCE39`）。
- 首页路由状态从 `showsAlbums: Boolean` 升级为 `enum class HomeTab { Photos, Timeline, Albums }`。
- 单 Tab 尺寸调整为 `72dp × 48dp`（窄屏 `< 368dp` 时压缩至 `66dp × 48dp`），三项总宽约 `226dp`，与右侧 `58dp–60dp` 金色 `+` 按钮并排适配常见手机宽度。
- Tab 切换动效沿用 `AppRoot.kt` 现有 `AnimatedContent` 双向微位移 + 淡入淡出，方向由 `target.ordinal.compareTo(initial.ordinal)` 决定。
- 新增矢量图标 `app/src/main/res/drawable/album_timeline.xml`，注册到 `StudioSymbol.AlbumTimeline`。

### 2.2 时间轴主页布局
- **顶部栏**：左侧 `33sp` 大标题「时间轴」 + 右侧来源切换胶囊（复用 `AlbumSourceButton` 与 `GallerySourceMenu`，支持本机「自动」与 SAF「授权目录」）。
- **轻量筛选胶囊行**（单行横向可滚）：
  - 首位：**年份筛选胶囊**（默认「全部年份 ▾」，选中如「2026年 ▾」），点击弹出底部半屏列表（含「全部年份」及各年份对应的天数与照片数）。
  - 分隔竖线后：**城市筛选胶囊**（「全部」+ 当前年份/来源下按照片数量降序排列的已识别城市，附轻量数字计数），点击高亮选中，再次点击恢复全部。
- **定位权限引导横条**：当来源为本机且缺少 `ACCESS_MEDIA_LOCATION` 权限时，在筛选行下方展示温和的暖金提示条，点击调起系统权限请求；授权后自动收起并由 `PhotoCityIndex` 后台补齐城市记录。
- **主体列表（`LazyColumn`）**：
  - **年/月吸顶分隔（`stickyHeader`）**：左侧 `2026年 12月`，右侧摘要（有城市时显示 `N 天 · M 城`，无城市时显示 `N 天 · K 张`）。
  - **左侧时间轨**：日期数字（两位数，如 `13`）+ 星期（`周日`）+ 节点圆点（今天或同日跨 ≥ 2 城使用金色强调圆点，其余使用柔和灰点）+ 贯穿当月的细垂直线。
  - **右侧日级手账卡片**：
    - 抬头：日期（含「今天」金色小胶囊或「昨天」/「M月d日」）+ 右侧 `N 项 ›` 胶囊；仅当天存在已识别城市时，在日期下方展示带位置图标的城市行（如 `杭州` 或跨城 `杭州 · 上海`），无定位则直接省略该行。
    - 精选拼贴（最多取当天前 4 张）：
      - 1 张：单幅 `16:10` 宽图；
      - 2 张：左右等分双图；
      - 3 张：左主图 + 右侧上下双小图；
      - 4 张及以上：左主图 + 右上宽图 + 右下双小图，超出 4 张时在第四格叠半透明 `+N / 查看全部` 遮罩。
    - 每张缩略图按需叠加视频时长角标与收藏心形角标。

---

## 3. 数据模型、聚合与筛选架构

### 3.1 Room 数据查询（零 Schema 迁移）
不修改 `AppDatabase` 表结构（保持 `version = 9`），避免不必要的迁移风险：
- 在 `data/db/PhotoCityDao.kt` 新增轻量投影与只读查询：
  ```kotlin
  data class PhotoCityMapping(val uri: String, val city: String)

  @Query("""
      SELECT c.uri, c.city
      FROM photo_cities c
      JOIN photos p USING (uri, sizeBytes, lastModified)
      WHERE p.source = :source
        AND p.videoMimeType IS NULL
        AND c.city IS NOT NULL
        AND substr(p.uri, 1, length(:uriPrefix)) = :uriPrefix
  """)
  fun observeCities(source: String, uriPrefix: String): Flow<List<PhotoCityMapping>>
  ```
- 在 `data/repo/PhotoRepository.kt` 暴露 `internal fun photoCities(source: PhotoCitySource)`。
- 后台 `PhotoCityIndex` 补齐新记录、用户删除/改图或切换来源时，Room `Flow` 自动触发重算，时间轴实时刷新。

### 3.2 纯 Kotlin 时间轴聚合器（`data/scan/GalleryTimeline.kt`）
将分组、排序、筛选与展示文案格式化完全隔离在无 Android 依赖的纯 Kotlin 文件中，确保所有核心规则可由 JVM 单元测试直接覆盖：

```kotlin
internal data class TimelineDay(
    val date: LocalDate,
    val photos: List<PhotoEntity>,
    val cities: List<String>,          // 原始标准城市名（用于筛选与详情过滤）
    val displayCities: List<String>,   // 简洁展示名（如 "杭州市" -> "杭州"，境外原样保留）
    val highlight: Boolean,            // 今天或同日跨 >= 2 个城市
) {
    val covers: List<PhotoEntity> get() = photos.take(4)
    val extraCount: Int get() = (photos.size - 4).coerceAtLeast(0)
}

internal data class TimelineMonthSection(
    val yearMonth: YearMonth,
    val days: List<TimelineDay>,
    val photoCount: Int,
    val cityCount: Int,
)

internal data class TimelineYearOption(val year: Int, val dayCount: Int, val photoCount: Int)
internal data class TimelineCityOption(val city: String, val displayName: String, val photoCount: Int)

internal data class TimelineFilter(val year: Int? = null, val city: String? = null)

internal data class GalleryTimelineState(
    val sections: List<TimelineMonthSection> = emptyList(),
    val years: List<TimelineYearOption> = emptyList(),
    val cities: List<TimelineCityOption> = emptyList(),
    val filter: TimelineFilter = TimelineFilter(),
    val totalPhotoCount: Int = 0,
    val loadingCities: Boolean = false,
)
```

### 3.3 聚合与边界规则
1. **拍摄日期归属**：优先取 `photo.captureTimeMillis?.takeIf { it > 0L }`，缺失时回退 `photo.takenAt`，按 `ZoneId.systemDefault()` 转换为 `LocalDate`。对极端异常时间戳（`<= 0L`）统一归入固定兜底日期并排于列表末尾，不崩溃。
2. **城市展示规范**：
   - 同日照片存在多个城市时，按当天照片顺序（或拍摄先后）去重保留全部城市，如 `杭州 · 上海`。
   - 简洁名称规则：中文地级/直辖市以 `市` 结尾且长度 ≥ 3 时省略末尾 `市`（如 `杭州市` → `杭州`、`北京市` → `北京`），其他名称（如 `苏黎世`、`延边朝鲜族自治州`）原样展示。
3. **筛选联动规则**：
   - `years` 始终基于当前来源的全部照片统计。
   - `cities` 基于当前来源 + `selectedYear`（若已选）统计，按照片数降序、同数按中文/字母序排列。
   - 切换年份后，若此前选中的 `selectedCity` 在新年份下无照片，自动重置 `selectedCity = null`。
   - **选定城市后的节点内容**：仅保留包含该城市的日期节点，且节点内仅包含匹配该城市的照片（确保卡片计数、点图预览与点卡详情三处数量 100% 一致）。
   - 切换照片来源（本机 ↔ 授权目录）时自动重置筛选条件并回到顶部。

---

## 4. 页面交互与组件拆分

### 4.1 二级详情与直达大图预览
- 在 `data/scan/GalleryAlbums.kt` 的 `AlbumFilter` 扩展：
  ```kotlin
  data class TimelineDay(
      val date: LocalDate,
      val cityFilter: String?,
      override val title: String,
      val subtitle: String? = null,
  ) : AlbumFilter
  ```
- **点卡片标题栏或 `+N`**：调用 `viewModel.selectAlbum(AlbumFilter.TimelineDay(...))`，复用现有 `GridScreen` 详情模式展示该日全部照片（天然支持多选、收藏、删除、拼图与返回）。`MainViewModel.observeGalleryContent()` 在处理 `AlbumFilter.TimelineDay` 时结合 `sourcePhotos` 与当前 `photoCityMap` 同时按日期与 `cityFilter`（若非空）过滤，保证详情网格与卡片计数完全一致。返回时退出详情，恢复时间轴原滚动位置。
- **点卡片内具体缩略图**：在 `MainViewModel` / `AppRoot` 支持 `openTimelinePhoto(filter, uri)`：以该 `TimelineDay` 作为预览集合上下文打开 `PhotoPagerScreen`（左右滑动仅在该日照片内切换，收藏/删除实时反映到时间轴），并在关闭大图预览时直接回到时间轴原滚动位置，不中途停留或闪现二级网格页。

### 4.2 新增与修改文件规划

| 文件 | 变更类型 | 职责边界 |
| --- | --- | --- |
| `data/db/PhotoCityDao.kt` | 修改 | 新增 `PhotoCityMapping` 与 `observeCities()` 只读查询 |
| `data/repo/PhotoRepository.kt` | 修改 | 暴露 `photoCities(source)` |
| `data/scan/GalleryTimeline.kt` | 新增 | 纯 Kotlin 时间轴聚合、筛选、年份/城市统计与格式化 |
| `data/scan/GalleryAlbums.kt` | 修改 | 扩展 `AlbumFilter.TimelineDay` 与过滤逻辑 |
| `MainViewModel.kt` | 修改 | 组合 `sourcePhotos + photoCities + timelineFilter` 输出 `timelineState`；支持 `setTimelineYear`、`setTimelineCity`、`resetTimelineFilters`、`openTimelinePhoto` |
| `ui/TimelineScreen.kt` | 新增 | 时间轴主页面（顶栏、筛选胶囊行、年份选择弹窗、定位引导条、`LazyColumn` 吸顶列表、空态） |
| `ui/TimelineCard.kt` | 新增 | 左轨时间线节点、日级手账卡片与 1/2/3/4+ 自适应拼贴组件 |
| `ui/TimelineFastScroller.kt` | 新增 | 适配 `LazyListState` 的右侧快速时间定位条（含 `systemGestureExclusion` 与年月浮层气泡） |
| `ui/AlbumsScreen.kt` | 修改 | `GalleryHomeTabs` 升级为 3-Tab（`HomeTab` 枚举）并适配紧凑宽度 |
| `ui/AppRoot.kt` | 修改 | 接入 `HomeTab` 路由切换、`TimelineScreen` 挂载、直达大图返回状态与详情网格返回 |
| `ui/StudioUi.kt` + `res/drawable/album_timeline.xml` | 修改/新增 | 新增时间轴 Tab 矢量图标 |
| `app/src/test/.../GalleryTimelineTest.kt` | 新增 | 时间轴纯逻辑完整单元测试 |

### 4.3 性能与稳定性约束
- **后台聚合**：时间轴聚合在 `MainViewModel` 的 `flowOn(Dispatchers.Default)` 中执行，`TimelineScreen` 仅消费不可变状态，不在组合阶段做全量分组或排序。
- **稳定 Key**：`LazyColumn` 使用稳定 key（`"month-${ym}"`、`"day-${date}"`），避免增删照片或后台城市索引补齐时列表跳动。
- **缩略图复用**：手账卡片缩略图复用 `galleryThumbnail` / `quickThumbnail`、按控件宽度走 `GalleryThumbnail.bucket` 分档尺寸，并绑定 `galleryPhotoRevision`，防止编辑后显示旧帧或过度解码。
- **边缘手势防冲突**：右侧快速时间定位条严格设置 `systemGestureExclusion`，拖动时禁用 `LazyColumn` 自身滚动，避免与 Android 系统返回手势冲突。

---

## 5. 验证与交付范围

1. **JVM 单元测试**：运行 `gradle --offline :app:testDebugUnitTest --tests '*GalleryTimelineTest'` 与全量 `:app:testDebugUnitTest`，验证聚合、时区归属、城市简写、无定位保留、筛选联动与边界数据。
2. **构建与主机脚本**：运行 `gradle --offline :app:assembleDebug` 与 `python3 scripts/verify_host_checks.py`。
3. **模拟器 / 真机验证**：
   - 3-Tab 悬浮胶囊切换与窄屏布局、浅色/暗色主题；
   - 年/月吸顶、右侧快速定位条拖动与年月气泡同步；
   - 年份/城市组合筛选、空态重置、切换来源重置；
   - 点图直达预览（左右翻页、收藏、返回不闪二级网格）与点卡展开全天网格（多选、删除、拼图联动）；
   - 缺失与授予 `ACCESS_MEDIA_LOCATION` 权限时的降级与增量补齐表现。
