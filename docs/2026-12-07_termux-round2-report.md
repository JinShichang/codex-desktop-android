# Termux 1.0.0.4 四组测试修复与待办

日期：2026-12-07（Asia/Hong_Kong）。类型：运行时兼容分析，flavor = null。

后续更新：用户已安装 1.0.0.4，原四组测试中除 apply_patch Delete File 外均通过，包含恢复升级前旧对话。详见 [安装后真机复核](2026-12-07_1.0.0.4-device-review.md)。下文“首次离线交付状态”和“首次离线停止点”保留首次离线交付时的历史状态。

最新进展：Delete 已通过原始 CLI 和路径关键词对照定位到上游沙箱错误识别/恢复缺陷；未修改 CLI。`workspace-write` 普通路径失败，仅父目录加 `sandbox` 后成功，临时 `danger-full-access` 也成功。详见 [调查与最小复现](issues/termux-apply-patch-delete-investigation.md)。本轮临时包、原始 CLI 副本和手机诊断日志均已清理；主应用保持用户安装的 1.0.0.4/102。

## 首次离线交付状态（历史）

已构建本地候选 **1.0.0.4 / versionCode 102**，包含命令别名修复和共享存储路径适配。主应用仍是手机上原有的 **1.0.0.3 / versionCode 101**；没有覆盖安装、发布、推送 Git 或提交公共 issue。用户准备休息并断开手机，任务在完成电脑端验证后停止。

- 候选 APK：工作区 builds/codex-1.0.0.4/candidate-final/Codex-Android-1.0.0.4-full.apk。
- 大小：1,441,862,793 字节。
- SHA-256：ff41d3d2cb51a145345e0207d9af8be6cd6df39f17e3aa10b1e842b86a873c22。
- 原签名证书 SHA-256：39d204ce0a7ee777f4aa0aab5085d6669e1dc744463912f31509eafea74b0d31。
- 本版 deviceQualified=false。源码/宿主测试、真实 ASAR 回调测试和新版 APK 的完整真机验收是不同范围。

## Evidence：证据

证据均保存在工作区 builds/；文件哈希见 builds/codex-1.0.0.4/evidence-manifest.json。原始用户会话包含私人信息，不作为公共 issue 附件。新探针使用临时 CODEX_HOME、本地模型替身和独立临时文件，不请求真实模型或读取账号。

