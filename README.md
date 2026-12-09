# Miracast Fit

当源内容与显示屏长宽比不一致时，若不拉伸则有两种处理：产生黑边的 contain 和进行裁切的 cover。当使用手机 Miracast 投屏到显示器上，播放 16:9 内容时，由于手机屏幕更细长，contain 产生了黑边；而当 Miracast 串流到 16:9 显示器上时，再发生了一次 contain，最终导致在 16:9 的显示器上播放 16:9 内容，上下左右都有黑边。而 DLNA 在兼容性和覆盖面上存在问题，于是有了此项目。

LSPosed 模块，画面适配作用域为系统框架。Hook 了手机主屏横向镜像到横向 Miracast 接收端时的逻辑，可在模块 UI 中选择添加黑边的 contain（系统默认）或居中裁切的 cover 两种模式。选择居中裁切即可切去黑边，手机短边与显示器短边一致，长边边缘部分被裁去。切换后转为竖屏再转回横屏，或重新连接投屏，即可生效。

仅在小米 17 Pro (pandora)、HyperOS OS4.0.8.0.XBLCNXM 上测试有效。代码由 LLM 生成。

另外，除了在模块 UI 内切换，也可用 ADB 直接切换。选择 contain：

```sh
adb shell settings put global miracast_fit_landscape_cover 0
```

选择 cover：

```sh
adb shell settings put global miracast_fit_landscape_cover 1
```

HyperOS 4 上勾选小米互联通信服务（`com.milink.service`）后还可以修改音频投放模式。「系统默认」跟随 HyperOS，「始终保持在本机」沿用手机原本媒体输出，「始终投放到目标设备」将音频始终投放到目标设备。切换选项时立即生效。
