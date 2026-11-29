package io.github.wumisc.antiburn;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.HashSet;
import java.util.Set;

/**
 * 配置读取（Hook 侧，运行在 SystemUI / 抖音 / 红果进程内）。
 *
 * 配置格式：/data/local/tmp/antiburn.conf，一行一个 key=value。
 *
 * 关键修复：旧版直接 FileReader 读 /data/local/tmp，但 SELinux 禁止 appdomain
 * 读 shell_data_file，导致 reload() 永远失败、模块始终跑默认值（"保存了没效果"）。
 * 现在按以下顺序取配置，且全部在主线程之外异步预取，避免 binder/su 阻塞 SystemUI：
 *   1) 直接读 conf（在允许的设备上最快，且兼容外部手工改配置）
 *   2) ConfigProvider（应用内镜像，绝大多数机型的实际生效通道）
 *   3) su -c cat（30s 节流，兼容 root 允许被 hook 进程调用的设备）
 * 另外：缺失的 key 保留上一次的值，不再被"重置成默认值"；
 * custom_poems 支持 \n 转义的多行值，并兼容旧版直接写多行的脏配置。
 */
public final class Config {

    public static final String CONF = ConfStore.CONF;

    public static volatile boolean enableStatus = true;
    public static volatile boolean enableNav = false;
    /**
     * 像素偏移（防烧屏的温和模式）。默认开启：它视觉无感，且与「隐藏」模式互补 ——
     * 隐藏降低点亮时间，偏移则把轮廓分摊到相邻像素，两者叠加才是完整防护。
     * 默认值与旧配置兼容：老用户 conf 里没有 enable_shift 时沿用此默认 true。
     */
    public static volatile boolean enableShift = true;
    public static volatile boolean enableDouyinTop = false;
    public static volatile boolean enableDouyinBottom = false;
    public static volatile boolean enableDouyinLike = false;
    public static volatile boolean enableDouyinRt = false;
    public static volatile boolean enableDouyinLt = false;
    public static volatile boolean enableDramaTop = false;
    public static volatile boolean enableDramaBottom = false;
    public static volatile boolean enableDramaLike = false;
    public static volatile boolean enableDramaRt = false;
    public static volatile boolean enableDramaLt = false;
    /** 红果「左滑查看详情」竖排引导条开关（按文案识别，默认关闭） */
    public static volatile boolean enableDramaSwipe = false;
    /** v2.6.8 快手 / 哔哩哔哩：每个 App 一个总开关，门控本进程所有区域隐藏 */
    public static volatile boolean enableKuaishou = false;
    public static volatile boolean enableBilibili = false;
    /** v2.6.8 快手 / B站 共用的四区域开关（对应 DouyinHook 已验证的四类几何容器） */
    /** v2.7.0：快手独立区域开关（与 B站完全独立，互不影响） */
    public static volatile boolean enableKsRight = false;
    public static volatile boolean enableKsTop = false;
    public static volatile boolean enableKsBottom = false;
    public static volatile boolean enableKsCorner = false;
    /** v2.7.0：哔哩哔哩独立区域开关 */
    public static volatile boolean enableBiliRight = false;
    public static volatile boolean enableBiliTop = false;
    public static volatile boolean enableBiliBottom = false;
    public static volatile boolean enableBiliCorner = false;
    /** v3.0.6：三处精准隐藏开关。默认 false（纯加性，不动任何旧键）；红点仅快手/抖音，红果无数据不写规则。 */
    public static volatile boolean enableBottomCaption = false;
    public static volatile boolean enableRightActions = false;
    public static volatile boolean enableRedDot = false;
    public static volatile boolean enableLive = true;
    /** v3.0.7 P1：快手直播间定向隐藏开关（默认关，纯加性）。 */
    public static volatile boolean enableKsLiveHits = false;
    /** v3.0.7 P2：抖音直播间定向隐藏开关（默认关，纯加性）。 */
    public static volatile boolean enableDyLiveHits = false;
    /** v3.0.7 P3：快手普通刷视频定向隐藏开关（默认关，纯加性）。 */
    public static volatile boolean enableKsFeedHits = false;
    /** v3.0.7 P4：红果剧集页信息区 + 底部导航定向隐藏开关（默认关，纯加性）。 */
    public static volatile boolean enableDramaInfoHits = false;
    /** v3.4.24：抖音右下角静音喇叭独立开关（视频页常见的常驻圆形图标，纯图形无文字）。 */
    public static volatile boolean enableDyMute = false;
    public static volatile boolean enablePoem = false;
    /** v3.4.25：默认开启——球是「用户发现隐藏区域」的唯一入口，默认关等于没人知道。 */
    public static volatile boolean enableBall = true;
    public static volatile String customPoems = "";
    public static volatile boolean enableIcon = false;
    /**
     * 状态栏是否隐藏（conf 里的 enable_status_bar）。
     *
     * <p>默认 true，与 v2.7~v2.6.3 的「总闸一开状态栏必隐藏」完全一致 ——
     * 老配置没有这个键，缺键必须沿用默认开，否则升级后状态栏会突然不再隐藏。
     * 关掉它只影响状态栏，导航栏仍由 {@link #enableNav} 独立控制。</p>
     */
    public static volatile boolean enableStatusBar = true;
    /**
     * v3.0.20：隐藏状态栏时是否连左侧时间一起隐藏。
     *
     * <p>老配置缺键按 true 解释 —— 与 v3.0.19 之前「整条栏都清」的行为一致，
     * 升级后不会突然留下一块时间。</p>
     */
    public static volatile boolean statusClockOn = true;
    /** v3.0.20：隐藏状态栏时是否隐藏右侧网络/信号/电量等图标。缺键按 true。 */
    public static volatile boolean statusIconsOn = true;
    /**
     * v3.2.7：超级岛 / 焦点通知联动（缺键按 true）。
     *
     * <p>开启后，SystemUI 收到焦点通知（HyperIsland 生成的岛、原生超级岛）时，
     * 状态栏静态图标立即透明；岛停止更新 10 秒后按当前周期恢复。</p>
     */
    public static volatile boolean enableIslandLink = true;
    /**
     * v3.2.8：系统级歌词联动（HyperLyric / SuperLyric，缺键按 true）。
     *
     * <p>歌词模块在 SystemUI 里注入的视图（状态栏歌词）不参与透明化：
     * 隐藏静态图标时跳过整棵歌词子树，整层兜底（f4）在全栏含歌词视图时也放弃，
     * 避免「防烧屏把歌词一起藏了」。</p>
     */
    public static volatile boolean enableLyricLink = true;
    /** 诊断日志（diag.log）开关，默认关；排查时打开。 */
    public static volatile boolean enableLog = false;
    /** v2.8.2：应用内区域兜底遮盖；Config 侧留存并打进 CONF apply，真正消费方是 BurnInMaskService。 */
    /**
     * v2.8.4：默认关闭。真机反馈「黑块盖住画面、没什么用」，防烧屏改回位置微移
     * （DouyinHook.shiftDeep），画面完整可见。此项只在注入彻底失败时作为最后手段，
     * 由用户手动打开。
     */
    public static volatile boolean enableAppOverlay = false;
    /**
     * v3.2.2：无障碍模式下通知弹出时顶部区让开（enable_a11y_yield_notify，默认开）。
     *
     * <p>无障碍通道是「盖黑」：顶部那块黑矩形的 z-order 高于 heads-up 横幅，
     * 通知弹在状态栏下方时会被整块盖住。这里给用户一个关掉的余地，
     * 真正的消费方是 {@link BurnInMaskService}（收到通知事件后临时撤掉顶部区）。</p>
     */
    public static volatile boolean enableA11yYieldNotify = true;
    /**
     * v2.8.3：SystemUI 进程内的覆盖层兜底。
     *
     * <p>与 {@link #enableAppOverlay} 的区别是「谁来画」：无障碍通道要用户开服务，
     * 真机日志显示它经常没连上（零 MASK 行）；这条由已被注入的 SystemUI 直接
     * addView 一个 TYPE_APPLICATION_OVERLAY，不需要无障碍、不需要注入目标 App。
     * 两条同时开着不冲突：无障碍那条只在服务连上时画，SystemUI 这条一直在。</p>
     */
    /** v2.8.4：默认关闭，原因同 {@link #enableAppOverlay}。 */
    public static volatile boolean enableSysOverlay = false;
    /** 目标 UI 适配方案（conf 里的 ui_style，与 profiles/*.json 对应）。默认按机型识别。 */
    public static volatile String uiStyle = UiStyle.detect(
            android.os.Build.MANUFACTURER, android.os.Build.BRAND,
            android.os.Build.DISPLAY, android.os.Build.PRODUCT);
    public static volatile int hideSec = 30;
    public static volatile int showSec = 10;
    /**
     * 当前模式真正生效的名单（v2.8 由旧字段 whitelist 改名而来）。
     *
     * <p>旧字段名 whitelist 会误导后来者：名单模式切到 black 后它装的是黑名单。
     * 现在只管「生效集合」，语义由 {@link #listMode} 决定，判定统一走
     * {@link #shouldIntervene(String)}，不要在别处直接 contains。</p>
     */
    public static volatile Set<String> list = new HashSet<>();
    /** 名单模式：white（名单内豁免）/ black（仅名单内干预）/ off（不用名单） */
    public static volatile String listMode = ConfStore.MODE_WHITE;
    /**
     * 运行引擎：{@link ConfStore#ENGINE_LSPOSED} 或 {@link ConfStore#ENGINE_OVERLAY}。
     *
     * <p>Hook 侧读它的唯一目的是「知道该不该让位」。用户在没有 root 的机器上选了遮盖引擎，
     * 但可能同一台机器之前装过 LSPosed、或者换了台有 root 的机器又装回来 —— 只要配置里是
     * overlay，SystemUI 里的 Hook 就必须停手，否则状态栏会被隐藏一次、再被盖一条黑边，
     * 用户看到的是「多了一条更黑的边」，而不是任何一条单独的效果。</p>
     */
    public static volatile String engine = ConfStore.ENGINE_LSPOSED;
    /** 两份名单各自的条数，仅用于诊断日志，便于核对「模式与内容是否配套」 */
    public static volatile int whiteCount = 0;
    public static volatile int blackCount = 0;
    /**
     * App 写入配置时记录的自身版本（App 侧 {@code app_ver} 键）。
     *
     * <p>用途只有一个：识别「App 已升级、SystemUI 还在跑旧版 Hook」这种混装状态。
     * LSPosed 更新模块后，被 hook 的进程若不重启，它持有的仍是旧 APK 的 dex，
     * 新增的配置键（如 {@code list_mode}）会被静默忽略，表现为「改了没反应」，
     * 而两端各自看都正常。旧版 dex 编译期固化的版本号与新配置里的版本号一对，
     * 不一致即可判定混装。</p>
     */
    public static volatile String appVer = "";

