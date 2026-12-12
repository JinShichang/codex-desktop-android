# 视频解码与文件选择测试

独立的 ARM64 Android debug 应用，包名为 `com.ai.codex.vapreview`。用 Codex 手机版 1.0.0.4 的 Linux Electron 和 Termux:X11 测试图形、视频和 Android 文件选择器。0.5.7 可覆盖安装旧 Demo，复用已提取的运行环境。

## 图形测试

先按下文准备桌面运行环境。点击「图形性能对照测试」，依次试「Freedreno · 当前版本」「Zink + Turnip 26.2.2」「Zink + VA · EGL 单进程」。每轮保持前台约半分钟，自动测试结束后可点「汇总」或分别重测。返回后可换另一组。自动测试期间不要触摸页面或旋转屏幕。

用相同的本地模拟长会话比较合成、输入框实时模糊下的滚动、纯色输入框下的滚动、改变正文宽度的侧栏和覆盖式侧栏。汇总数字是每秒 requestAnimationFrame 回调数，包含侧栏动画之间的停顿。它无法说明每秒实际显示了多少张不同的画面，也不能预测完整 Codex 的 React 布局开销。单项重测只更新屏幕汇总，文件保留整轮自动测试。

「连续滚动 30 秒」的 `egl-steady` 和「GPU 复制连续滚动 30 秒」的 `egl-copy-steady` 分别沿用 `egl` 和 `egl-copy` 的全部图形参数，自动只测一次连续滚动。原来五项各 4.2 秒的流程保留。短流程每项另有 350 ms 准备和 500 ms 等待，侧栏动画之间也会静止；把这些空闲时间包含在 X11 的 5 秒统计中会低估运动期间的出画面频率。steady 可取完全落在连续滚动内的中间 5 秒窗口比较，仍须区分页面回调率、X11 提交次数与实际屏幕 FPS。

2026-12-12 在 SM8750 上按原复制、GPU 复制、原复制完成三轮连续滚动：页面回调分别为 61.4、61.1、61.4 次/秒，完整活动窗口内 X11 提交约 59.8–60.4 次/秒；系统表面呈现的分段采样接近 60 次/秒。GPU 复制和跳过交换预热均未证明有收益，继续仅作手动实验。不能据此宣布主 Codex 真实页面的卡顿已解决。

**长会话与连续侧栏。** 0.5.7 的两个同名入口分别使用 Freedreno 与 Zink + VA 图形路径，测试相同的 96 对合成消息、80 条侧栏记录（约 2 万元素）。依次运行滚动＋模糊、滚动＋纯色、根继承变量驱动宽度、局部直接设置宽度、覆盖式侧栏，每项 12 秒。后三项每向 360 ms 连续往返；前两种侧栏正文都从约 457 缩到 217 CSS 像素，局部更新保持同样的几何变化。覆盖式侧栏固定正文宽度，改变了交互方式，应视为另一种布局方案。自动完成后，点底部五个按钮可以手动复测；返回可换图形路径。

页面只运行 Demo 自己的 JavaScript，内容全部为示例，不初始化账号或业务后端。可用 `--ui-asar` 从固定 26.1209.22210 前端提取两份校验过的 CSS，保留真实 composer 的 12px 模糊和滚动渐变遮罩；未提供时使用内置样式并明确记录来源。`ui-source.json` 随包保存版本及哈希。真实 React、会话订阅、ResizeObserver 及业务事件并未重放，不能把此结构化测试当成完整前端。

新流程同时保存 CDP Performance 的样式、布局、脚本和主线程耗时差值，单位毫秒，范围含模式准备、活动窗口和恢复。它与只覆盖活动期的 rAF 指标分开。诊断失败仍继续测试。原五项短测试、连续滚动、文件选择和视频入口保留。

先用原播放按钮选过视频，再试两个实验重播入口。它们都使用硬解，独立于首页的普通播放开关。「单进程」让同一 Electron 实例使用 Zink 渲染和 Termux:VA 解码。「双进程」先启动静止的 Zink 模拟界面，再用独立 Electron 实例在其上全屏播放，会额外占用内存。两者都没有接入主应用的聊天侧栏。普通重播保留原实现。

新实验包修复了单进程实际加载的 Mesa 27 对 KGSL 请求 DRM/KMS 句柄的错误；构建时须指定补丁库。硬解、按时播完和实际画面需分别核实，修复报错不代表所有视频帧都能呈现。「Zink + VA · X11 GPU 复制实验」在同一模拟会话开启 FD 纹理上传与 GPU 绘制，用于和「Zink + VA · EGL 单进程」对照。该路径默认关闭，仍有上传开销，不是零复制。补丁及构建条件见 [native/README.md](native/README.md)。

