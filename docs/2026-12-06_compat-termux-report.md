# Termux 1.0.0.3 启动兼容修复记录

日期：2026-12-06。类型：运行时兼容分析，flavor = null。

## 结论与范围

1.0.0.2 的第一组命令在进入 Shell 前就失败：CLI 将自身识别为 Android linker，并在 linker 目录寻找 code-mode helper。进一步检查还发现 MCP 的清空环境启动、共享存储 Git 属主、桌面物理路径和失效 GNU node_repl 自动注册等迁移遗漏。修复保留社区 Termux CLI 与原有工具、审批协议；仅适配启动及路径，不恢复旧执行器。

授权、测试数据和排除项见 [scope.md](../work/termux-1.0.0.3/scope.md)，调查顺序见 [timeline.md](../work/termux-1.0.0.3/timeline.md)。本记录不代表首次安装、所有手机操控动作或完整 Electron 界面已验收。

## Evidence：证据与复现

本机证据根为工作区 `builds/termux-fix-probes` 和 `builds/codex-1.0.0.3`。临时 CODEX_HOME、模型替身和 MCP 探针均不读取真实账号。证据摘要及 SHA-256 另存于同目录 `evidence-manifest.json`。

| E-id | source_ref | repro_command / 条件 | content_hash |
| --- | --- | --- | --- |
| E-01 | `builds/termux-fix-probes/without-fix.log` | 在原 1.0.0.2 环境运行 `builds/termux-fix-probes/run-phone.py --without-fix`；缺少 helper 位于 `/apex/...` 的错误稳定重现。需原始安装和 ADB。 | 见 evidence-manifest.json |
| E-02 | `builds/termux-fix-probes/shared-final-pass.log`、`packaged-library.json` | 使用最终 APK 中的精确原生库运行临时同签名 instrumentation，目标为主应用；本地模型返回 exec 调用，验证共享目录 Shell、Python、Node、Git、rg、exit 7 与后续命令。原生 MCP 状态接口中 Python、Node 与实际 Android MCP 均返回非空工具且 toolsError 为空。 | 见 evidence-manifest.json |
| E-03 | `builds/termux-fix-probes/execvp-before.log` | 临时跟踪库记录 MCP fork 子进程调用 execvp 时 CODEX_TERMUX_PREFIX 已不存在；对应 MCP 状态报 Permission denied。跟踪库不在候选主 APK 中。 | 见 evidence-manifest.json |
| E-04 | `builds/termux-fix-probes/asar-upgrade-report.json` | `python3 -B builds/termux-fix-probes/check_asar_upgrade.py`，需本机保留的干净官方桌面输入；真实旧适配升级、幂等性和所有变更 JS 的语法检查通过。 | 见 evidence-manifest.json |
| E-05 | `builds/codex-1.0.0.3/host-tests.log`、`node-tests-complete.log` | Linux：`python3 -B tools/ci/run-host-tests.py`；Node：`node --test tests/*.test.cjs`，键盘用例需 Playwright 和 Chromium。 | 见 evidence-manifest.json |
| E-06 | `builds/codex-1.0.0.3/candidate-final/build-report.json` | `tools/termux/build_apk.py --full`，参数见本机 `builds/termux-build-main-1.0.0.3.sh`；使用锁定的干净资源和原签名。 | 见构建报告及 evidence-manifest.json |

E-01、E-02、E-03 的动态复现需要原测试机及对应应用签名；源代码本身不包含私钥。Linux 宿主回归可独立执行，不依赖这些私有输入。

## Findings：修复内容

