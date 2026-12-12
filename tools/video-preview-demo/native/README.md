# 独立 Demo 图形补丁

此目录保留独立 Demo 的图形实验补丁，vendor 源码保持原样。1.0.0.7 主应用已采用 [tools/video 中的 KGSL KMS 修复](../../video/README.md)，按设备与实际探测结果选择图形路径；X11 GPU 复制和跳过交换预热仍仅用于 Demo 实验，默认关闭。

## Zink / KGSL 的 KMS 句柄

实际出现报错的是 Termux:VA 驱动包中的 Mesa 27，不是单独用于桌面 Zink 的 Mesa 26。Mesa 27 固定来源为 lfdevs/mesa-for-android-container，提交 406c855703729224ee9eb2cbe9334f687167f99d。将 mesa-kgsl-kms.patch 应用到该版本后构建 libgallium-27.0.0-devel.so。

补丁只在 Vulkan 驱动为 Mesa Turnip，且屏幕 FD 与 /dev/kgsl-3d0 是同一字符设备时生效。KGSL 没有 DRM/KMS GEM 句柄，沿用 Zink 已有的无 KMS 分支返回无句柄，保留 FD 导出、原 DRM FD、VA 导入与真正 DRM 设备的行为。不是忽略所有 ioctl 错误或伪造有效句柄。

构建启用 freedreno,zink、gallium-va、termux-va-bridge，保留原 VA ABI。用与运行环境兼容的 ARM64 sysroot。编译器默认的交叉库搜索路径可能优先于 sysroot；链接参数必须显式优先 sysroot 的 usr/lib/aarch64-linux-gnu，检查版本化符号不能高于目标环境。不要替换手机上的 libc。

通过 build.py --va-gallium /path/to/libgallium-27.0.0-devel.so 打包。原始发布归档仍校验固定 SHA-256；只替换一个 Gallium 文件，保留 VA 桥、EGL、GBM 和 Turnip 原库。driver.json 的内容摘要改变后，Demo 会准备新的独立驱动目录，覆盖安装无需清空数据。验证时必须检查实际库映射、VaapiVideoDecoder、kIsPlatformVideoDecoder、播放时间、丢帧以及 X11 实际出画面。

## X11 FD 上传与 GPU 绘制

先对 Termux:X11 当前版本应用其项目已有的原生构建补丁，再将 x11-fd-copy.patch 应用到 lorie/src/main/cpp 的独立源码副本；Windows 源码先转换为 LF，否则原有 patch 可能失败。使用 Android NDK r29、arm64-v8a、android-24 构建 Xlorie，输出到单独的 JNI 目录并给 build.py --x11-jni 使用。主 vendor 目录保持原样。

仅 Demo 的 egl-copy 测试在 X11 引擎启动前设置 DEMO_FD_COPY=1。零 offset、4 字节对齐且容纳宽度的 raw FD 可以上传纹理，再由 GPU 绘制到 AHardwareBuffer；其余来源保持原路径。保留 CPU 访问同步、源/目的引用和完成 fence，缺少根缓冲区或尺寸不符仍处理待完成队列。正常绘制共用一次 copy/draw fence。

这是纹理上传与 GPU 绘制，不是 DMA-BUF 零复制。后续实验按 damage 矩形合并 y 行带，上传完整 stride 的所需行，不进行 CPU 图像打包；damage 覆盖全帧时仍上传全帧。原始 FD 不能直接假定为 AHardwareBuffer，也不能通过强制翻转或省略同步换取数字。是否启用由真机对照决定；先检查实际 X11 复制命中和画面，再比较性能。

egl-no-prewarm 和 egl-copy-fast 额外在 Android 渲染进程设置 DEMO_SKIP_PREWARM=1，分别对比交换后预热以及和 GPU copy 的组合。它只跳过 eglSwapBuffers 后的 1×1 clear 与预热等待，保留源纹理与根缓冲区的完成 fence；普通播放和其他测试维持原预热。DEMO_X11_TIMING=1 使原生层定期记录各阶段耗时。实验结论以测试报告为准，默认不启用。
