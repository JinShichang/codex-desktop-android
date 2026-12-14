# Changelog

## 1.0.0.12 — Android 侧栏补丁

- 首页与本地聊天中，常驻窄导航条和固定图标栏按原版布局占位，避免遮住左侧标题和输入框。可完全收起的主侧栏保留覆盖式优化。
- 包含 1.0.0.11 的 300 秒启动等待调整。需在已初始化的 1.0.0.10 完整版或基于它的 1.0.0.11 补丁上覆盖安装。

## 1.0.0.11 — Android 启动补丁

- 桌面窗口启动等待上限从 90 秒调整为 300 秒。窗口就绪后立即进入，超时前复查就绪信号。
- 小补丁需覆盖安装在已完成运行环境初始化的 1.0.0.10 完整版上。

## 1.0.0.10 — Android 完整包

- 修复新版桌面端解析运行环境时漏识别内置 Termux 的问题，避免向本地会话注入依赖 Debian 可执行文件的 `node_repl` 和 `artifact_session`。
- 启动时清理指向应用内桌面版 REPL 的旧注册，保留使用其他路径或远程地址的自定义 MCP。

## 1.0.0.9 — Android 完整包

- 新增经典加速，保留 Zink / Turnip 硬件探测，跳过 Termux:VA 及其 Electron 参数。默认仍为自动，经典模式探测失败时需手动切换兼容模式。
- 因当前 X11 环境无法正确合成透明伙伴窗口，在 Android 端隐藏上游共享的迷你界面与智能伙伴设置入口，禁用伙伴恢复及快捷键。保留用户原有配置文件。
- 桌面端更新到 26.1209.41427，内置 Termux Codex CLI 更新到 0.177.3。对已识别的 1.0.0.4 至 1.0.0.8 运行环境沿用 CLI 增量更新逻辑。

## 1.0.0.8 — 侧栏修复包

- 仅在首页和本地会话使用覆盖式主导航。设置、插件、上下文导航和未知页面沿用原版布局。切换布局时更新 React 缓存。
- 支持从 1.0.0.7 的旧侧栏补丁升级。小包仅供已完成初始化、运行环境完整的 1.0.0.7 覆盖安装，不能用于首次安装或清空数据后恢复。
- 构建时使用 `--hotfix-base` 指向原完整 APK，并提供相同的镜像、桌面和 Termux 输入。校验工具会对照原包检查运行环境清单并确认未携带三个大型安装档案。

## 1.0.0.7 — Android 图形与侧栏测试包

- 在已验证的 KGSL 设备上使用 Zink + VA 图形路径，保留视频硬解和软件兼容模式。修复 Zink 与 VA 共用进程时错误请求 DRM/KMS 句柄的问题。
- Android 导航侧栏采用覆盖式布局，保持正文宽度，减少开合时的大范围样式重算和正文重排。
- 沿用 1.0.0.6 的桌面 26.1209.22210、Termux CLI 0.177.1 和原签名 debug 构建。

## 1.0.0.6 — Android 测试包

- 桌面更新到 26.1209.22210，内置 Termux CLI 更新到 0.177.1。从 1.0.0.4 或 1.0.0.5 的标准环境升级时，仅更新两个 Codex 程序、包重定位脚本和 dpkg 中的 Codex 记录。
- 重复展开同一侧边栏时复用已有列表，减少重建和布局开销。收起后隐藏列表并禁用触摸和焦点。

- 为新建、恢复、分叉会话及子任务补充内置 Termux 环境说明，保留原有指令和其他应用上下文。
- 修复包重定位输出 PAX 扩展头导致依赖安装失败的问题，使用支持长路径和长链接的 GNU tar 格式。
- 增加实际原生 CLI 请求传递与软件包归档回归验证。

## 1.0.0.5 — Android 测试包