    private static long lastRead = 0;
    private static String lastText = null;
    private static volatile Context hostContext;
    /** 只来自 ConfigProvider 的权威配置；文件 / su 兜底绝不写进这里 */
    private static volatile String remoteText;
    /** 文件 / su 兜底通道读到的配置，与 provider 严格分开，避免旧副本被当成权威值 */
    private static volatile String directText;
    /** 预取通道状态，写进 CONF apply 日志便于定位 provider 为何不通 */
    public static volatile String fetchState = "init";
    private static volatile boolean fetcherStarted = false;
    private static volatile long lastSuTry = 0;
    /** provider 的 Binder 调用可能永久阻塞：同一时刻只允许一个在途调用 */
    private static final java.util.concurrent.atomic.AtomicBoolean callBusy =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    /** 超时后仍卡在 Binder 里的线程数上限，避免每轮新开导致 daemon 线程无限累积 */
    private static final java.util.concurrent.atomic.AtomicInteger liveCalls =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static final int MAX_LIVE_CALLS = 3;
    private static volatile long lastCallReset = 0L;
    /** 已经生效的配置版本号（来自 conf 的 rev=），用于拒绝旧副本回滚新值 */
    private static volatile long appliedRev = 0L;
    /**
     * v2.5：appliedRev 以前只在进程内存里，SystemUI 一重启就归零，于是冷启动首帧
     * 无论多旧的 /data/local/tmp 副本都会被当成「第一份配置」直接应用（真机日志
     * 19:06:47 的 `src=conf rev=1794393553914`，那是 28 分钟前的值）。
     * 现在把已生效 rev 落到 SystemUI 自己的 files 目录，attach() 时读回来做初值。
     */
    private static volatile File revFile;
    private static volatile boolean revLoaded;
    /** SystemUI 自己的配置快照：provider 冷启动要几秒，这段时间靠它保证不读到旧值 */
    private static volatile String cacheText;
    /** 上次尝试读快照的时间：读失败要允许重试，不能像旧版 cacheLoaded 一次性闭锁 */
    private static volatile long lastCacheRead;
    private static volatile File cacheFile;
    /** 上次真正去读文件通道的时间：读不到就退避 15 秒，别每轮 stat 一遍 */
    private static volatile long lastDirectTry = 0L;
    /** 上次打印「拒绝过期配置」的时间，避免每 2 秒刷一条 */
    private static volatile long lastRejectLog;
    /** 当前生效配置来自哪个通道：provider / cache / conf */
    public static volatile String lastSource = "-";
    public static volatile long lastRev = 0L;

