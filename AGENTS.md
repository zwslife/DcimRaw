# 糖水片 Android 项目协作指南

本文件适用于整个仓库。用中文沟通，代码沿用附近的 Kotlin、Compose 或 C++ 风格。用户本轮明确的行为和验收要求优先于历史原型。这里记录可复用的工程经验，版本进度、截图、临时链接与遗留问题放在[交接文档](docs/交互优化交接.md)。

## 开工前

- 先看 `git status --short --branch --untracked-files=all` 和相关差异。此项目常在多个 worktree 开发。保留其他人的修改，交接时一起清点未跟踪的源码、资源和测试。仅传 `git diff` 会遗漏新文件。
- 核对最新 main 时先执行 `git fetch origin main`，再用 `git rev-list --left-right --count HEAD...origin/main` 查看本分支独有、远端独有的提交数。无法联网时说明比较的是本地记录。查询同步状态本身不需要合并或变基。
- 用户要求先设计时，先交付可在手机上操作的原型。进入开发阶段后，以确认过的设计与最新反馈为准，保留未要求变动的手势。原型位于 [docs/design](docs/design/)，UI 在 Android 上用 Compose 实现。

## 代码入口

应用模块为 `app`，包名 `com.dcimgallery.raw`。下表路径相对 [Kotlin 源码根目录](app/src/main/java/com/dcimgallery/raw/)。

| 主题 | 从这里读起 |
| --- | --- |
| 页面切换、系统确认和用户决定 | `ui/AppRoot.kt`、`MainViewModel.kt` |
| 图库、相册、目录和持久化 | `ui/GridScreen.kt`、`ui/AlbumsScreen.kt`、`ui/CreateAlbumScreen.kt`、`data/scan/GalleryAlbums.kt`、`data/db/`、`data/repo/` |
| 单张预览、双指手势、快删 | `ui/PhotoPagerScreen.kt`、`ui/EditorImageGestures.kt`、`ui/QuickSortScreen.kt`、`ui/QuickSortSession.kt`、`ui/TicketPainter.kt` |
| 缩略图、原图、拍摄信息 | `core/coil/GalleryThumbnail.kt`、`core/raw/RawDecodeRepository.kt`、`core/exif/ExifReader.kt` |
| 编辑、相框、拼图 | `ui/PhotoEditorScreen.kt`、`ui/EditorNavigation.kt`、`core/tone/`、`core/geometry/`、`core/frame/`、`core/collage/`。原生解码和调色见 [app/src/main/cpp](app/src/main/cpp/) |

## 构建与检查

以 [app/build.gradle.kts](app/build.gradle.kts) 为准。当前为 JDK 17、Gradle 8.9、SDK 34、NDK 26.3.11579264、CMake 3.22.1，最低 API 26，只打包 arm64-v8a。当前仓库没有 Gradle Wrapper。worktree 可能没有被忽略的 `toolchain`，可把环境变量 `TOOLCHAIN` 指向主工作区的工具链绝对路径。

在仓库根目录运行。下面的 JDK 路径适用于项目提供的 macOS 工具链。其他环境改用本机 JDK 17。离线构建依赖已有缓存。

```sh
export TOOLCHAIN="${TOOLCHAIN:-$PWD/toolchain}"
export JAVA_HOME="$TOOLCHAIN/jdk/jdk-17.0.21+9/Contents/Home"
export ANDROID_HOME="$TOOLCHAIN/android-sdk"
export GRADLE_USER_HOME="$TOOLCHAIN/gradle-home"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$TOOLCHAIN/gradle-8.9/bin:$PATH"

gradle --offline :app:assembleDebug :app:testDebugUnitTest
gradle --offline :app:testDebugUnitTest --tests '*QuickSortSessionTest'
python3 scripts/verify_host_checks.py
```

- 按改动选择验证范围。主机脚本使用 Gradle 缓存编译纯 Kotlin 源码。调整编辑器标签、相框模型或滤镜目录时，同步核对脚本依赖和真实行为断言。分离纯数据与 Android 读写逻辑，避免让主机测试依赖设备。
- 调整 Room 时增加显式迁移，更新 [数据库核验脚本](scripts/verify_gallery_database.py)。先运行 `gradle --offline :app:kspReleaseKotlin` 生成对应版本的 Room 实现，再运行 `python3 scripts/verify_gallery_database.py`。同时检查已有数据保留、表结构、索引和真实升级路径。
- `:app:compileDebugAndroidTestKotlin` 只编译设备测试。报告时分别写明 JVM 单测、主机脚本、模拟器操作、真机测试的实际范围。