- 更新桌面到 26.1204.51411，Termux CLI 到 0.175.0。覆盖 1.0.0.4 时保留其他已装 Termux 包和本机配置。
- 创建项目和聊天混选引用使用支持书签、排序、过滤、缩略图与图片/视频预览的 Android 浮窗。内置 Termux 书签打开实际目录。
- 本地集成终端进入 Termux Bash。支持视频硬解的设备通过 AVC 探测后启用 Termux:VA，SM8750 使用 Demo 验证过的直接帧导入路径。
- 省略 Debian 的两份二进制 APT 缓存、软件源索引和包描述；原镜像中共 11 个文件，189,449,208 字节。升级只回收仍与旧镜像一致的文件；需要时可在 Debian 中运行 `apt update` 重建索引。
- 文件读取与导出、交互、前台剪贴板三个应用内开关默认启用。保留用户已保存的选择和系统授权要求。

## Unreleased — Codex desktop and engine update

- Update the Linux ARM64 desktop to 26.1123.91003 and the matched GNU engine pair to 0.173.0.
- Support the desktop's separate webview.asar with fingerprinted admission, independent backups and recoverable paired adaptation.

## Unreleased — Automatic folding display layout

- Detect folding hardware through Android hinge capabilities and Jetpack folding features, retaining positive detection for the cover screen across restarts.
- Adapt native file pickers to current display dimensions and safe edges, enable the keyboard resize default once on detected folding devices, and remember sidebar choices for compact and expanded windows.
- Incorporate the file-picker contribution from JasonZheng888 in PR #12 into the application launch path. Layout selection follows device capabilities across app versions.
- Declare Android 17 local network access and expose its system permission request in Android tools.
- Use 22 CSS px for conversation and Dot messages on the Xiaomi 18 Fold inner display, and 18 CSS px for menus, project and conversation lists, titles, and composers. The outer display uses the default text size.
- Let Xiaomi 18 Fold users tap an existing gray suggestion to fill an editable draft on either display. The user reviews or edits the draft and presses Send.

## 2026-11-27 — Probe PRoot seccomp acceleration before use

- Select acceleration using a bounded, side-effect-free nested-exec probe under the actual Android app or Python tool entrypoint. A passing probe must also observe PRoot's acceleration banner.
- Validate the compatible path before disabling acceleration. If both probes fail, stop before running the installer or user command; never retry user work automatically.
- Cache results separately for Java and Python callers, keyed by system and native runtime identity. Reprobe after ROM, kernel, APK native library or rootfs changes.
- Include the policy module in APK assets and load it by its installed path with Python isolation enabled. Preserve the managed GNU executor's existing fixed syscall-translation policy.
- Add JVM and Linux Python regressions for selection, cache invalidation, bounded cleanup and isolated tool startup. Android device validation remains pending.

## 2026-11-15 — IME stability and desktop high refresh

- Keep a retained editor open through transient Electron visibility/context changes; validate passive hide requests using focus metadata and reject stale replies after a newer user gesture. Outside taps and native Activity pause still dismiss normally.
- Clear the X11 surface's self-locking current-rate vote. While the desktop Activity is resumed, prefer the fastest mode at the same physical resolution and release the preference on pause. X11 continues following the actual selected display mode.
- Add transient-context, user-intent race and resolution-preserving refresh selection regressions.
- Bundle and refresh both guest IME files during existing-container startup, so APK updates also deploy the bridge fix.

## 2026-11-15 — Live work detection and continuous glow

- Use the launcher's transparent mark for every notification; remove action-dependent system icons and the obsolete two-bar mark.
- Recognize suffixed rollout filenames while retaining the canonical thread ID. Handle current `response_item` tool calls and `item_completed` events so ordinary checkout/build work is observed too.
- Replace the five outline bands with a continuous GPU falloff and spatial dithering on Android 13+, retaining the 50 dp stroke and 900 ms cycle. Older Android uses a finer 64-layer fallback.
- Follow display mode refresh changes in the X11 surface without requiring a resize. Request Android's high-refresh scheduling category while visible, clear it on pause, and remove the old beam's fixed frame throttle.

## 2026-11-14 — Phone effects and readable live actions