| F-id | severity | evidence_ids | confidence | location | status / 修复 |
| --- | --- | --- | --- | --- | --- |
| F-01 | n/a_re | E-01、E-02 | high | `tools/termux/linker_compat.c` 的 readlink/readlinkat | 已验证并修复。仅当真实 self exe 为 linker 时采用当前私有 Termux 程序路径，保留截断和系统程序行为。 |
| F-02 | n/a_re | E-02、E-03、E-05 | high | 同文件的 posix_spawn 与 exec 系列 | 已验证并修复。补齐 linker 启动；加载时保存本进程的运行时 loader 信息，以处理 Rust 清空 environ 后的 execvp；不创建替代进程，不改变 PID、stdio、cwd、进程组或退出码。 |
| F-03 | n/a_re | E-02、E-05 | high | `SharedGitEnvironment.java`、`TermuxRuntime.java` | 已验证并修复。仅在已有所有文件访问授权时，为规范化的 `codex/Projects` 根及子目录设置进程级 safe.directory；不改全局配置，不信任全盘。 |
| F-04 | n/a_re | E-04、E-05 | high | `install-workspace-provider.py`、`codex-workspace-provider.cjs`、`install_phone_mcp.py` | 已验证源码与真实 ASAR 迁移。Termux 模式不再自动注入 GNU node_repl；仅清理指向内置 GNU 二进制的旧托管项，保留用户自定义同名 MCP。两个前端运行时路径解析点均受指纹约束。 |
| F-05 | n/a_re | E-05 | high | `cli_bridge.py`、`TermuxCliBridge.java`、`TermuxRuntime.java` | 已修复并经宿主测试。将 Debian cwd、/tmp socket、桌面资源地址转换为 Android 可见物理路径；桌面 Node MCP 选择内嵌 Termux Node。完整 Electron 跨端链仍待实际安装包验收。 |
| F-06 | n/a_re | E-05 | high | `codex-workspace-provider.cjs` | 已修复并测试。Termux 不再执行过时的 GNU artifact_tool_v2 额外导入检查；保留上游 validatePaths 与 diagnose 结果及错误。此修改不保证 GNU wheel 或 native Node 模块可在 Bionic 使用。 |

静态依赖面为 Bionic/libc、libdl 和既有 termux-exec；新增 C 库不链接 CLI 业务源码，不含工具协议、网络 API 或账号逻辑。原始 CLI 与 termux-exec 包保持不变。

## Path：调用链与失败位置

P-01，path_type=callflow：Electron → Debian stdio 中继 → Android 进程 → Android linker → Termux CLI → 定位同目录 code-mode helper → exec 工具 → Termux 命令。F-01 修复 helper 定位，F-02 补齐进程启动，F-05 处理跨端路径。

P-02，path_type=callflow：app-server 的 MCP 发现 → Rust 组装受限环境 → fork 后替换 environ → execvp → linker → 原生 Python/Node MCP。E-03 证明环境在 execvp 前已清空；F-02 在此处补回 loader 启动条件。

## 验证与限制

- Linux 宿主测试 23 组通过；新增测试覆盖真实 ELF 的 spawn 属性与文件动作，以及清空环境后的四种 exec API、PID、中文参数、cwd 和退出码。
- Node 测试 17 项通过，包含真实 Chromium 的键盘触摸用例。
- Android 单元测试 2360 项通过，失败、错误、跳过均为 0。
- 最终 APK 原生库的真机复验通过：Python MCP 1 个探针工具、Node MCP 1 个探针工具、实际 Android MCP 24 个工具均成功发现，无启动错误。主 APK 不含临时跟踪代码。
- 真实桌面 ASAR 从 1.0.0.2 适配到本版通过，重复安装为 current；仅指纹允许的模块变化，JS 语法检查通过。
- 真机使用本地模型替身覆盖了真实工具分发路径；这比单独 command/exec 覆盖更完整，但不等同于远端模型、所有审批策略或 Electron UI 全链验收。
- MCP 验证初始化及工具发现，不调用手机设备动作。Root、Shizuku、无线 ADB、屏幕控制和权限交互仍各有独立验收范围。
- `candidate-final` 为本次交付候选；较早 `candidate-full` 是构建中间产物。主应用未被此任务覆盖安装，构建报告保留 deviceQualified=false。

最终候选为 1.0.0.3（versionCode 101），1,441,867,575 字节，APK SHA-256：`2b3b5858d57549739318340fac50d805416f037a28e12c8ace3472c67d019c92`。

后续安装 1.0.0.3 后，应重新执行原先的分组测试，继续检查第二组及后续命令、手机 MCP 与桌面交互；不要把本次已通过范围扩展为全功能验收。
