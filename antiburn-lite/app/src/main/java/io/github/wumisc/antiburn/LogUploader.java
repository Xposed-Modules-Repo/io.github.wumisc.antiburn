package io.github.wumisc.antiburn;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.zip.GZIPOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * v3.2.38：诊断日志上传（Cloudflare Pages Function + D1）。
 *
 * <p><b>隐私与同意</b>：上传必须先取得用户同意。同意状态独立存一份 SharedPreferences
 * （与 Hook 配置、隐身偏好隔离），首次同意后记住；设置里可撤回。未同意时任何路径都不会发请求。</p>
 *
 * <p><b>随附环境</b>：只采排查所需的机型 / 系统 / 模块版本信息，不含账号、昵称等可识别内容。
 * 日志正文取私有镜像（本进程可读），超长截断到上限，避免单条请求撑爆 Binder / 免费额度。</p>
 *
 * <p>网络在调用方协程的 IO 线程执行；本类不碰 UI、不弹框，结果以字符串交回界面提示。</p>
 */
final class LogUploader {

    private static final String PREF = "antiburn_upload";
    private static final String KEY_CONSENT = "consent_given";
    /** 单次上传日志字符上限（约 120KB 文本）。 */
    /** v3.4.1：反馈正文 / 联系方式 / 附带日志上限。 */
    static final int FEEDBACK_MAX = 600;
    static final int CONTACT_MAX = 120;
    static final int FEEDBACK_LOG_MAX = 40_000;
    private static final int LOG_CAP = 120_000;
    /**
     * v3.4.25：超时全部上调 + gzip + 一次重试。
     *
     * <p>线上实测（2026-11-29）：120KB 的包在服务端冷查询时一次往返要 18 秒，
     * 而客户端只等 10 秒 —— 数据其实已经入库，用户看到的却是
     * 「上传失败：SocketTimeoutException」，再点一次就多出一条一模一样的记录。
     * 现在：正文压缩（120KB 文本压到 ~13KB）、连接 12 秒 / 读 30 秒、
     * 5xx 与超时自动重试一次（间隔 3 秒），4xx 是我们自己发错，不重试。</p>
     */
    private static final int CONNECT_MS = 12_000;
    private static final int READ_MS = 30_000;
    /** 失败重试次数（不含首次）。 */
    private static final int RETRY_TIMES = 1;
    private static final long RETRY_DELAY_MS = 3_000L;

    /** 上传端点（Cloudflare Pages Function，落 D1 antiburn-logs）。 */
    static final String ENDPOINT = "https://antiburn-log.pages.dev/api/log";
    /** 未配置占位守卫：端点留空或等于占位值时拒绝发送。 */
    private static final String ENDPOINT_PLACEHOLDER = "";

    private LogUploader() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 用户是否已同意上传；默认 false（未同意绝不上传）。 */
    static boolean hasConsent(Context c) {
        return prefs(c).getBoolean(KEY_CONSENT, false);
    }

    /** 记录 / 撤回同意。 */
    static void setConsent(Context c, boolean consent) {
        prefs(c).edit().putBoolean(KEY_CONSENT, consent).apply();
    }