### 自动复测

已授权的 ADB 连接、解锁的测试机和已初始化的 Demo 是前提。脚本只重启 Demo。输出目录应使用新名称。按需选择以下测试项。

```sh
python3 -B tests/test_graphics.py
python3 tests/phone_graphics.py "$serial" ./graphics-run va zink turnip27 egl
python3 tests/phone_graphics.py "$serial" ./video-run video-va video-egl video-split
python3 tests/phone_graphics.py "$serial" ./x11-run egl egl-copy egl-no-prewarm egl-copy-fast --screenshots
python3 tests/phone_graphics.py "$serial" ./steady-run egl-steady egl-copy-steady
python3 tests/phone_graphics.py "$serial" ./ui-run va-ui egl-ui --screenshots
```

查看每组的 `result.json`、`graphics.txt`（能定位 GPU 进程时）、`x11.log` 和视频的 `display.json`。内存记录取启动约 10 秒后同 UID 进程的 PSS 快照，单位 KiB。X11 日志受系统环形缓冲区长度影响，包含光标等额外更新。用 WebGL 渲染器和库映射交叉核实驱动。无法仅由 WebGL 推断所有页面图层均为硬件合成。

每项结果的 `startedAtUnixMs` / `endedAtUnixMs` 是动画活动窗口的 Unix 毫秒时间，排除切换模式后的 350 ms 准备；`elapsed` 和回调率也只覆盖该窗口。`x11.log` 使用 `logcat -v epoch`，时间单位为 Unix 秒；仅比较完整落在活动窗口内的统计区间。`gpu-info.json` 保存测试前 `before` 和测试后 `after` 的完整 `app.getGPUInfo('complete')` 原始结果及 `app.getGPUFeatureStatus()`，诊断失败记录错误并继续测试。设备字段为零或单项 feature 状态都不足以单独证明实际采用软件合成。

额外对照包不随 APK 分发。仅使用 `tests/stage_graphics.py` 中固定 SHA-256 的 Linux ARM64 构建，暂存到 Demo 私有目录 `opt/bench-alt`。先运行一次内置 VA，再于 Demo 关闭时执行。Banners 与 Droid Deck 的压缩包旁需有 Debian ARM64 的 libwayland-client.so.0（1.26.0-1~bpo13+1），后者还需 libxcb-keysyms.so.1（0.4.1-1）。两者共用同一测试入口，按最后写入的 ICD 选择。旧版 lfdevs Mesa 使用单独的 alt 入口。

```sh
python3 tests/stage_graphics.py "$serial" banners ./banners.zip
python3 tests/phone_graphics.py "$serial" ./banners-run alt-turnip
python3 tests/stage_graphics.py "$serial" dd ./dd.zip
python3 tests/phone_graphics.py "$serial" ./dd-run alt-turnip
```

