# 防止烧屏（Antiburn）

防 OLED 烧屏工具，当前版本 **v3.4.26（versionCode 168）**，包名 `io.github.wumisc.antiburn`。

OLED 像素随点亮时长累积衰减：状态栏的时钟、信号、电量，导航栏按键，短视频里固定不动的点赞、评论按钮，长期停在一处会留下擦不掉的残影。模块让它们别一直亮在同一处：能透明化就透明化，不能就周期遮盖、像素微移，把累积曝光摊开。

本仓库既是 **LSPosed 平台安装入口**，也是**完整源码与文档仓库**：`antiburn-lite/` 是模块源码，`tests/` 是本地验证套件，`docs/` 是逐版本说明。开发与 issue 以主仓库 [wumisc/antiburn](https://github.com/wumisc/antiburn) 为准，两边源码同步。

## 反馈

遇到问题、想要功能，最快的路是 App 里点 **功能设置 › 反馈问题**（v3.4.1 起）：一句话描述现象，自动附上机型、系统版本与最近日志。

也可以到主仓库开 issue：**https://github.com/wumisc/antiburn/issues**

- 附上机型、ROM 版本、Android 版本、LSPosed 版本、模块版本号，以及「诊断日志」导出的 `antiburn.log`；缺日志基本只能靠猜。
- 本仓库的 issues 被 LSPosed 平台统一禁用，留言看不到，请不要在这里提。

## 安装

1. LSPosed 里启用模块，作用域勾选 **系统框架（com.android.systemui）**；要让 App 内隐藏生效，再勾选目标视频 App。
2. 安装包用独立正式签名（`CN=Antiburn, O=wumisc, OU=Release, C=CN`）。**3.4.0 起签名与 3.3.x 不同**，覆盖安装会失败，请先卸载旧版再装。
3. 像素位移 / 遮盖按首页提示开对应开关；无障碍兜底通道可选。

## 两种运行方式

- **LSPosed 模块**（root + LSPosed）：透明化 / 隐藏状态栏、导航栏与抖音、红果、快手、B站各区域，可像素微移；前提是模块被注入目标进程。
- **无障碍遮盖**（免 root）：按周期盖黑系统栏，按比例遮盖四个视频 App 的右侧列、顶部、底部，触摸完全穿透；做不到透明化与像素偏移。

同一 APK 二选一：首页「运行方式」选引擎，再打开「防烧屏总开关」，总闸关着时一切隐藏与遮盖都不生效。

## 功能

- 状态栏、导航栏独立开关；周期时长在「功能 → 通用」调整
- 抖音、红果短剧、快手、B站各自独立卡片，分区隐藏互不干扰
- 名单三态：白名单豁免 / 黑名单仅命中保护 / 关闭，两份独立保存
- 七套界面适配（HyperOS / MagicOS / ColorOS / OriginOS / HarmonyOS / Flyme / AOSP），按机型自动识别
- 进直播间自动暂停隐藏，退出恢复；固定控件微移 2~3px，画面可见、触摸照常
- 悬浮球、诊断日志、旧版 Hook 自检、一键重启系统界面；配置改动即时落盘
- 待机低功耗：配置预取与遮盖服务自适应降频，灭屏停车；日志只在状态变化时落盘
- 公益找孩子板块：家寻宝贝 / 宝贝寻家两类各两张卡，数据走独立接口 [antiburn-missing-kids](https://github.com/wumisc/antiburn-missing-kids)

## 目录

```
antiburn-lite/   模块源码（Android，Java + 少量 Compose/Kotlin）
tests/           本地验证套件（javac 直跑，不需要模拟器）
cf/              日志上传后端（Cloudflare Pages Functions + D1）
docs/            版本说明与设计记录
.github/         issue 模板
assets/          图标与商店素材
```

## 版本

当前 **v3.4.26（vc168）**。历史版本与安装包见本仓库 [Releases](https://github.com/Xposed-Modules-Repo/io.github.wumisc.antiburn/releases)；逐版本变更说明在 `docs/`。

## License

GNU Affero General Public License v3.0，见 [LICENSE](LICENSE)。
