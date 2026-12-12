# 已定位：Codex 0.174.0 的 apply_patch Delete 沙箱错误识别缺陷

状态：本地调查及上游 issue 草稿，**尚未提交**。已通过原始二进制路径控制与对应版本源码定位上游 CLI 的错误识别/重试缺陷；首次底层错误链未在真机直接采出，真正的 `com.termux` 应用未测。日期：2026-12-07。

## 当前结论

原生 apply_patch 的 Delete 在所测 Android workspace-write 会话中失败，不是自定义 preload 或前缀重定位的必要结果。关键缺陷在上游 CLI：Delete 的错误被转成不含底层原因的 `Failed to delete file <path>`，沙箱拒绝判断依赖输出文本关键词，含 `failed to write file` 而不含 `failed to delete file`。同一补丁的父目录名仅增加 `-sandbox` 后删除成功，说明路径文字可以影响错误识别与恢复。

这应优先作为 `openai/codex` 的错误传播与沙箱拒绝识别问题准备报告，不应先归为 Termux 包特有缺陷。2026-12-07 已完成一轮只读公开查重，结果见下一节；补充公开证据或修改 CLI 仍需获得用户授权。当前没有修改上游 CLI，也没有提交 issue 或评论。

## 上游现有报告核对（2026-12-07）