| ID | 本机 source_ref | 条件与结果 |
| --- | --- | --- |
| E-01 | termux-four-groups-review/coreutils-dispatch-probe.json、fixed-dispatch.json | 原兼容层将 ls/mktemp 的软链接解析成 coreutils；保留调用路径后，ls 和 mktemp 按各自 applet 执行，错误退出码也正确。 |
| E-02 | termux-four-groups-review/final-delete-comparison.log | 实际 app-server 在物理 cwd 下相对新增、嵌套新增、修改、重命名成功；显式 /sdcard 写入仍被 no-follow 拒绝。Delete 失败；独立 fs/getMetadata 和 fs/remove 成功。 |
| E-03 | termux-four-groups-review/native-delete-comparison-3.log | 关闭 code mode、仅使用 Termux 原配预加载库时，批准后的普通 apply_patch Delete 在共享及私有目录仍失败；同轮 Add/Move 成功。原配库通过 linker 启动时无法定位 code-mode helper，相关 code-mode 用例不作为补丁比较依据。 |
| E-04 | termux-round2-verification/asar-upgrade-round2-report.json | 真实官方桌面资源重建 1.0.0.2 与 1.0.0.3 适配状态，再升级到 1.0.0.4；幂等性、JS 语法、实际请求准备回调均通过。未改成员保持逐字节一致。 |
| E-05 | termux-round2-verification/host-tests.log、node-tests-complete.log | 23 组 Linux 宿主回归、20 项 Node 测试通过；后者含离线独立无头 Edge 的 DOM 测试。最初 WSL 运行缺少 Playwright，使用已有 Windows 依赖补齐测试后全通过，未改代码绕过测试。 |
| E-06 | codex-1.0.0.4/android-test-summary.json、candidate-final/build-report.json、signature.txt | Android 2360 项测试通过；最终 APK 清单、payload、签名/对齐和版本验证通过。打包的两个桌面适配文件与当前源码完全相同；库中不存在本轮诊断标记。 |
| E-07 | termux-round2-verification/device-cleanup.json | 断开前删除本轮临时原始 CLI 和探针日志，卸载 com.ai.codex.regression，包路径查询为空；仅按精确临时 CODEX_HOME 扫描旧探针进程，没有匹配项。确认主版本仍为 1.0.0.3。 |
| E-08 | termux-1.0.0.4-user-tests/verification.json | 用户安装 1.0.0.4 后四组实测：命令、相对新增/修改/重命名、Python/Node/Git/退出恢复及旧聊天恢复通过；原生补丁 Delete 失败。该文件保留当时快照，不代表后续诊断状态。 |
| E-09 | termux-1.0.0.4-user-tests/original-cli-comparison.log、stock-binary.json | 认证包的未修改、未重定位 CLI 在会话内 Add/Move 成功、Delete 失败；同二进制 standalone Delete 成功。 |
| E-10 | termux-1.0.0.4-user-tests/sandbox-delete-comparison.log、delete-investigation-latest.json | 精确原始 CLI、原配 preload、私有合成文件：workspace-write 普通路径 Delete 失败，父目录仅加 -sandbox 后成功，全权限临时配置普通路径也成功。各项工具退出码与目标存在性均作断言。 |
| E-11 | termux-1.0.0.4-user-tests/delete-diagnostics-cleanup.json | 临时诊断包卸载成功；私有原始 CLI、探针日志及公共暂存文件经存在性查询确认移除；主应用版本 1.0.0.4/102。 |
| E-12 | termux-1.0.0.4-user-tests/delete-source-analysis.json、upstream-status-check.json | 精确版本源码归档/成员哈希与关键行摘录；只读上游查重发现 Open 的同症状 #18534。首次内部错误链按源码推导，未从运行中二进制直接采出；当前 main 未构建或运行。 |

## Findings：问题及处理

| ID | 来源判断 | 处理状态 | evidence_ids |
| --- | --- | --- | --- |
| F-01 命令 applet 身份丢失 | 我们的 linker 启动适配缺陷 | 已修复并进入候选 APK。执行及 shebang 保留调用路径；另用 canonical target 做私有程序分类和 self-exe 标识。 | E-01、E-05、E-06 |
| F-02 共享目录别名进入 CLI 的 no-follow 文件系统 | 我们的跨运行时路径集成遗漏；CLI 拒绝路径祖先符号链接本身是既有检查 | 已修复源码并进入候选 APK。由 Android 在已有存储授权时提供物理卷路径，在本机桌面的请求准备层转换 cwd 和对应可写根；不改 byte-stream 中继。工具页显示规范项目路径。 | E-02、E-04、E-05、E-06 |
| F-03 apply_patch Delete File 失败 | 上游 CLI 的沙箱错误识别/恢复缺陷；路径关键词对照验证，精确原始 CLI 同样复现 | **已定位，尚未修复。** Delete 隐藏底层错误后不含检测关键词；Add/Move 的写错误含检测关键词而可恢复。未维护私有 CLI 补丁，后续按用户原则讨论处理方式。 | E-02、E-03、E-09、E-10 |
| F-04 Python input() 的 Ctrl+C 需要补换行 | 独立原始 PTY 加原配 Termux 库也复现；不是仅 CLI 中出现的问题 | 记录为当前嵌入式 Python/PTY 运行环境限制，按用户原则暂不修。select 等待和普通会话取消另有成功对照。 | E-02 及本目录较早原始 PTY 日志 |