驱动来源见 [Banners AIO](https://github.com/The412Banner/Banners-Turnip/releases/tag/v27.0.0-20261212-r2)、[Droid Deck](https://github.com/Droid-Deck/Drivers/releases/tag/DD-Turnip-v1.4.2) 和 [lfdevs Mesa](https://github.com/lfdevs/mesa-for-android-container/releases)。

## 文件与视频

**在手机上试文件选择器。** 打开「视频解码测试」→「文件选择测试」，无需先选视频或登录。进入后看到的是 Demo 的 Electron 页面，点下面两个入口才会弹出 Android 原生界面。

1. 点「添加文件夹」。浮窗参考了 [Twig](https://github.com/dev2ex/twig) 的就地展开目录树：点左侧箭头看子目录，点「示例项目」的名称选中它，再点「使用此文件夹」。回到 Electron 应能看到项目名和路径。可选点「写入测试文件」，让 Android 从原目录读回 Electron 写入的文件。
2. 在聊天框输入几字，点「＋」→「选择文件和文件夹」，勾选 `README.md` 和 `src` 右边的方框，再点「引用（2）」。返回后应有两个引用，草稿仍在。选择目录只引用目录本身，切换书签或收起树枝均保留选择。
3. 要预览，点图片或视频的**名称**。Android 在同一浮窗内显示图片或播放视频，支持暂停和拖动进度。点「返回」继续选择；预览本身不会添加引用。格式支持取决于设备上的 Android 解码器。这个入口不依赖 Debian 的视频解码。

**书签。** 默认有 Codex Projects（主存储 `codex/Projects`）、下载（`Download`）、SDCard（当前用户的主共享存储）、Codex 内置 Termux 根目录、相册（`DCIM`）、图片（`Pictures`）、视频（`Movies`）和示例目录。点路径右边的书签图标收藏当前目录，也可移除自己的书签。示例目录不需要权限；需要共享存储时，先从 Demo 首页开启存储访问，再进文件选择测试。Demo 不连接聊天服务。

**排序与过滤。** 右上角「⋯ → 排序方式」可按名称、大小、修改日期或类型（扩展名）排列每一层目录，支持逆向，文件夹始终在文件之前。勾「仅应用于此文件夹」只改变对话框所示目录的直接子项；「管理」可将指定目录恢复为全局设置。「⋯ → 过滤」输入名字的一部分就会即时筛选已展开的树枝；也支持 `*.apk`、`?.png`。匹配项的父目录保持可见，未匹配的已选项仍会返回。点 × 清空，再点一次退出。新打开的选择器不继承过滤词。

**窗口和图标。** 首次默认浮窗，点右上角四角按钮切到全屏，再点恢复。项目、聊天和媒体预览共用上次的窗口模式。目录树和书签直接使用 [Twig 的九个原版文件夹图标](https://github.com/dev2ex/twig/tree/0d7dc95efb8887828e2090eff358f51387fd9d35/app/src/main/res/drawable)；[许可与来源](demo/src/main/assets/upstream/twig-folders/NOTICE.md) 随 APK 提供。图片、视频在可见行异步加载缩略图；格式不受支持时保留类型图标。

**Termux 书签。** 真实运行时的位置由 Codex 自己的安装回执确定。Demo 使用独立包名，无权读取已有 Codex 的私有文件。首次点这个书签，可以自愿从 Codex 1.0.0.4 完整包准备一份可浏览的普通文件副本（约 563 MiB，跳过符号链接），不需要配置其他书签时一并导入。它不包含运行时生成的文件或后续修改。若已安装包不含对应资源，可将 `Codex-Android-1.0.0.4-full.apk` 放在已授权的 `Download` 再重试。

**首次使用**需要 Codex 1.0.0.4 完整 APK 中的运行环境。点「选择视频」会优先使用手机上已安装完整包的公开资源。也可以点「读取 Codex 完整 APK」，在系统文件选择器中选 `Codex-Android-1.0.0.4-full.apk`；等界面显示「已就绪」再选视频。Demo 直接读取系统授权的文件流，校验镜像后只提取播放器所需的文件。无需额外的存储权限，也不用把整个 APK 再复制一份。所提取的文件约 1.0 GiB，提取期间约需 2.1 GiB 空闲空间，另需容纳所选视频。覆盖更新 Demo 会保留已准备好的环境。

1. 打开「视频解码测试」，开启「使用 Termux:VA（骁龙）」，点「选择视频」。
2. 观察画面、解码器名称和已呈现帧数，试一次拖动进度条。
3. 返回，关闭开关，点「播放上次选择的视频」，对比同一文件的软件播放结果。

上游的 Chromium 硬解路径目前支持骁龙/KGSL 和部分 SDR 编码，并记录了 Termux:X11 下可能闪回旧帧的情况。播放进度前进、驱动可加载或 AVC 自检成功，都不能单独证明所选视频实际出了画面。[上游兼容说明](https://github.com/lfdevs/termux-va/blob/8b3bb8dc87c6f018817da731d5642c644a13d39d/doc/user-guide_zh.md#chromium)

0.1.4 已在骁龙 8 Elite（SM8750）上用原尺寸 872×1920、60 fps 的 H.264 录屏验证实时播放。45.48 秒的文件连续两次从起播到结束分别用了 45.67 和 45.76 秒，均为 1 倍速、没有重新缓冲。两次都是 `VaapiVideoDecoder`，Android 端分别输出全部 2729 帧。Chromium 仍报告约 9%–10% 的丢帧；按时播完不代表每个源帧都显示了。

0.1.2 已能通过普通 Debian 账号启动 Electron，但强制使用 PRoot 的兼容模式，导致同一录屏的首末硬解输出帧相隔约 139 秒。0.1.4 在启动前用当前内核和 PRoot 执行一次嵌套命令：通过才启用系统调用过滤加速，否则自动回退。在已验证的 SM8750 上，播放器还启用 Chromium 的直接视频帧导入和 GPU 光栅化；其他芯片保留原来的 VA 导入设置。片源帧率匹配手机现有显示模式时，只有播放窗口会请求相应的刷新率。

**查看一次播放的记录。** 连接已授权 ADB 后可读取下面的文件。第一份是 Chromium 媒体状态、解码器与帧数；第二份是 Android 实际 X11 显示区域的亮度和变化计数，只保留数值。第三份是最近一次硬解服务的记录。核对硬解时要区分启动探针的 96×96 AVC 会话和所选视频自己的会话，可在退出播放后按分辨率和输出帧数区分。

```sh
adb shell run-as com.ai.codex.vapreview cat files/session/playback.json
adb shell run-as com.ai.codex.vapreview cat files/session/display.json
adb shell run-as com.ai.codex.vapreview cat files/session/termux-va.log
adb shell run-as com.ai.codex.vapreview cat files/session/proot-mode.txt
```

要核对暂停时实际显示的是哪张画面，在暂停并定位后运行 `adb shell run-as com.ai.codex.vapreview touch files/session/frame-check.request`。随后读取 `files/session/frame-check.json`：Demo 在手机上将 X11 表面与相同时间点的 Android 参考解码比较，只保存采样时间、亮度范围和平均误差。检查不在播放中运行，也不保存图片。

**单独构建。** 在 Linux 或 WSL 上运行 `build.py`。它为 demo 准备独立的 Gradle 工作目录，构建 Android MediaCodec 服务，打包私有的 Debian Mesa/EGL 驱动和 demo 自己的 Electron 应用，再执行驱动解包测试、签名与 16 KiB 对齐检查。沿用相同的 debug 签名即可覆盖更新。应用清单、播放器和上游源码版本分别在 [Android 工程](demo/build.gradle)、[Electron 入口](desktop/main.cjs) 和 [构建脚本](build.py) 中。

下面的命令对应本工作区已经准备好的输入。其他工作区可通过 `python3 build.py --help` 指定各自的 SDK、Gradle、原生库和上游源码路径。

```sh
workspace=/mnt/c/AI-Projects/codex-android
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export CODEX_SIGNING_KEYSTORE="$workspace/.tooling/android-user/debug.keystore"
# 设置后，构建时还会用真实完整 APK 验证首次导入与播放器目录布局。
export CODEX_DEMO_TEST_APK="$workspace/builds/codex-1.0.0.4/candidate-final/Codex-Android-1.0.0.4-full.apk"
python3 -B "$workspace/codex-desktop-android/tools/video-preview-demo/build.py" --offline \
  --sdk "$HOME/toolchains/android-sdk" --gradle "$HOME/toolchains/gradle-9.7.1/bin/gradle" \
  --work "$HOME/codex-va-preview" --runtime-jni "$HOME/codex-v71-build/inputs/runtime" \
  --x11-jni "$HOME/codex-va-preview/prime/jni" --upstream "$workspace/references/termux-va" \
  --mesa-source "$workspace/references/mesa-termux-va" --mesa "$workspace/builds/termux-va-preview/mesa-trixie.tar.gz" \
  --egl-deb "$workspace/builds/termux-va-preview/libegl1_1.7.0-1+b2_arm64.deb" \
  --zink "$HOME/codex-1.0.0.6/image/opt/codex-gpu/mesa-26.2.2-codex5" \
  --va-gallium "$workspace/builds/termux-va-preview/gpu/gallium27.so" \
  --ui-asar "$HOME/codex-1.0.0.6/image/usr/lib/chatgpt/resources/webview.asar" \
  --output "$workspace/builds/termux-va-preview/0.5.7"
```

**可选的文件选择联测。** 在上面的构建完成后，在已注册 ARM64 QEMU binfmt、具备 `bwrap`、`Xvfb` 和 `xauth` 的 Linux 主机执行下列命令。首次运行需要下载 Robolectric 测试依赖。使用待测 APK 中的 Electron 应用与页面，配合相同版本完整包的 ARM64 运行环境；Android Activity 在 Robolectric API 34 下运行。它会检查项目目录、文件和文件夹的混选、取消时的草稿，以及原目录的写入与读回。真机的触控、软键盘、PRoot 和存储授权仍需在手机上试。

```sh
export ANDROID_HOME="$HOME/toolchains/android-sdk"
export PICKER_TEST_APK="$workspace/builds/termux-va-preview/0.5.7/Codex-Video-Preview-Demo-debug.apk"
export PICKER_TEST_VIDEO="$workspace/builds/termux-va-preview/qa-avc.mp4" # 可替换为本地的测试 MP4
export PICKER_ROOTFS="$HOME/codex-termux-image/rootfs"
export PICKER_EVIDENCE="$(dirname "$PICKER_TEST_APK")/picker-verification.json"
"$HOME/toolchains/gradle-9.7.1/bin/gradle" -p "$workspace/codex-desktop-android/tools/video-preview-demo" \
  -PdemoWork="$HOME/codex-va-preview" -PcodexX11Jni="$HOME/codex-v71-build/inputs/x11" \
  -PpickerUiTests=true :demo:testDebugUnitTest --tests com.ai.codex.vapreview.PickerUiRoundTripTest
```
