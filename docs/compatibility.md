# 兼容性与验证

**本源码版本只在一加 13（PJZ110）上做过真机测试。** 测试配置为骁龙 8 Elite、24 GB RAM、Android 17（API 37）、ARM64、Linux 6.6.118。其他机型和 ROM 的可用性未经验证。FoldGPT 上游的折叠屏测试属于它自己的历史版本。

| 范围 | 已验证与待验证 |
| --- | --- |
| 桌面与后端 | 一加 13 已启动 Linux ARM64 桌面 `26.1103.31037`，GNU Codex 后端 `0.167.0` 成功初始化，配置、账号和模型列表接口正常。 |
| 本地执行 | 独立应用 UID 真机探针验证了文件读写、退出码、取消、超时、子进程回收和基本 PTY。测试机内核未启用 Landlock，显式要求受保护执行的请求需要相应后端。 |
| 手机操控 | 真机曾确认无障碍服务已连接，Codex 可发现 phone MCP 的 15 个工具。Root 后台屏、Shizuku 和无线 ADB 通道尚无完整的设备验收记录。 |
| 显示与日常使用 | 简体中文桌面已启动。全屏、圆角光效、旋转和长时间后台使用需按当前包与实际 ROM 分别验证。 |
| 首次安装 | 已有环境上的覆盖安装与从公开源码准备全新设备是两条路径，后者的完整流程仍待验证。 |

[后端与环境架构](architecture.md) · [普通 UID 诊断工具](../tools/phone-probe/README.md) · [手机操控记录](phone-mcp-dshgo-port.md)

## PRoot 嵌套 exec 与 seccomp 模式选择

PRoot 可用 `SECCOMP_RET_TRACE` 加速路径翻译，依赖 `PTRACE_EVENT_SECCOMP` 事件。在当前
Android 内核上该加速路径不可靠：guest **第二次** `execve` 之后 tracee 以 `SIGSEGV` 结束，
调用方只会看到下面这一行，既没有 Python 栈也没有 PRoot 自身诊断：

```
proot info: vpid 1: terminated with signal 11
```

已在一加 13（Android 15、内核 5.15.149）上用品包里同一套库复现，既发生在带 seccomp
过滤器的应用进程中，也发生在同一挂载命名空间内**没有**继承过滤器的 root shell 中，
因此触发点是随包引入的加速路径本身，而不只是应用进程继承的 zygote 过滤器。

单次直接 `execve` 仍然正常，因此该问题只在 guest 需要二次 exec 时出现——keyring 准备
（`env` 再 `python3`）、包安装、运行环境冒烟检查和桌面会话都属于这一类。表现为启动时
停留在准备阶段并累计失败次数，随后运行意图转入 `suspended`，报错为
`Private provisioning process failed: exit=255 stage=UNKNOWN code=NO_RECOGNIZED_DIAGNOSTIC`。

因此 PRoot 启动点不再无条件关闭加速，而是先跑一次真实探针再决定：

- 安装准备、桌面会话和普通 Python 工具入口会执行一个固定的嵌套启动测试。只有 PRoot
  实际报告已启用 seccomp 加速，且嵌套 exec 正常返回标记时，才保留加速；否则再验证关闭
  加速的兼容模式，通过后才设置 `PROOT_NO_SECCOMP=1`。两种模式都失败时终止原操作，
  不执行安装脚本或用户任务，也不把设备永久标记为"不支持"。
- 探针复用本次要用的那套 PRoot 启动（库、rootfs、环境都相同），因此测的是真实路径，
  而不是另一份近似环境。
- 结果保存在应用私有目录 `files/.proot-compat/`，按系统指纹、内核、APK 原生库位置及
  文件元数据、实际 rootfs 路径区分。更换系统、APK 原生库或运行环境会重新探测。缓存只
  保存模式与原因，不保存账号或会话。普通 Python 工具与 Java 应用进程分开探测，避免
  直接复用不同执行入口的结果。
- 不使用探针的启动点（必须立即执行用户工作的场景）仍可用
  `ProotEnvironment.disableSeccompAcceleration` 直接固定兼容路径。
  `tools/ci/test_proot_launch_environment.py` 同时接受这两种写法，阻止新增启动点遗漏。

这里关闭的仅是 PRoot 的 seccomp 加速，不会关闭 Android 的 seccomp 安全策略。受保护 GNU
执行器原有的 `PROOT_NO_SECCOMP=1` 涉及路径转换与权限过滤顺序，继续保留。`PROOT_NO_SECCOMP`
只由 PRoot 读取，不会进入 guest 环境（guest 环境始终由 `env -i` 显式给出），也不改变任何
沙箱或权限边界。主机测试覆盖自动选择、兼容回退、缓存失效、超时和 Python `-I` 入口；
具体 Android 机型的加速可用性与性能仍需实机验证。

### 桌面会话：chroot 优先于 PRoot

在应用的 `untrusted_app` 域里 PRoot 无论加速还是兼容模式都会死在 `signal 11`，因为该域
不允许 tracer 需要的那次 ptrace。真机实测（一加 13、KernelSU）：同一台设备上
`CodexChrootChannel` 的 chroot 通道不需要 ptrace，走的是 root 功能已有的 su 路径，桌面
会话因此优先选 chroot，PRoot 只作为无 root 时的回退。启动时会打
`CodexChroot: desktop session backend=chroot|proot`，可据此判断实际后端。

### chroot 会话的网络边界（已知限制）

chroot 只解决 ptrace，不改变 SELinux 域。实测一加 13：会话能渲染界面，但登录页所有
侧向请求失败（Statsig、`/ces/v1/rgstr`、`/wham/usage` 返回 432），表现为
`Workspace routing is unavailable`。