F-01 的测试覆盖真实 ELF、中文/空格链接名、PATH 搜索、脚本解释器链接、清空环境后的四种 exec API、PID/cwd/进程组和退出码；它不表示支持所有任意 argv[0] 覆写场景（例如完整 exec -a 语义）。

F-02 只转换 /sdcard、/storage/self/primary 这两个主存储别名，且仅用于本机 Termux 线程/轮次准备请求；远端连接、会话历史文件、用户提示词、补丁正文和审批决定不重写。用户自建链接和含 .. 的后缀不做 realpath 或折叠，留给原生文件检查。显式把 /sdcard/... 写进补丁仍可能被拒绝，应使用物理路径或规范 cwd 下的相对路径。未携带 cwd 的旧会话恢复请求也不会凭空生成 cwd，需在实际界面复验恢复行为。

F-03 的原始 CLI 对照和后续关键词对照现已完成。源码的沙箱拒绝检测包含 `failed to write file`、`sandbox`，不含 `failed to delete file`；补丁失败输出只保留顶层 `error.to_string()`。真机仅改变目录名即改变 Delete 结果，验证了文本检测的缺陷。匹配源码进一步推导：Android 没有平台文件沙箱 backend，workspace-write 的 remove 在准备强制沙箱 helper 时失败，具体底层 error chain 未从真机直接采出。两个 workspace 用例均各有三次审批，不能描述为多弹一次审批。原始 CLI 仍在本应用上下文运行，尚未验证真正的 com.termux 应用。详见 [待提交的本地调查草稿](issues/termux-apply-patch-delete-investigation.md)。

## Path：调用链

P-01，path_type=callflow：桌面请求准备 → 仅本机的主存储别名转换 → 原有审批与 JSON-RPC → stdio 中继 → Android linker → Termux CLI。F-02 发生在前端路径准备，不解释、拦截或重写中继中的工具调用。

P-02，path_type=callflow：CLI → exec/spawn → linker 适配 → 保留 ls/mktemp 的调用文件名 → coreutils applet。原来的 realpath 输出作为启动目标时丢失名字；F-01 将调用路径和程序分类身份分开使用。

P-03，path_type=callflow：会话补丁 → workspace-write 文件写入沙箱 helper 准备失败（源码推导）→ 顶层错误文本 → 关键词识别决定是否进入获准恢复。Add/Move 的 `Failed to write file` 命中；普通 Delete 的 `Failed to delete file` 未命中；路径含 `sandbox` 则 Delete 也命中并成功（E-09、E-10）。standalone 与临时全权限控制成功，排除普遍无法删除；不把全权限或改目录名作为产品修复。

## 本轮后续决策

调查与清理已完成。原生 Delete 是可稳定复现的局部功能缺陷；基础命令、Add/Update/Move 和旧聊天恢复已通过。只读查重发现现有 Open 的同症状报告 #18534，建议获得用户同意后补充 Android 复现；若希望临时修改 CLI，也需先讨论。当前未改上游代码、未提交 issue 或评论、未生成新主应用版本。用户数据和四组测试目录保持原状；完整证据索引在工作区 `builds/termux-1.0.0.4-user-tests/delete-investigation-latest.json`。

## 首次离线停止点与下次验收（历史）

1. 待用户下次连接手机，验证候选 APK 的精确原生库与桌面项目恢复链；当前未升级主应用。
2. F-03 继续隔离，确认是标准 Termux/CLI 问题后，再按严重性与用户商量本地补丁还是上游 issue。公共提交必须另获授权。
3. 保持原生 Termux CLI；不恢复旧 Rust 分支、Python 执行器或 Debian node_repl 兜底。F-04 暂不处理。
4. 本轮源码及前轮 1.0.0.3 的已有改动仍未提交 Git；没有丢弃或覆盖此前修改。所有本轮启动的本地构建/测试命令已结束。