已阅读 [openai/codex #18534](https://github.com/openai/codex/issues/18534)，页面状态为 Open，报告 Add/Update 成功、Delete 失败且 shell 删除成功的相同症状。该帖的原平台是 Linux，后续也有 Windows 补充，不能仅凭症状判定每个报告的内部原因完全相同。另有 [FreeBSD 平台沙箱不可用报告 #45538](https://github.com/openai/codex/issues/45538)，属于相关但不同平台和失败阶段。

只读检查当时公开 main 的 `sandboxing/src/denial.rs` 和 `apply-patch/src/lib.rs`，仍可见七个输出关键词以及 `error.to_string()` 写入 stderr 的代码。此次未构建或运行当前 main，也未把它固定到提交哈希，因此不能声称所有后续版本均未修复。查阅链接、观察和限制记录在 [upstream-status-check.json](../../../builds/termux-1.0.0.4-user-tests/upstream-status-check.json)。

建议先征得用户同意，再向现有 #18534 补充这次 Android 原始二进制、路径关键词控制及源码证据，避免立即新建重复问题。当前这份本地草稿可作为补充材料，尚未公开任何会话、设备记录或代码。

## 本轮路径与权限控制

固定条件：认证包内未修改、未重定位的 Codex 0.174.0，仅 Termux 原配 preload，`com.ai.codex` 应用上下文，native apply_patch，独立临时 CODEX_HOME、回环 Responses 替身、应用私有临时目录。每项都依次 Add、Move、Delete；三项的 Add、Move 均成功。

| 唯一控制差异 | Delete 工具结果 | 实际文件状态 | 文件审批请求 |
| --- | --- | --- | --- |
| workspace-write，父目录 `中文 项目` | 退出 1，`Failed to delete file ...` | 目标仍存在 | 3，Add / Move / Delete 各一次 |
| workspace-write，父目录 `中文 项目-sandbox` | 退出 0，`D 重命名 文件.txt` | 目标不存在 | 3，Add / Move / Delete 各一次 |
| danger-full-access，父目录 `中文 项目` | 退出 0，`D 重命名 文件.txt` | 目标不存在 | 0 |

证据为 [sandbox-delete-comparison.log](../../../builds/termux-1.0.0.4-user-tests/sandbox-delete-comparison.log)，SHA256 `9a62ea7782b0279e58755240b22cb6851b73f692d1e712172e7ff25d497282c6`；[delete-investigation-latest.json](../../../builds/termux-1.0.0.4-user-tests/delete-investigation-latest.json) 逐项保留审批数量、工具输出与最终文件状态。两个 workspace-write 控制没有出现审批数量差异，不能以“多一次审批”解释结果。

`-sandbox` 路径和 danger-full-access 是隔离诊断控制，未改主应用设置，不应推荐为产品修复。

## 源码支持的调用链与证据边界

核对来源是认证 Termux 配方指定的 [rust-v0.174.0 源码归档](../../../builds/termux-1.0.0.4-user-tests/upstream-source/rust-v0.174.0.tar.gz)，SHA256 `e0348cac37dcd3bf0edb6802c24516f79121e80f0fc65f9ca2fba3fc3b5d5e53`。以下路径相对归档根目录：

九个源码成员的完整归档路径、成员 SHA256、精确行号及相关摘录见 [delete-source-analysis.json](../../../builds/termux-1.0.0.4-user-tests/delete-source-analysis.json)。其中 `sourceDerived` 与 `deviceObserved` 分开记录，便于区分内部调用链推导和直接真机观察。

1. `codex-rs/sandboxing/src/manager.rs` 的 `get_platform_sandbox` 仅选 macOS、Linux、Windows；Android 目标进入 `None`。要求平台沙箱的 helper 在选不到后端时返回 `SandboxTransformError::SandboxUnavailable`。`exec-server/src/sandbox_selection.rs` 为文件 helper 选择 `SandboxablePreference::Require`。
2. `file-system/src/lib.rs`、`exec-server/src/local_file_system.rs` 根据上下文的全盘读写权限选择读、写后端。workspace-write 下允许全盘读，元数据读取可以不使用沙箱，而 remove 等写入仍进入 sandboxed filesystem。
3. `exec-server/src/fs_sandbox.rs` 将无法强制执行沙箱转换为 invalid-request `-32600`、`filesystem sandbox cannot be enforced on this executor`；`sandboxed_file_system.rs` 再转换为 `InvalidInput`。这是对应 Android 分支中首次失败原因的源码推导，尚未直接采到该次真机底层错误链。
4. `apply-patch/src/lib.rs` 的 Delete 外层上下文为 `Failed to delete file <path>`；写入工具 stderr 时使用 `error.to_string()`，没有输出完整 source chain。`core/src/tools/runtimes/apply_patch.rs` 依据整理后的工具输出判定是否应按沙箱拒绝重试。
5. `sandboxing/src/denial.rs` 的关键词表包含 `failed to write file`、`sandbox`，缺少 `failed to delete file`。Add / Move 的写错误可被识别，Delete 的顶层文案会漏识别；当错误文案中的路径带有 `sandbox`，路径本身又会命中判断。这与上述路径控制相符。内部 attempt/重试链路来自源码核对，并非日志直接打印出的执行轨迹。

需要保持 `follow_symlinks` 的真实条件：会话运行时使用 `attempt.sandbox_requested || !should_sandbox(...)`，并非恒为 false。不能把首次沙箱尝试、获准后的恢复尝试与 standalone 的选项混为一谈。Termux 配方归档内的补丁未修改以上关键分支；仍不将原始二进制在本应用中的结果等同于在真正 `com.termux` 应用内完成复现。

## 可审核的最小复现

探针实现见 [delete_probe.py](../../../builds/termux-fix-probes/delete_probe.py) 的 `DELETE_PROBE_SANDBOX_CONTROLS` 分支，设备驱动见 [run-v4-sandbox-delete-probe.py](../../../builds/run-v4-sandbox-delete-probe.py)。这套驱动会重新安装临时诊断 APK，需要先按现有构建脚本准备包含当前探针的同签名诊断包，并使用 `stage_original.py --serial <adb-serial> --port 5038` 准备精确原始二进制；当前任务已清理设备上的诊断组件与二进制，脚本不能在缺少这些前置条件时直接重跑。

不依赖桌面产品 UI 的最小协议步骤如下：

1. 在可写物理私有临时路径中创建项目和独立 CODEX_HOME；第一个项目的完整路径不含 `sandbox`。以 Termux 原配 preload 启动原始 CLI 的 `app-server`。
2. 执行 `initialize` 并声明 experimentalApi，发送 `initialized` 通知，随后 `thread/start` 设置物理 cwd、`approvalPolicy=on-request`、`sandbox=workspace-write`、`ephemeral=true`，再 `turn/start`。本地 Responses 替身逐次返回下节的 Add、Move、Delete 原生工具调用；每个 `item/fileChange/requestApproval` 均返回 `decision=accept`。
3. 核验每次工具退出码与实际文件状态；本轮普通路径的结果为 Add / Move 成功、Delete 失败且目标仍在。不能只检查 `turn/completed`。
4. 在全新临时配置和项目中重复相同协议，只将项目父目录增加 `-sandbox`；本轮 Delete 成功。第三项在另一套全新临时配置中保持普通父目录并使用 danger-full-access，Delete 也成功。对照结束移除任务专用临时文件与诊断组件。

这是诊断复现程序，不是要求用户对真实项目更改目录或放宽权限。

## 修复建议与当前状态

建议上游将沙箱不可用/拒绝作为结构化错误传播，并让恢复逻辑检查错误类型或保留的 source chain；向用户输出简洁文案时仍应保留诊断原因。不要仅增加 `failed to delete file` 字符串：当前路径中的 `sandbox` 已证明文本扫描会把数据误当错误类别。回归应覆盖 Add / Update / Move / Delete、沙箱不可用与权限拒绝，并确保路径是否含 `sandbox` 不影响错误分类；不能通过放宽主权限解决。

主应用仍为 1.0.0.4 / versionCode 102，未覆盖安装，主设置与用户测试文件未改动。临时 `com.ai.codex.regression`、应用私有原始二进制与探针日志、`/data/local/tmp/codex-round2-original` 均已移除并回读验证，见 [delete-diagnostics-cleanup.json](../../../builds/termux-1.0.0.4-user-tests/delete-diagnostics-cleanup.json)。本地诊断证据保留。是否先做自用 CLI 修复或提交上游 issue，仍按用户约定先讨论；本轮未执行两者。

## 已观察到的最小序列

在独立临时 CODEX_HOME、本地 Responses 模型替身、物理 cwd、on-request 审批下，依次返回普通原生 apply_patch 工具调用，前端对每次文件操作正常批准：

    *** Begin Patch
    *** Add File: original.txt
    +one
    *** End Patch

    *** Begin Patch
    *** Update File: original.txt
    *** Move to: moved.txt
    @@
    -one
    +two
    *** End Patch

    *** Begin Patch
    *** Delete File: moved.txt
    *** End Patch

本机探针使用中文/空格文件名。Add 成功；Move 成功且原文件被移除；Delete 返回 Failed to delete file，目标文件仍存在并能读取。不能仅凭 turn/completed 或探针进程退出 0 判断补丁全部成功，应检查每个工具结果和文件状态。

## 较早阶段的基础对照

- 关闭 code mode、只加载 Termux 原配 libtermux-exec-linker-ld-preload.so，经过 linker 启动 CLI，普通 apply_patch 的 Delete 仍失败。
- 物理共享目录和私有目录都复现，审批请求均被允许。
- 独立 exec-server 的 fs/getMetadata（followSymlinks false/true）成功；fs/remove 使用 recursive false、force false，在两种 followSymlinks 设置下均成功。
- /sdcard 的 no-follow 路径失败是另一个问题，改为 /storage/emulated/0/... 可以解决相对 Add，不会同时解决 Delete。

这些初步对照排除桌面 UI、code mode、定制兼容库和共享存储删除权限作为唯一必要原因。下节补充的原始二进制对照进一步排除了前缀重定位作为必要触发因素；本应用运行上下文仍需单独隔离。

## 第一阶段原始 CLI 对照（2026-12-07，历史记录）

以下保留本轮路径控制之前的阶段状态；当时尚未定位的分支现已由文首源码与路径控制补齐，待清理项也已完成清理。

ADB 重连后，已使用认证 Termux 包 `codex_0.174.0_aarch64.deb` 中精确未修改、未重定位的二进制完成两个控制。诊断在 `com.ai.codex` 的应用上下文内运行，采用仅 Termux 原配 preload、独立临时 CODEX_HOME、本地回环 Responses 模型替身及合成文件；没有真实账号或模型服务调用。

| 入口 | 条件 | 实际结果 |
| --- | --- | --- |
| `app-server` 会话的 native apply_patch | 物理共享 cwd，workspace-write，on-request；每次文件审批正常批准 | Add 成功；Move 成功并移除旧文件；Delete 返回 1，目标仍存在 |
| 同二进制的 `--codex-run-as-apply-patch` standalone 入口 | 独立私有临时文件，无会话沙箱上下文 | Delete 返回 0，输出成功，目标已不存在 |

身份记录见 [stock-binary.json](../../../builds/termux-1.0.0.4-user-tests/stock-binary.json)：包 SHA256 `c1a61e430648befe6b0ade4e83a5d2376dcdba81e657982239ee44087b353f6c`；原始二进制 SHA256 `377ffe694d6d017f493d3109d5d25d88a4daef4331d7a9feee3bb30c00de397b`，277346696 字节。逐项工具结果及文件状态见 [original-cli-comparison.log](../../../builds/termux-1.0.0.4-user-tests/original-cli-comparison.log) 的 `originalBinary=true` 用例和 `ORIGINAL_STANDALONE` 结果；`DELETE_PROBE_DONE` 仅表示诊断完成。

据此，自定义兼容库和前缀重定位不是此故障的必要触发因素；独立入口能删除文件，也排除了 Android 普遍禁止删除的解释。当前调查范围收敛至会话内处理相对 standalone 的文件系统、沙箱上下文和选项差异；顶层 `Failed to delete file` 仍隐藏具体底层原因。尚未在真正的 `com.termux` 应用内复现，不能将“原始二进制已测”写成“标准 Termux 应用已复现”，也不能据此确定应向哪个仓库报告。

该阶段主应用保持 1.0.0.4，未覆盖安装或修改上游代码，未提交公共 issue；临时 `com.ai.codex.regression`、应用私有原始二进制 `/data/data/com.ai.codex/env/tmp/codex-round2-original` 和 `files/termux-regression-probe.log` 当时仍存在，后续已清理并验证。本地日志保留。

## 后续可选调查与公开前准备

1. 如需确认标准 Termux 应用是否同样受影响，需在真正的 `com.termux` 应用内执行相同原生补丁序列；当前已完成的是原始二进制在 `com.ai.codex` 上下文的对照。
2. 如需把源码推导的首次错误进一步变成真机直接证据，采集 Delete 首次失败的完整 source chain；当前错误识别与重试缺陷已经由源码和路径控制定位。
3. 已完成一轮公开查重；获得用户授权后，优先向现有 `openai/codex` #18534 补充不含私人会话、账号和真实项目文件的 Android 复现，发布前再次核对帖状态及适用版本。
4. 若需要改 CLI 本身，先与用户讨论。当前不维护本地 CLI 补丁，也不降低审批或 no-follow 检查。

历史证据：工作区 builds/termux-four-groups-review/native-delete-comparison-3.log、final-delete-comparison.log；探针 builds/termux-fix-probes/delete_probe.py。此前“未重定位二进制尚未执行、断开前已清除”的记录属于更早停止点，已由原始 CLI 对照及本轮路径控制和清理记录更新。builds/termux-1.0.0.4-user-tests/verification.json 保留用户四组测试解析时的历史快照，其原始 CLI 未执行、诊断组件未安装等字段不代表最新状态；原构建报告和原始会话证据未改写。