定位过程与结论：

- 会话内的 DNS 解析直接返回 `gaierror: Temporary failure in name resolution`。
- `getent hosts` 走的是 `/etc/hosts` 之外的查询路径，在同一个环境里能解析出
  198.18.2.x，说明解析器配置本身没问题。
- 从 root 身份在同样的命名空间、同样的 rootfs 里直连 DNS 服务器成功（rcode=0，
  有应答）；改成 uid 10430 后，连 `connect()` 都返回 `EPERM`。
- 补回应用自身的补充组（含 3003 inet）仍失败，因此**缺组不是根因**。
- 结论：这是 `untrusted_app` 域的网络策略限制，不是本项目的代码缺陷。chroot 会话
  因此只能保证界面可用，联网能力受 Android 域策略约束。

## 设备验收

### v76 至 v80 本地测试版

桌面客户端升级为 `26.1117.31558`，GNU 后端升级为 `0.171.0`；包含 Android openat 路径兼容修复和手机操控上游更新。用户已反馈修复包、启动页调整及 v79 最近列表持续加载修复测试无异常。该反馈不等于所有高权限通道、ROM 或首次安装路径均已验收。

v80 将 APK 与完整环境分开。此前 v80 本地构建的小 APK 为 63,249,080 字节，配套环境包为 1,367,052,023 字节；该构建的 1432 项自动化测试、生产 Java 解包器实包提取、3988 项不可变启动清单验证、ARM64 QEMU 依赖检查及 APK 签名与对齐检查通过。上述检查在主机执行；v80 的 Android 首次安装、所有文件访问授权和 Download 自动检测完整流程仍待真机验证。 [安装说明](split-release.md)

源码最终检查另发现并修复首次拆分安装显式使用 `/usr/lib/chatgpt` 时被启动配置探测拒绝的问题：仅增加该精确内置路径，保留版本化目录白名单和非法路径拒绝。该修复附带首次安装路径及路径别名/穿越拒绝回归测试；上述已有 APK 未包含此修复，需重新编译后再用于首次安装验收。

### v71 本地测试版：配置共享、图形与日志

Android 工具页可选择以下图形模式，默认自动，下次启动桌面生效：

- 自动：检查 KGSL 接口和自带库，执行限时 GLX 像素及着色器探测；成功才选择 Zink/Turnip，失败转为 Debian Mesa llvmpipe。
- 兼容：移除自带 Vulkan ICD/库路径强制选择，使用 Debian Mesa llvmpipe。CPU 渲染可能增加功耗并降低流畅度。
- 加速：明确要求自带 Zink/Turnip，探测失败会报错并提示改用兼容模式。

启动就绪同时使用文件事件与轮询，标记必须匹配本次启动 token。不是仅凭文件存在认定就绪。

在 Android 工具页点击“导出日志到 /sdcard/codex/log”，生成独立 ZIP。写共享目录需要用户已授予所有文件访问权限。
归档包括 runtime.log、最近启动异常、已知输入法/窗口管理器/文件选择器/图形探测日志、当前应用 UID 的有限 Logcat 和设备/版本信息。
每个文件最多导出末尾 2 MiB；不收集 config.toml、auth.json、钥匙串、会话或数据库。已知密钥模式会脱敏，分享前仍请检查内容。

Codex 在系统文件选择器中提供“Codex → .codex”，由独立 CC Switch 选择整个目录并保存持久读写授权，无需 Root 或 PRoot 内安装 CC Switch。
首次启动并初始化 `.codex` 后才显示目录。内容原子替换不会改变逻辑文档 ID；重建运行环境或清除数据后需要重新授权。
目录中的普通文件和子目录可以浏览、读写与创建；支持删除普通文件及空目录。不会展开符号链接，也不提供授权根的删除操作。
写入先暂存，可靠关闭后提交，后续读取等待提交完成。文件发生可观察的外部修改时拒绝覆盖。
这不是对 guest 全部写入者的全局文件锁；切换前应安全退出桌面客户端，保存后重新启动并建立新会话。
CC Switch 首版仅修改 config.toml，保留 auth.json 和实际钥匙串；文件读回一致不等于正在运行的 Codex 已切换。

实机需要验证：

1. 三种图形模式的冷启动、界面完整性及重新选择；其他厂商 GPU 的软件回退。
2. 导出 ZIP 能在共享存储找到、解压，并保留实际失败原因。
3. CC Switch 连接 Codex 目录，授权在双方应用和手机重启后有效；撤销后明确报错。
4. config.toml 的创建、长内容换短内容、读回和备份恢复；MCP、工作目录及其他字段保留。
5. 重新启动 Codex 后使用新服务商和模型，官方登录及钥匙串不丢失。

以下为通用设备验收：

1. 记录应用版本、桌面版本、后端版本和 Android ROM。覆盖升级前核对签名并保留原有项目、登录和运行环境。
2. 验证冷启动、登录回调、中文输入、竖横屏、键盘遮挡和显式退出。Android 的子进程额度由系统共享，需在实际使用条件下观察后台恢复。
3. 以测试项目检查消息回复、本地命令输出、文件写入和两个独立会话。共享目录工作区应使用实际已授权的路径。
4. 分别检查前台 MCP 的读屏和输入、用户接管与停止。将可选的 Root 后台屏和其他高权限通道单独验收。

记录实际输出和失败范围。主机检查、安装成功以及单次启动，分别只证明其对应的环节。 [构建指南](build.md) · [测试指南](../tests/README.md)