- Restore the original screen-edge glow through the current overlay lifecycle, with twice the stroke widths and a 900 ms rotation period (previously 9 seconds).
- Use the overlay's action text in the phone live card, with current app, recent steps, pause/continue and task-bound stop controls.
- Prefer phone activity over the general Codex live notification across the separate runtime process; restore general work status when the phone task ends.
- Show complete compact action phrases and full expanded details instead of sliding five-character fragments. Use action-specific notification icons where supported by the system.
- Keep the ColorOS presentation on the standard Android Live Updates path; the separate OML service template is not embedded in this native app.

## 2026-11-14 — Workstation handoff and live status source update

- Target Linux ARM64 desktop `26.1111.21308` and GNU Codex `0.169.0`; preserve the prior device qualification as a separate baseline.
- Update the vendored native dsh-Go driver and adapt its ownership, focus input and visual interfaces to the Codex host.
- Request system Live Updates for real Codex work and phone control, scroll the compact status, and bind stop actions to the original phone task.
- Disable the extra Xfwm compositor while retaining Electron's GPU rendering and the window manager.
- Build the paired GNU backend and local versionCode 57 APK in WSL using the original signing certificate. Include the Android 13+ accessibility input-method configuration required by focus input. Desktop installation, system island behavior and performance still await device qualification.

## 2026-10-20 — Supply-chain hardening

- Checkout without persisted credentials; GitHub Actions stay pinned by commit SHA; zizmor clean
  (vendored upstream workflows, which never run here, are ignored in `.github/zizmor.yml`).
- Dependabot for GitHub Actions with a 7-day cooldown; OpenSSF Scorecard workflow and README badge.

## 2026-10-14 — OpenAI Codex upstream alignment & documentation badges

- Add OpenAI Codex Desktop and repository stargazer badges to primary documentation.
- Establish active Q4 2026 engineering track focusing on upstream OpenAI runtime compatibility and automated ARM64 PRoot verification.
- Open public issue tracker roadmap items for upstream client synchronization and Android 15/16 test automation.

## 2026-09-11 — Recovery after Android terminates the native owner

- Fix an indefinite “Reprise de ChatGPT” state after Android kills the native
  owner while its Java service survives. Persist recovery intent, retire that
  Android runtime process and require complete quiescence before the next owner.
- Qualify r48/versionCode38 on the Fold with an owner-only SIGKILL: automatic
  recovery observed within 45 seconds, original marker and project/history bytes
  preserved, and real Android keyboard input verified after recovery.
- Add nine lifecycle regressions; 67 JVM lifecycle tests pass. Android's global
  process limit is unchanged, and peak process use remains a release requirement.

## Unreleased — Daily-use stabilization

- Retire Java executor workers after native cleanup and bind conversation/connector
  activations to their workspace generation, waiting for actual child exits.
- Refuse unknown official-client bytes and forged adapter receipts; recover
  interrupted ASAR publication. Deliver the admission-first guest launcher with
  the adapter in the APK.
- Build versionCode37 qualification candidates from explicit, inventoried native
  and toolchain inputs with APK content, source-closure and signing checks.
- Add concurrency and failure regressions to CI, an identity-bound read-only
  device baseline, and measurable daily-use/system-preservation gates.
- Prioritize dependable sessions, reproducible installation and safe client
  updates. Fresh installation and extended device qualification remain pending.

## 2026-09-11 — Showcase graphics recovery

- Preserve the static capture and disable unavailable 3D controls after graphics initialization or restoration failures.
- Clean up partial GPU resources, ignore stale texture callbacks and restore controls after successful recovery.
- Add seven scene lifecycle regression tests to public CI.

## 2026-09-11 — Fold8 handset and Remote cover display

- Correct the showcase model to Samsung's standard Galaxy Z Fold8 rear layout, with two cameras behind the right half of the inner display and the cover display behind the other half.
- Fix outward surface orientation and centered folding; add solid sidewalls to the camera island and lens rings.
- Show OpenAI's official Remote preview on the cover display, with readable text and preserved image proportions; document its provenance separately from the authentic Fold captures.

## 2026-09-11 — Repository maintenance