    /** 采集排查所需环境信息（不含账号 / 昵称）。 */
    private static Map<String, String> collectEnv() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("model", safe(Build.MODEL));
        env.put("brand", safe(Build.BRAND));
        env.put("manufacturer", safe(Build.MANUFACTURER));
        env.put("device", safe(Build.DEVICE));
        env.put("product", safe(Build.PRODUCT));
        env.put("release", safe(Build.VERSION.RELEASE));
        env.put("sdk", String.valueOf(Build.VERSION.SDK_INT));
        env.put("module", BuildConfig.VERSION_NAME);
        env.put("moduleCode", String.valueOf(BuildConfig.VERSION_CODE));
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis != null && abis.length > 0) {
            env.put("abi", abis[0]);
        }
        return env;
    }

    /** 汇总日志正文：v3.4.0 起交给 {@link ConfStore#uploadLogText()} 合并三份来源；截断到上限。 */
    private static String collectLog(Context c) {
        String text;
        try {
            text = ConfStore.uploadLogText();
        } catch (Throwable t) {
            text = "";
        }
        if (text == null || text.isEmpty()) {
            // 极端兜底：合并失败时至少把公共日志带上去（原来是「只有配置快照」）
            text = collectLogFallback();
        }
        if (text.length() > LOG_CAP) {
            text = text.substring(text.length() - LOG_CAP);
        }
        return text;
    }

    private static String collectLogFallback() {
        StringBuilder sb = new StringBuilder();
        try {
            String mirror = ConfStore.readMirror();
            if (mirror != null && !mirror.isEmpty()) {
                sb.append("[config]\n").append(mirror).append('\n');
            }
        } catch (Throwable ignored) {
        }
        try {
            File pub = new File(ConfStore.LOG_FILE);
            if (pub.canRead()) {
                FileInputStream in = new FileInputStream(pub);
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
                }
                in.close();
            }
        } catch (Throwable ignored) {
        }
        return sb.toString();
    }

    /**
     * 阻塞执行上传。调用方必须在 IO 线程。
     *
     * @return 给界面提示的结果文案；失败不抛异常，返回失败原因。
     */
    static String uploadBlocking(Context c) {
        if (!hasConsent(c)) {
            return "未同意上传，已取消";
        }
        if (ENDPOINT.isBlank() || ENDPOINT.equals(ENDPOINT_PLACEHOLDER)) {
            return "上传地址尚未配置（等待云端部署）";
        }
        try {
            JSONObject payload = new JSONObject();
            JSONObject env = new JSONObject(collectEnv());
            payload.put("env", env);
            payload.put("ts", System.currentTimeMillis());
            payload.put("log", collectLog(c));

            int code = postJson(payload);
            if (code >= 200 && code < 300) {
                return "日志已上传 · " + collectEnv().get("module");
            }
            return "上传失败：服务端返回 " + code;
        } catch (Throwable t) {
            // 超时要讲清楚「可能已经收到」：否则用户会反复点，堆出一串相同记录
            if (t instanceof java.net.SocketTimeoutException) {
                return "上传超时 · 服务端可能已收到，可在云端核对";
            }
            return "上传失败：" + t.getClass().getSimpleName();
        }
    }

    /**
     * v3.4.1：用户反馈。正文由用户输入，连同最近日志一起送到同一个云端接口。
     *
     * <p>与 {@link #uploadBlocking} 走同一条路，只是多带 {@code msg}/{@code contact}：
     * 服务端见到 msg 就落 feedback 表（不参与按版本清理），否则仍是纯日志。</p>
     *
     * <p>日志上限比纯日志上传小，反馈的价值在正文与现场，不在 120KB 的刷屏尾巴。</p>
     *
     * @return 给界面提示的结果文案；失败不抛异常。
     */
    static String uploadFeedback(Context c, String msg, String contact) {
        String text = msg == null ? "" : msg.trim();
        if (text.isEmpty()) {
            return "请先写下遇到的问题";
        }
        if (text.length() > FEEDBACK_MAX) {
            text = text.substring(0, FEEDBACK_MAX);
        }
        if (!hasConsent(c)) {
            // 反馈本身就是用户主动送出的内容，但日志仍属诊断数据：没同意过就只发正文。
            return "请先在上传日志处同意诊断信息共享";
        }
        try {
            JSONObject payload = new JSONObject();
            payload.put("env", new JSONObject(collectEnv()));
            payload.put("ts", System.currentTimeMillis());
            payload.put("msg", text);
            String cc = contact == null ? "" : contact.trim();
            if (cc.length() > CONTACT_MAX) {
                cc = cc.substring(0, CONTACT_MAX);
            }
            payload.put("contact", cc);
            String log = ConfStore.uploadLogText();
            if (log != null && log.length() > FEEDBACK_LOG_MAX) {
                log = log.substring(log.length() - FEEDBACK_LOG_MAX);
            }
            payload.put("log", log == null ? "" : log);
            int code = postJson(payload);
            if (code >= 200 && code < 300) {
                return "反馈已送达，谢谢";
            }
            return "反馈发送失败：服务端返回 " + code;
        } catch (Throwable t) {
            return "反馈发送失败：" + t.getClass().getSimpleName();
        }
    }

    /**
     * v3.4.25：统一发送。gzip 压缩正文 + 5xx/超时重试一次。
     *
     * @return HTTP 状态码（含 4xx，调用方按状态码给文案）；网络异常或 5xx 重试后仍失败则抛出。
     */
    private static int postJson(JSONObject payload) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt <= RETRY_TIMES; attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(RETRY_DELAY_MS);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            HttpURLConnection cn = null;
            try {
                byte[] gz = gzip(payload.toString().getBytes(StandardCharsets.UTF_8));
                cn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
                cn.setRequestMethod("POST");
                cn.setConnectTimeout(CONNECT_MS);
                cn.setReadTimeout(READ_MS);
                cn.setRequestProperty("Content-Type", "application/json;charset=utf-8");
                // 服务端 functions/api/log.js 已按 Content-Encoding 解压（Workers 不会自动解）
                cn.setRequestProperty("Content-Encoding", "gzip");
                cn.setRequestProperty("Content-Length", String.valueOf(gz.length));
                cn.setDoOutput(true);
                try (OutputStream os = cn.getOutputStream()) {
                    os.write(gz);
                }
                int code = cn.getResponseCode();
                if (code < 500) {
                    return code;      // 2xx 成功；4xx 是我们自己发错，重试没意义
                }
                last = new IOException("HTTP " + code);
            } catch (IOException e) {
                last = e;
            } finally {
                if (cn != null) {
                    cn.disconnect();
                }
            }
        }
        throw last != null ? last : new IOException("unknown");
    }

    /** 日志是纯文本，压缩率通常 8~10 倍：120KB → 13KB，弱网下差别就是「能不能传上去」。 */
    private static byte[] gzip(byte[] src) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(src.length / 6 + 64);
        try (GZIPOutputStream gz = new GZIPOutputStream(bos)) {
            gz.write(src);
        }
        return bos.toByteArray();
    }

    private static String safe(String v) {
        return v == null ? "" : v;
    }
}