## 图库与照片数据

- 相册按来源隔离，按 URI 和选图顺序记录成员。自建相册直接放在「常用」顶部。「目录」与「常用」共用卡片样式。覆盖命名、空白与重名、选择照片、退回修改、取消、保存后定位和重启。切换照片与相册时保留双向位移与淡入淡出。
- 城市索引保存在 Room，图库启动后按授权后台补齐。文件版本一致时复用已识别及无城市的记录。检查增量行为时比较数据库重启前后的行，并验证改图、删图和切换来源。
- 相册索引可能在重扫或回收站操作期间暂时缺行。扫描取消、授权失效、目录不可读时保留旧记录。照片恢复后若 URI 改变，同步更新成员引用。
- 原片、非破坏性编辑、导出副本分开处理。删除只在确认及系统授权成功后反映到图库。拒绝、撤销、部分失败和恢复用独立测试副本验证。避免在日志、截图或提交中暴露用户相片、真实路径及定位信息。

- 相册封面按各自的落位时刻交给网格。首行请求要跨转场和滚动状态保持稳定。复测时在展开后立刻拖动，再反向滑回，逐帧看后三张小图是否闪白、重影或变糊。

## 快删和性能经验

- 左滑收藏，右滑待删除，上滑暂放到顶部，下滑按后进先出取回。上下滑不写决定历史。从中间进入也能取回前面的照片。最后一张处理后先取回暂放项，再显示汇总。快删右滑和票根删除按钮都只标记，退出前可撤销。退出时批量追加收藏，待删项直接走移入最近删除的流程，跳过应用确认和管理媒体引导，保留系统授权。普通删除和彻底删除仍需应用确认。
- 松手达到阈值就把操作权交给下一张。让飞出票根独立旋转，保留剩余位移，使每一层连续上浮、变亮和补入。避免用全局动画锁吞掉下一次按下。撤销按手势确认顺序逆序恢复，考虑动画未结束时撤销。
- 双指进出时保持同一张照片可见，连续插值大图和票面之间的裁剪区域。纸张和控件分开处理透明度。复用 Canvas 画笔时显式重设 alpha、shader 和 colorFilter，防止票纸透明度导致照片发白。
- 用 URI 稳定卡片身份，缓存区分文件版本、编辑版本、输出尺寸。只给当前票加载原图，翻动中复用预览。命中 768 px 缩略图仍要补高清图。后台解码、限制显示位图与缓存内存、取消过期任务，防止旧请求覆盖新照片。避免每张票都驱动底层大图翻页或解码整个堆栈。
- 视频票根复用大图页播放器。只给当前票绑定播放表面，播放与滑动共用手势判定，松手确认轻点后再切换播放。换票、撤销、退后台与双指退出需核对画面和音频焦点。用横竖视频与照片混排测试。
- EXIF 复用详情页数据，按照片隔离，缺失字段直接省略。验证已调色、裁剪、旋转和带相框照片，防止回退到未编辑帧。

## 视觉、交互与交付

1. 用 `adb devices -l` 确认目标。优先使用 arm64 手机系统镜像或真机。多设备时加 `adb -s <serial>`。本项目测试过 Android 14 手机镜像，电视镜像无法代表手机布局。
2. 拍摄静止、半拖、释放、回弹、连续操作和退出画面。用录屏慢放检查中间帧。快删至少试连续左、右、左滑与逆序撤销，快速上下往返，双指进出，系统返回和取消删除。清晰度用带小字或细线的高分辨率样本，从其他照片滑入，再离开取回对照。
3. 性能比较保持机型、分辨率、素材、起点和手势一致，说明缓存状态。先 `adb shell dumpsys gfxinfo com.dcimgallery.raw reset`，操作后采集 `adb shell dumpsys gfxinfo com.dcimgallery.raw framestats`。帧耗时、请求次数和实际解码次数分别验证。模拟器数据不代表真机流畅度。
4. 正式包沿用项目签名，见[正式构建说明](publishing/vivo/07-正式包构建.md)。不要提交 `publishing/private/`、私钥、密码、临时签名链接或 APK。核对版本、签名证书、APK 的 SHA-256 和安装结果。用户要求局域网下载时只开放目标文件，实测 HTTP 下载和摘要，说明同网及有效期。不要把仓库根目录作为下载目录。
5. 结束前执行 `git diff --check` 并检查新增文件。交付说明包含已验证行为、尚未覆盖的设备或场景和实际产物位置。可复用经验更新本文件，具体版本证据更新交接文档。