- Remove superseded Termux/QEMU launchers, one-off live-CDP experiments, the old launcher app and outdated publication drafts.
- Group maintained guest sources under `runtime/guest/` with byte-identical generated bundles; retain the compatibility shim and diagnostics under `compat/desktop-sandbox/`.
- Separate historical audits and release records from the root documentation; retain meaningful regression tests and document their prerequisites.
- Repair native PRoot regression runners for source-only checkouts and include additional existing host regression suites in the standard runner.
- Refresh the showcase screenshot in the README, ignore disposable test caches and document the source layout.

Notable changes to Codex are recorded here. Source preview versions describe the published implementation and its documentation; they do not certify a consumer installation or every device workflow.

## [Unreleased]

### Showcase and documentation

- Record the maintainer’s confirmation that Samsung Pay works on the development Fold in the showcase and compatibility documentation.

- Focus showcase copy on Codex, local projects, workspace tools and Android input; remove visible animation narration and capture-production notes while preserving image credits, accessible controls and alpha limitations.

- Restore the authentic Codex composer and session controls in the gallery and 3D screen; anonymize only the account name as `you@gmail.com` and its avatar. Document the two direct pixel edits and unchanged original interface.

- Select the showcase language automatically from the browser's preferred language: French for French preferences, English otherwise, with no visible selector.

- Move the showcase into the Julien Piron portfolio at `https://julienpiron.fr/foldgpt/` and publish its static source under `site/`.
- Use the application's exact vector icon and graphite/gold identity in the website and repository artwork.
- Replace simulated demonstrations with historical device captures and explicit media provenance. The interactive handset remains clearly identified as a WebGL visualization.
- Introduce a particle handset with rotation, fold controls, dispersion and reassembly, plus accessible controls and reduced-motion support.
- Link the README and product documentation to the canonical portfolio page and its authentic capture gallery.
- Align public credits with the julienpiron.fr brand and add the faithful banner export used for Open Graph and X link previews, with localized alternative text.

## [0.2.0-alpha.1] — 2026-09-11

The first named source preview opens Codex to contributors: an Android host for the Linux ARM64 ChatGPT desktop client, with desktop Codex and local project tools on a Galaxy Z Fold.

### Experience and implementation

- Android host, embedded Termux:X11 display, touch and keyboard integration, and a separate runtime service with recovery and explicit-stop handling.
- Debian/PRoot compatibility environment and a native execution layer for local commands, project files, Git, Python, and Node workflows.
- ARM64 workspace integration for document creation and rendering, including demonstrated DOCX, PPTX, XLSX, and PDF workflows.
- Version-specific desktop workspace adaptation and source recovery records for the open-source Codex execution engine.
- Android bridge plugin and supporting source for permission-based device integrations.

### Source distribution

- Restore Android application, installer, shell-loader configuration, native execution helpers, and build inputs omitted from the earlier public snapshot.
- Record vendored Termux:X11 and PRoot source provenance and explain dependency licenses and proprietary-client acquisition.
- Require a complete, explicitly selected native executor package for production-candidate builds; verify its assets and JNI inventory before assembling the final APK.

### Fixes

- Repair the native workspace admission path whose fallback to a guest path produced `EACCES` during local command execution.

### Documentation and collaboration

- Add a product overview, architecture diagram, compatibility matrix, FAQ, roadmap, and a documentation entry point.
- Add contribution and security-reporting guidance, structured issue forms, and a pull-request template.
- Separate product support statements from dated development evidence and publication drafts.

### Release boundaries

- Source only: no consumer APK, preconfigured Linux image, proprietary client package, or account data is included.
- The demonstrated target is the development Galaxy Z Fold 8. Clean-device installation, updates, Remote, and sustained simultaneous/background sessions remain under qualification.
- Android's shared phantom-process budget still applies. Multiple ordinary APKs do not create separate budgets; reducing process pressure must preserve independent conversations.
- Desktop runtime, files, and tools run locally. Model inference uses OpenAI's online services.

[0.2.0-alpha.1]: https://github.com/pironjulien/FoldGPT/releases/tag/v0.2.0-alpha.1