    private Config() {
    }

    /** 由 Controller / DouyinHook 在拿到 View 后调用，用于 ContentResolver 跨进程读取。 */
    public static void attach(Context ctx) {
        if (ctx == null) {
            return;
        }
        if (cacheFile == null) {
            cacheFile = prepareCacheFile(ctx);
        }
        if (!revLoaded) {
            revLoaded = true;
            long persisted = readPersistedRev();
            if (persisted > 0L && persisted > appliedRev) {
                appliedRev = persisted;
            }
        }
        if (hostContext != null) {
            return;
        }
        Context a = ctx.getApplicationContext();
        hostContext = (a != null) ? a : ctx;
    }

    /**
     * 配置快照文件放在 SystemUI 自己的数据目录里。
     *
     * <p>为什么需要它：provider 调用会冷启动模块 App 进程，HyperOS 上实测要 5~15 秒。
     * 这段时间旧版只能去读 /data/local/tmp/antiburn.conf，而那是 su 异步同步的副本，
     * 可能停在几天前的版本 —— 表现就是「重启 SystemUI 后总开关自己变回关闭」。
     * SystemUI 以 system uid 运行，写自己的 files 目录没有任何 SELinux 阻力，
     * 于是把「上次真正生效的配置」落在本地，冷启动窗口内先用它，绝不会回退到旧值。</p>
     */
    private static File prepareCacheFile(Context ctx) {
        try {
            File dir = ctx.getFilesDir();
            if (dir == null) {
                return null;
            }
            // v2.4：不再用 myUid() == SYSTEM_UID 硬判断。国产 ROM 的 SystemUI
            // 未必跑在 uid 1000（真机日志里该判断让快照 5.8 小时都没建立）。
            // 快照只是「写自己进程的 files 目录」，任何进程写自己的那份都安全，
            // 且配置自带 rev，旧快照不会覆盖新值。改成真实写探针即可。
            File probe = new File(dir, "antiburn-cache.probe");
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(probe, false)) {
                fo.write(new byte[]{1});
                fo.flush();
            }
            //noinspection ResultOfMethodCallIgnored
            probe.delete();
            revFile = new File(dir, "antiburn-applied.rev");
            return new File(dir, "antiburn-cache.conf");
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * v2.7.5：后台预取的自适应间隔。
     *
     * <p><b>为什么必须自适应</b>：真机耗电统计里本模块 AVG 4.91W，位列前茅，而模块平时
     * 只画一条遮盖、改几个 alpha，本身不该耗电。真正的开销在预取线程：旧版固定 1.5 秒
     * 一轮，每轮都 {@code ContentResolver.call} 一次 ConfigProvider ——
     * 这是<strong>跨进程调用本模块 App</strong>，App 进程因此被持续唤醒，耗电自然全记在
     * 本模块头上（SystemUI 里的 Hook 记在 system_server / systemui，不在这一栏）。
     * 36 秒采样 4.91W，与「每 1.5 秒唤醒一次」完全对得上。</p>
     *
     * <p>配置不是实时数据：用户改完开关，两秒内生效就够。因此分三档：
     * 刚改过配置的 90 秒内保持 2 秒（调参手感不变）；稳定后 20 秒；灭屏 60 秒
     * （没人看屏幕，没有必须及时的理由）。待机功耗约降到原来的 1/13。</p>
     */
    private static long fetchInterval() {
        long now = System.currentTimeMillis();
        if (!screenOn) {
            return 60000L;
        }
        if (lastChangeAt > 0L && now - lastChangeAt < 90000L) {
            return 2000L;
        }
        return 20000L;
    }

    /** 屏幕是否亮着。由 Controller 每轮 tick 同步，灭屏时预取线程大幅降频。 */
    private static volatile boolean screenOn = true;

    /** Controller 侧同步屏幕状态；变化时立即唤醒预取线程，避免恢复亮屏后还要等一个周期。 */
    public static void setScreenOn(boolean on) {
        if (screenOn == on) {
            return;
        }
        screenOn = on;
        if (on) {
            synchronized (fetchLock) {
                fetchLock.notifyAll();
            }
        }
    }

    /** 最近一次配置版本变化的时间，用于判断「用户是否正在调参」。 */
    private static volatile long lastChangeAt = 0L;

    private static final Object fetchLock = new Object();
    /** 热重载退役：旧一代的预取线程必须退出，否则它会一直用旧类加载器读配置、写文件。 */
    private static volatile boolean fetcherStop = false;

    static void stopForReload() {
        fetcherStop = true;
        synchronized (fetchLock) {
            try {
                fetchLock.notifyAll();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 后台预取：provider 读取与 su 兜底都不放在主线程执行。 */
    private static void ensureFetcher() {
        if (fetcherStarted) {
            return;
        }
        synchronized (Config.class) {
            if (fetcherStarted) {
                return;
            }
            fetcherStarted = true;
            Thread t = new Thread(() -> {
                while (!fetcherStop) {
                    long wait = 60000L;
                    try {
                        fetchRemote();
                    } catch (Throwable ignored) {
                    }
                    // 间隔在每轮结束后重算：灭屏 / 刚改动 / 稳定三种状态随时切换。
                    wait = fetchInterval();
                    try {
                        synchronized (fetchLock) {
                            fetchLock.wait(wait);
                        }
                    } catch (InterruptedException ie) {
                        try {
                            Thread.sleep(wait);
                        } catch (Throwable ignored) {
                            return;
                        }
                    } catch (Throwable ignored) {
                        return;
                    }
                }
            }, "antiburn-conf-fetcher");
            t.setDaemon(true);
            t.start();
        }
    }

    /**
     * 取一次配置，分别更新 provider 通道与文件兜底通道。
     *
     * <p>v2.4 关键修复：ContentResolver.call() 在 HyperOS 上可能永久阻塞
     * （provider 进程冷启动 / 被冻结），旧实现没有超时，一次卡住就让整个预取线程
     * 再也不循环 —— 真机日志实测 5.8 小时内 2585 次读取全部落到 /data/local/tmp
     * 的 su 副本。现在把 call 放进独立线程并限时 2.5 秒，超时就走文件兜底，
     * 预取线程永远活着。同时文件兜底只写 directText，绝不覆盖 remoteText，
     * 避免把滞后的旧副本误当成 provider 的权威值。</p>
     */
    private static void fetchRemote() {
        Context ctx = hostContext;
        if (ctx == null) {
            ctx = reflectApplication();
        }
        String state;
        long now = System.currentTimeMillis();

        // 5 分钟才强制放开一次，且卡住的线程累计到 MAX_LIVE_CALLS 就彻底不再新建：
        // 旧版每 60 秒无条件放开，会每 60 秒泄漏一个永久阻塞的 daemon 线程。
        if (now - lastCallReset > 300000L && liveCalls.get() < MAX_LIVE_CALLS) {
            lastCallReset = now;
            callBusy.set(false);
        }

        if (ctx == null) {
            state = "no-context";
        } else if (liveCalls.get() >= MAX_LIVE_CALLS) {
            state = "provider-exhausted";
        } else if (callBusy.compareAndSet(false, true)) {
            final Context c = ctx;
            final String[] out = new String[1];
            liveCalls.incrementAndGet();
            Thread call = new Thread(() -> {
                try {
                    Bundle req = new Bundle();
                    req.putString(ConfigProvider.KEY_TOKEN, ConfigProvider.TOKEN);
                    Bundle b = c.getContentResolver().call(
                            Uri.parse("content://" + ConfigProvider.AUTHORITY),
                            ConfigProvider.METHOD_GET, null, req);
                    if (b != null) {
                        out[0] = b.getString(ConfigProvider.KEY_CONF);
                    }
                } catch (Throwable ignored) {
                } finally {
                    callBusy.set(false);
                    liveCalls.decrementAndGet();
                }
            }, "antiburn-provider-call-" + liveCalls.get());
            call.setDaemon(true);
            call.start();
            try {
                call.join(2500L);
            } catch (Throwable ignored) {
            }
            if (out[0] != null && !out[0].trim().isEmpty()) {
                remoteText = out[0];
                state = "provider";
            } else {
                state = call.isAlive() ? "provider-timeout" : "provider-empty";
                if (call.isAlive()) {
                    // 给 Binder 一个中断机会；不响应也无妨，liveCalls 会拦住后续新建
                    call.interrupt();
                }
            }
        } else {
            state = "provider-busy";
        }

        String direct = readDirect();
        if (direct != null && !direct.trim().isEmpty()) {
            directText = direct;
            state += "+direct";
        } else {
            // 低频尝试 su cat（避免每 1.5s fork 一次 su）
            // v2.7.5：30 秒 → 5 分钟。su 是 fork + exec，单次代价远超一次 Binder，
            // 而这条分支只在 provider 与本地副本都拿不到时才走，不该按分钟级重试。
            if (now - lastSuTry > 300000L) {
                lastSuTry = now;
                String s = ConfStore.execSuCapture("cat " + CONF + " 2>/dev/null");
                if (s == null || s.trim().isEmpty()) {
                    s = ConfStore.execSuCapture(
                            "cat /data/user/0/io.github.wumisc.antiburn/files/antiburn.conf 2>/dev/null"
                                    + " || cat /data/data/io.github.wumisc.antiburn/files/antiburn.conf 2>/dev/null");
                }
                if (s != null && !s.trim().isEmpty()) {
                    directText = s;
                    state += "+su";
                }
            }
        }
        fetchState = state;
    }

    private static Context reflectApplication() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                attach((Context) app);
                return hostContext;
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> g = Class.forName("android.app.AppGlobals");
            Object app = g.getMethod("getInitialApplication").invoke(null);
            if (app instanceof Context) {
                attach((Context) app);
                return hostContext;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 直接读文件（在后台线程或短耗时路径调用）。
     * /data/local/tmp 常被 SELinux 挡住，因此再兜底读公共存储镜像。
     */
    private static String readDirect() {
        String[] paths = {
                CONF,
                ConfStore.EXTERNAL_MIRROR,
                "/storage/emulated/0/Download/.antiburn.conf",
        };
        for (String path : paths) {
            try {
                File f = new File(path);
                if (!f.exists() || f.length() <= 0 || f.length() > 65536) {
                    continue;
                }
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        sb.append(line).append('\n');
                    }
                }
                if (sb.length() > 0) {
                    return sb.toString();
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * 重读配置。多通道按「版本号」仲裁，而不是按固定优先级。
     *
     * <p>旧逻辑是 provider 拿不到就直接读文件 —— 而文件是 su 异步同步的副本，
     * SystemUI 刚启动、模块 App 进程还没被 provider 唤醒的那几秒里，读到的是几天前的值，
     * 于是总开关先被设成「关」，等 provider 终于响应才改回「开」。
     * 现在每份配置都带 rev（写入时间戳），只接受 rev 不低于已生效版本的那份，
     * 旧副本无论来自哪个通道都直接丢弃。</p>
     */
    public static synchronized void reload() {
        long now = System.currentTimeMillis();
        // v2.7.5：700 → 1200ms。tick 最短 2 秒一轮，1.2 秒的节流已经足够让每轮都读到最新值，
        // 又挡住了「同一轮里多个调用点各查一次」的重复解析。
        if (now - lastRead < 1200) {
            return;
        }
        lastRead = now;
        ensureFetcher();

        String provider = remoteText;
        String cache = cacheText();
        // v2.6 关键修复：direct 通道必须参与 rev 仲裁，不能只在 provider/cache 都空时兜底。
        // 真机日志实证：provider 曾成功过一次后 remoteText 一直留着旧文本；之后 provider
        // 通道变空（provider-empty），best 便永远指向那份昨天的旧配置，而 App 新写入的内容
        // 由 su 同步到 /data/local/tmp、被后台线程读进 directText（日志里 +direct），却因
        // best 非空被整段丢弃 —— 结果 rev 卡在 19:12，00:42~01:02 的新设置全部没生效，
        // 表现为「开关记不住 / 白名单不生效 / 保存了却没进 SystemUI」。
        // 现在三条通道一起按 rev 取最新；rev 由 stampRev 保证严格单调，滞后的旧副本 rev
        // 更小，会被下面 rev < appliedRev 的门槛挡掉，不会把配置回滚。
        String direct = directText;
        if (direct == null || direct.trim().isEmpty()) {
            // v2.7.5：15 秒退避。三个路径在多数进程里根本读不到（SELinux 限制），
            // 旧版每轮 reload 都去 stat 一遍，注入进程越多越是白耗 ——
            // 而「读不到」这个结论在 15 秒内不会变。
            long t = System.currentTimeMillis();
            if (t - lastDirectTry > 15000L) {
                lastDirectTry = t;
                direct = readDirect();
            }
        }
        String best = null;
        String src = null;
        long rev = Long.MIN_VALUE;

        if (provider != null && !provider.trim().isEmpty()) {
            best = provider;
            src = "provider";
            rev = ConfStore.revOf(provider);
        }
        if (cache != null && !cache.trim().isEmpty()) {
            long r = ConfStore.revOf(cache);
            // 快照比 provider 更新时用快照（provider 背后可能是被回滚过的旧镜像）
            if (best == null || r > rev) {
                best = cache;
                src = "cache";
                rev = r;
            }
        }
        if (direct != null && !direct.trim().isEmpty()) {
            long r = ConfStore.revOf(direct);
            if (best == null || r > rev) {
                best = direct;
                src = "conf";
                rev = r;
            }
        }
        if (best == null) {
            return; // 全通道失败：保留现有值，绝不回退默认值
        }
        if (rev < appliedRev) {
            // 手上这份比已经生效的更旧：不解析、不覆盖，等更新的版本来。
            // appliedRev 现在由 SystemUI 本地文件持久化，冷启动首帧的旧 su 副本
            // 会被这里直接挡掉，不再出现「重启后先按几天前的配置跑一阵」。
            long t = System.currentTimeMillis();
            if (t - lastRejectLog > 30000L) {
                lastRejectLog = t;
                Diag.force("CONF reject stale src=" + src + " rev=" + rev
                        + " applied=" + appliedRev + " fetch=" + fetchState);
            }
            return;
        }
        if (rev == appliedRev && best.equals(lastText)) {
            return;
        }
        boolean newVersion = rev > appliedRev;
        parse(best);
        lastText = best;
        appliedRev = rev;
        lastSource = src;
        lastRev = rev;
        if (newVersion) {
            // 用户刚改过配置：接下来 90 秒内预取保持 2 秒一轮，调参手感不变。
            lastChangeAt = System.currentTimeMillis();
        }
        writePersistedRev(rev);
        // v2.6：快照刷新不再只认 provider。旧逻辑在 provider 通道变空、conf 副本
        // 持续胜出时会让快照永远停在旧版本，冷启动多绕一次文件 IO。
        // 现在只要「按 rev 仲裁胜出的是确实更新的版本」(newVersion) 就写；
        // newVersion 已由 rev > appliedRev 保证，滞后的旧副本 rev 更小，
        // 早在上面 rev < appliedRev 就被挡掉了，不会被「洗白」成本地权威值。
        if (newVersion || "provider".equals(src)) {
            writeCache(best);
        }
        // 用户改了配置就给熔断一次重试机会：否则某 ROM 上偶发 3 次异常后
        // 本进程内像素偏移永久停用，改设置也救不回来。
        if (newVersion) {
            FeatureGuard.resetAll();
        }
        // v2.6：带上三条通道各自的 rev，真机日志里能一眼看出「provider/cache 落后、
        // direct 领先」这类通道不同步，不用再靠猜。
        Diag.force("CONF apply src=" + src + " rev=" + rev
                + " rp=" + ConfStore.revOf(provider)
                + " rc=" + ConfStore.revOf(cache)
                + " rd=" + ConfStore.revOf(direct)
                + " status=" + enableStatus + " nav=" + enableNav
                + " shift=" + enableShift + " ui=" + uiStyle
                + " wl=" + list.size() + " lm=" + listMode
                + " w=" + whiteCount + " b=" + blackCount + " fetch=" + fetchState
                + " cache=" + (cacheText != null ? "ok" : "none")
                + " eng=" + engine + " ao=" + enableAppOverlay + " so=" + enableSysOverlay
                // v2.8.2「改日志」：把各 App 分区开关位串一起打出来。旧日志只有
                // status/nav/shift，真机排障时无法判断「区域开关到底有没有读到新值」，
                // 只能反复让用户猜。位序固定，见各二级页的排列顺序。
                + " dsw=" + bits(enableDouyinTop, enableDouyinBottom, enableDouyinLike,
                        enableDouyinRt, enableDouyinLt)
                + " dr=" + bits(enableDramaTop, enableDramaLike, enableDramaRt,
                        enableDramaLt, enableDramaSwipe)
                + " ks=" + bits(enableKuaishou, enableKsRight, enableKsTop,
                        enableKsBottom, enableKsCorner)
                + " bi=" + bits(enableBilibili, enableBiliRight, enableBiliTop,
                        enableBiliBottom, enableBiliCorner)
                + " v306=" + bits(enableBottomCaption, enableRightActions, enableRedDot)
                + " v307=" + bits(enableKsLiveHits, enableDyLiveHits,
                        enableKsFeedHits, enableDramaInfoHits)
                + " v308=" + bits(enableDyMute)
                + " ver=" + BuildConfig.VERSION_NAME + staleTag());
    }

    /** 把一组开关压成 0101 位串，日志里比五个 key=value 短得多也更好比对。 */
    private static String bits(boolean... v) {
        StringBuilder sb = new StringBuilder();
        for (boolean b : v) {
            sb.append(b ? '1' : '0');
        }
        return sb.toString();
    }

    /**
     * 混装标记：App 写入的版本与当前运行的 Hook 版本不一致时输出。
     *
     * <p>出现这个标记说明「App 已经是新版、SystemUI 里还是旧版 Hook」，新配置键
     * 不会被旧 dex 识别，所有新增开关都会表现为无效。修法是重启 SystemUI，
     * 不要再去翻配置内容。</p>
     */
    private static String staleTag() {
        String app = appVer;
        if (app == null || app.isEmpty() || app.equals(BuildConfig.VERSION_NAME)) {
            return "";
        }
        return " HOOK-STALE app_ver=" + app;
    }

    /** 读回上次真正生效的 rev；文件不存在 / 损坏都当 0（首次安装）。 */
    private static long readPersistedRev() {
        File f = revFile;
        if (f == null || !f.exists()) {
            return 0L;
        }
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String line = br.readLine();
            return line == null ? 0L : Long.parseLong(line.trim());
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /** 原子写回已生效 rev，失败不影响主流程。 */
    private static void writePersistedRev(long rev) {
        File f = revFile;
        if (f == null) {
            return;
        }
        try {
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp, false)) {
                fo.write(Long.toString(rev).getBytes("UTF-8"));
                fo.flush();
            }
            if (!tmp.renameTo(f)) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(f);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 读配置快照。
     *
     * <p>v2.5：去掉旧版 `cacheLoaded` 一次性门闩 —— 首次 attach 时写探针若临时失败，
     * 后续 attach 重试成功也不会再读文件，冷启动兜底快照永久缺失。
     * 改成「内存已有就直接返回；否则每 3 秒最多重试一次」。</p>
     */
    private static String cacheText() {
        if (cacheText != null) {
            return cacheText;
        }
        long now = System.currentTimeMillis();
        if (now - lastCacheRead < 3000L) {
            return null;
        }
        lastCacheRead = now;
        File f = cacheFile;
        if (f != null && f.exists() && f.length() > 0 && f.length() <= 65536) {
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
                if (sb.length() > 0) {
                    cacheText = sb.toString();
                }
            } catch (Throwable ignored) {
            }
        }
        return cacheText;
    }

    /** 原子写快照（.tmp + rename），失败不影响主流程。 */
    private static void writeCache(String text) {
        File f = cacheFile;
        if (f == null) {
            return;
        }
        try {
            File tmp = new File(f.getAbsolutePath() + ".tmp");
            try (java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp, false)) {
                fo.write(text.getBytes("UTF-8"));
                fo.flush();
                fo.getFD().sync();
            }
            if (!tmp.renameTo(f)) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                //noinspection ResultOfMethodCallIgnored
                tmp.renameTo(f);
            }
            cacheText = text;
        } catch (Throwable ignored) {
        }
    }

    /** 供 UI/诊断用：快照是否已经建立。 */
    public static boolean cacheReady() {
        return cacheText != null;
    }

    private static void parse(String text) {
        // 缺失的 key 沿用上次的值（而不是被硬编码默认值覆盖），旧配置升级时不会丢开关
        boolean es = enableStatus, en = enableNav;
        boolean sh = enableShift;
        boolean dtop = enableDouyinTop, dbot = enableDouyinBottom, dlike = enableDouyinLike;
        boolean drt = enableDouyinRt, dlt = enableDouyinLt;
        boolean drTop = enableDramaTop, drBot = enableDramaBottom, drLike = enableDramaLike;
        boolean drRt = enableDramaRt, drLt = enableDramaLt, drSwipe = enableDramaSwipe;
        boolean ks = enableKuaishou, bili = enableBilibili;
        boolean ksR = enableKsRight, ksT = enableKsTop, ksB = enableKsBottom, ksC = enableKsCorner;
        boolean biR = enableBiliRight, biT = enableBiliTop, biB = enableBiliBottom, biC = enableBiliCorner;
        boolean bc = enableBottomCaption, ra = enableRightActions, rd = enableRedDot;
        // v3.0.7：四开关键缺键沿用旧值（默认 false），与 v3.0.6 同款快照规则
        boolean ksl = enableKsLiveHits, dyl = enableDyLiveHits;
        boolean ksf = enableKsFeedHits, dri = enableDramaInfoHits;
        boolean dym = enableDyMute;
        boolean live = enableLive, poem = enablePoem, ball = enableBall;
        boolean ic = enableIcon, lg = enableLog;
        boolean ao = enableAppOverlay;
        boolean so = enableSysOverlay;
        boolean ayn = enableA11yYieldNotify;
        boolean sb = enableStatusBar;
        boolean scl = statusClockOn, sic = statusIconsOn;
        boolean isl = enableIslandLink;
        boolean lyc = enableLyricLink;
        String style = uiStyle;
        String custom = customPoems;
        int h = hideSec, s = showSec;
        // v2.6：运行引擎。缺键时沿用当前值（首次加载即默认 lsposed），
        // 与「缺失的 key 保留上一次的值」这条既有规则保持一致。
        String engRaw = engine;
        // v2.8：模式与两份名单都来自 conf 的独立键。缺 list_mode 的旧配置按 white
        // 解释，且 whitelist 缺键时回退旧别名 blacklist —— 与 v2.7 行为一致。
        boolean modePresent = false;
        String modeRaw = listMode;
        boolean whitePresent = false;
        boolean blackPresent = false;
        Set<String> wl = new HashSet<>();
        Set<String> bl = new HashSet<>();
        /** App 侧写入的版本号；缺键或空串表示旧配置，不做混装判定 */
        String appVerRaw = null;
        // 兼容旧版：custom_poems 曾被直接写成多行，后续行没有 '='，这里回收成诗句
        StringBuilder orphan = new StringBuilder();
        String customDecoded = null;
        // v2.7.1：记录本次快照实际包含的键。旧共用键只在新独立键缺失时生效，
        // 防止遗留 enable_video_bottom=1 覆盖用户刚写入的 enable_*_bottom=0。
        Set<String> presentKeys = new HashSet<>();

        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int i = line.indexOf('=');
            if (i < 0) {
                if (customDecoded != null) {
                    if (orphan.length() > 0) {
                        orphan.append('\n');
                    }
                    orphan.append(line);
                }
                continue;
            }
            String k = line.substring(0, i).trim();
            String v = line.substring(i + 1).trim();
            presentKeys.add(k);
            switch (k) {
                case "enable_status": es = "1".equals(v); break;
                // v2.6.5：像素微移内置常开。界面已无开关，这里即使读到老配置里
                // 残留的 enable_shift=0 也强制 true，避免用户升级后仍停在关闭状态
                // 却找不到入口恢复。App 侧 AbConf.load/save 同样固定为开。
                case "enable_shift": sh = true; break;
                case "enable_navigation": en = "1".equals(v); break;
                case "ui_style": style = normStyle(v); break;
                case "enable_douyin_top": dtop = "1".equals(v); break;
                case "enable_douyin_bottom": dbot = "1".equals(v); break;
                case "enable_douyin_like": dlike = "1".equals(v); break;
                case "enable_douyin_right_top": drt = "1".equals(v); break;
                case "enable_douyin_left_top": dlt = "1".equals(v); break;
                case "enable_drama_top": drTop = "1".equals(v); break;
                case "enable_drama_bottom": drBot = "1".equals(v); break;
                case "enable_drama_like": drLike = "1".equals(v); break;
                case "enable_drama_right_top": drRt = "1".equals(v); break;
                case "enable_drama_left_top": drLt = "1".equals(v); break;
                case "enable_drama_swipe": drSwipe = "1".equals(v); break;
                case "enable_kuaishou": ks = "1".equals(v); break;
                case "enable_bilibili": bili = "1".equals(v); break;
                case "enable_ks_right": ksR = "1".equals(v); break;
                case "enable_ks_top": ksT = "1".equals(v); break;
                case "enable_ks_bottom": ksB = "1".equals(v); break;
                case "enable_ks_corner": ksC = "1".equals(v); break;
                case "enable_bili_right": biR = "1".equals(v); break;
                case "enable_bili_top": biT = "1".equals(v); break;
                case "enable_bili_bottom": biB = "1".equals(v); break;
                case "enable_bili_corner": biC = "1".equals(v); break;
                case "enable_bottom_caption": bc = "1".equals(v); break;
                case "enable_right_actions":  ra = "1".equals(v); break;
                case "enable_red_dot":        rd = "1".equals(v); break;
                case "enable_ks_live_hits":   ksl = "1".equals(v); break;
                case "enable_dy_live_hits":   dyl = "1".equals(v); break;
                case "enable_ks_feed_hits":   ksf = "1".equals(v); break;
                case "enable_drama_info_hits": dri = "1".equals(v); break;
                case "enable_dy_mute":        dym = "1".equals(v); break;
                // v2.7.1 旧键迁移：新独立键存在时一律优先，与键在文件中的先后顺序无关。
                // 旧键先于新键出现时由后面的新键覆盖；旧键后出现时在这里跳过。
                case "enable_video_right":
                    if (!presentKeys.contains("enable_ks_right")) ksR = "1".equals(v);
                    if (!presentKeys.contains("enable_bili_right")) biR = "1".equals(v);
                    break;
                case "enable_video_top":
                    if (!presentKeys.contains("enable_ks_top")) ksT = "1".equals(v);
                    if (!presentKeys.contains("enable_bili_top")) biT = "1".equals(v);
                    break;
                case "enable_video_bottom":
                    if (!presentKeys.contains("enable_ks_bottom")) ksB = "1".equals(v);
                    if (!presentKeys.contains("enable_bili_bottom")) biB = "1".equals(v);
                    break;
                case "enable_video_corner":
                    if (!presentKeys.contains("enable_ks_corner")) ksC = "1".equals(v);
                    if (!presentKeys.contains("enable_bili_corner")) biC = "1".equals(v);
                    break;
                case "enable_live": live = "1".equals(v); break;
                case "enable_poem": poem = "1".equals(v); break;
                case "enable_ball": ball = "1".equals(v); break;
                case "enable_icon": ic = "1".equals(v); break;
                case "enable_status_bar": sb = "1".equals(v); break;
                case "enable_island_link": isl = "1".equals(v); break;
                case "enable_lyric_link": lyc = "1".equals(v); break;
                case "status_clock_on": scl = "1".equals(v); break;
                case "status_icons_on": sic = "1".equals(v); break;
                case "enable_log": lg = "1".equals(v); break;
                // v2.8.4：暂停生效。配置里即使还是 1（v2.8.2/2.8.3 写进去的），
                // 也不再生效 —— 否则用户升级后照样被黑块盖住。
                case "enable_app_overlay": ao = false; break;
                case "enable_a11y_yield_notify": ayn = "1".equals(v); break;
                case "enable_sys_overlay": so = false; break;
                case "custom_poems":
                    customDecoded = ConfStore.decodeValue(v);
                    break;
                case "hide_duration": h = parseInt(v, h); break;
                case "show_duration": s = parseInt(v, s); break;
                case "list_mode":
                    modePresent = true;
                    modeRaw = ConfStore.normMode(v);
                    break;
                case "app_ver":
                    appVerRaw = v;
                    break;
                case "engine":
                    engRaw = ConfStore.normEngine(v);
                    break;
                case "whitelist":
                    whitePresent = true;
                    // 分隔符同时认中文逗号与中英文分号：用户在中文输入法下粘贴包名时
                    // 打出的是「，」，只认英文逗号会把整串当成一个包名，名单静默失效。
                    for (String p : v.split("[,，;；]")) {
                        p = p.trim();
                        if (!p.isEmpty()) {
                            wl.add(p);
                        }
                    }
                    break;
                case "blacklist":
                    blackPresent = true;
                    for (String p : v.split("[,，;；]")) {
                        p = p.trim();
                        if (!p.isEmpty()) {
                            bl.add(p);
                        }
                    }
                    break;
                default:
                    break;
            }
        }
        if (customDecoded != null) {
            custom = orphan.length() > 0
                    ? customDecoded + "\n" + orphan.toString()
                    : customDecoded;
        }

        enableStatus = es;
        enableNav = en;
        statusClockOn = scl;
        statusIconsOn = sic;
        enableIslandLink = isl;
        enableLyricLink = lyc;
        engine = ConfStore.normEngine(engRaw);
        enableShift = sh;
        enableDouyinTop = dtop;
        enableDouyinBottom = dbot;
        enableDouyinLike = dlike;
        enableDouyinRt = drt;
        enableDouyinLt = dlt;
        enableDramaTop = drTop;
        enableDramaBottom = drBot;
        enableDramaLike = drLike;
        enableDramaRt = drRt;
        enableDramaLt = drLt;
        enableDramaSwipe = drSwipe;
        enableKuaishou = ks;
        enableBilibili = bili;
        enableKsRight = ksR;
        enableKsTop = ksT;
        enableKsBottom = ksB;
        enableKsCorner = ksC;
        enableBiliRight = biR;
        // v2.9.2：B站只保留右侧点赞/收藏/评论一个区域。
        // 顶部 / 底部 / 角落三项在 B站 8.9x 上识别不到稳定容器，开关打开了也不会有
        // 任何效果，UI 已删掉入口。这里在加载时统一归零，避免旧配置残留「已开启」
        // 让用户以为该区域在保护、实际什么都没做。
        enableBiliTop = false;
        enableBiliBottom = false;
        enableBiliCorner = false;
        // v3.0.6：三处精准隐藏开关回写（缺键沿用上次值，默认 false）
        enableBottomCaption = bc;
        enableRightActions = ra;
        enableRedDot = rd;
        // v3.0.7：四开关回写（缺键沿用快照旧值，默认 false）
        enableKsLiveHits = ksl;
        enableDyLiveHits = dyl;
        enableKsFeedHits = ksf;
        enableDramaInfoHits = dri;
        enableDyMute = dym;
        enableLive = live;
        enablePoem = poem;
        enableBall = ball;
        enableIcon = ic;
        enableStatusBar = sb;
        enableLog = lg;
        enableAppOverlay = ao;
        enableA11yYieldNotify = ayn;
        enableSysOverlay = so;
        uiStyle = style;
        customPoems = custom;
        if (appVerRaw != null) {
            appVer = appVerRaw;
        }
        // 与 App 侧 coerceIn 保持一致，防止外部写入超大值让周期变成几十小时
        hideSec = Math.min(3600, Math.max(1, h));
        showSec = Math.min(3600, Math.max(1, s));
        // v2.8：模式与名单一次性提交，避免「模式已切、名单还是旧的」中间态。
        // 有 list_mode 时视为完整快照：目标名单缺键即当作空集（空集由
        // shouldIntervene 统一兜底），绝不沿用上一次的集合 —— 否则从白名单切到
        // 黑名单时，会把原白名单内容当成黑名单带进去，语义整体反向。
        // 没有 list_mode 的旧配置保持「缺键不动已有名单」的原行为。
        if (whitePresent) {
            whiteCount = wl.size();
        }
        if (blackPresent) {
            blackCount = bl.size();
        }
        if (modePresent) {
            listMode = ConfStore.normMode(modeRaw);
            if (ConfStore.MODE_BLACK.equals(listMode)) {
                list = blackPresent ? bl : new HashSet<String>();
                if (!blackPresent) {
                    blackCount = 0;
                }
            } else if (ConfStore.MODE_WHITE.equals(listMode)) {
                list = whitePresent ? wl : new HashSet<String>();
                if (!whitePresent) {
                    whiteCount = 0;
                }
            }
            // off：保留 list 原值，用户切回黑白名单时名单内容还在
        } else {
            listMode = ConfStore.MODE_WHITE;
            if (whitePresent) {
                list = wl;
            } else if (blackPresent) {
                // 旧别名迁移：v2.7 及更早版本的 blacklist 键其实就是白名单
                list = bl;
                whiteCount = bl.size();
                blackCount = 0;
            }
        }
        // 日志开关关闭时不输出（原来无条件 Log.i 会把白名单/前台包名写进 logcat）
        if (enableLog) {
            Log.i("Antiburn", "config reloaded: status=" + es + " nav=" + en
                    + " dyTop=" + dtop + " dyBottom=" + dbot + " dyLike=" + dlike
                    + " live=" + live + " poem=" + poem + " ball=" + ball
                    + " hide=" + hideSec + "s show=" + showSec + "s mode=" + listMode
                    + " list=" + list);
        }
    }

    /**
     * 是否需要对前台包执行干预（状态栏图标隐藏 + 像素偏移）。
     *
     * <p>v2.8：名单模式引入后，「灭屏 / 命中名单 / 总开关」这类判定如果继续散落在
     * Controller 的 if 条件里，会变成四五个布尔项并列，改一处漏一处。这里收敛成
     * 单一入口，Controller 只问「要不要干预」，不再自己解释名单语义。</p>
     *
     * <p>三条规则（与 ConfStore.MODE_* 一一对应）：</p>
     * <ul>
     *   <li>white：命中=豁免，未命中=干预；空名单 = 全部干预</li>
     *   <li>black：命中=干预，未命中=豁免；空名单 = 退回全部干预</li>
     *   <li>off  ：忽略名单，全部干预</li>
     * </ul>
     * <p>黑名单空集之所以不按字面「全部豁免」，是因为用户切到黑名单却没勾任何
     * 应用时，模块会表现为完全没反应，极易被判定成「功能坏了」。</p>
     */
    /**
     * v2.8.3：把某个 App 的四区开关压成 {@link AppRegions} 位掩码。
     *
     * <p>真机日志 {@code dr=11000} 说明红果只开了右侧一列，用户看到的就是
     * 「红果也不行」—— 所以这里不做任何「默认全开」的猜测，只在四区全关时
     * 回退 R+T+B（与 BurnInMaskService 的 appExplicit 回退保持同一口径）。</p>
     */
    public static int appAreaMask(VideoApps.Kind kind) {
        boolean r = false, t = false, b = false, c = false, on = true;
        if (kind == VideoApps.Kind.DOUYIN) {
            r = enableDouyinLike || enableDouyinRt;
            t = enableDouyinTop;
            b = enableDouyinBottom;
            c = enableDouyinLt;
        } else if (kind == VideoApps.Kind.DRAMA) {
            r = enableDramaLike || enableDramaRt;
            t = enableDramaTop;
            b = enableDramaBottom;
            c = enableDramaLt;
        } else if (kind == VideoApps.Kind.KUAISHOU) {
            r = enableKsRight;
            t = enableKsTop;
            b = enableKsBottom;
            c = enableKsCorner;
            on = enableKuaishou || r || t || b || c;
        } else if (kind == VideoApps.Kind.BILIBILI) {
            r = enableBiliRight;
            t = enableBiliTop;
            b = enableBiliBottom;
            c = enableBiliCorner;
            on = enableBilibili || r || t || b || c;
        } else {
            return 0;
        }
        if (!on) {
            return 0;
        }
        if (!r && !t && !b && !c) {
            r = t = b = true;
        }
        return AppRegions.mask(r, t, b, c);
    }

    public static boolean shouldIntervene(String pkg) {
        if (!enableStatus) {
            return false;
        }
        // v3.0.25：本模块自己的界面一律不动。
        // white 模式语义是「名单外都干预」，于是用户在本 App 里调开关、导日志时，
        // SystemUI 会跟着周期隐藏/恢复状态栏（真机日志 top=io.github.wumisc.antiburn、
        // hid=true 反复出现），HyperOS 4 上实测把 SystemUI 拖进 30 秒级的重启循环
        // （pid 5284→6433→8071→10226），用户感知就是「使用过程中闪退」。
        // 设置界面本来也不需要防烧屏，豁免自己是零代价的止血。
        if (pkg != null && pkg.startsWith("io.github.wumisc.antiburn")) {
            return false;
        }
        // 用户选了无障碍遮盖引擎：Hook 必须完全让位，否则两套引擎同时动手，
        // 表现是「状态栏被隐藏后又盖了一条黑边」，比任何单套都更难看。
        if (ConfStore.ENGINE_OVERLAY.equals(engine)) {
            return false;
        }
        // 名单语义交给 ListRules：无障碍遮盖引擎读的是同一份实现，
        // 两边各写一份 if 迟早出现「换个引擎名单行为就反了」。
        return ListRules.shouldIntervene(listMode, list, pkg);
    }

    /** 未知的 ui_style 一律归到 aosp。归一逻辑集中在 UiStyle，App 侧与 Hook 侧共用一份，
     *  避免两处各自维护列表导致「App 写 hyperos、模块读成 aosp」。 */
    private static String normStyle(String v) {
        return UiStyle.norm(v);
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }
}
