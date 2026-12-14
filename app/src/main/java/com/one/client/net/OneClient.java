package com.one.client.net;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 单例 API 客户端：负责设备 id 持久化、bootstrap 取 token、多域名切换。
 */
public final class OneClient {

    private static final MediaType FORM = MediaType.parse("application/x-www-form-urlencoded");
    private static final String PREFS = "one_client";

    private static volatile OneClient instance;

    private final OkHttpClient http;
    private final SharedPreferences prefs;

    private volatile String host = OneProtocol.HOSTS.get(0);
    private String deviceId;
    private String token = "";
    private String userKey = "";

    private OneClient(Context ctx) {
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        this.deviceId = OneProtocol.normalizeDeviceId(prefs.getString("device_id", null));
        this.token = prefs.getString("token", "");
        this.userKey = prefs.getString("user_key", "");
        prefs.edit().putString("device_id", deviceId).apply();
        this.http = new OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    public static OneClient get(Context ctx) {
        if (instance == null) {
            synchronized (OneClient.class) {
                if (instance == null) instance = new OneClient(ctx);
            }
        }
        return instance;
    }

    public String deviceId() { return deviceId; }
    public String token() { return token; }
    public String userKey() { return userKey; }
    public String host() { return host; }

    public void setToken(String token, String userKey) {
        this.token = token == null ? "" : token;
        this.userKey = userKey == null ? "" : userKey;
        prefs.edit().putString("token", this.token).putString("user_key", this.userKey).apply();
    }

    /** 未登录时是否已有游客 token */
    public boolean hasToken() {
        return token != null && !token.isEmpty();
    }

    // ---------------- 底层请求 ----------------

    public JSONObject call(String path, Map<String, ?> params) throws Exception {
        return callOn(host, path, params);
    }

    public JSONObject callOn(String useHost, String path, Map<String, ?> params) throws Exception {
        String url = "https://" + useHost + (path.startsWith("/") ? path : OneProtocol.PREFIX + "/" + path);
        String body = OneProtocol.encodeBody(params == null ? new java.util.LinkedHashMap<>() : params);
        Map<String, String> headers = OneProtocol.authHeaders(deviceId, token, userKey);

        Request.Builder rb = new Request.Builder().url(url).post(RequestBody.create(body, FORM));
        for (Map.Entry<String, String> e : headers.entrySet()) {
            rb.header(e.getKey(), e.getValue());
        }

        try (Response resp = http.newCall(rb.build()).execute()) {
            String raw = resp.body() == null ? "" : resp.body().string();
            if (!resp.isSuccessful()) {
                throw new IOException("HTTP " + resp.code() + ": " + truncate(raw));
            }
            String text;
            try {
                text = new String(OneProtocol.decodeBody(raw), "UTF-8");
            } catch (Exception notEncrypted) {
                text = raw;   // 少量错误响应是明文 JSON
            }
            return new JSONObject(text);
        }
    }

    private static String truncate(String s) {
        return s == null ? "" : (s.length() > 200 ? s.substring(0, 200) : s);
    }

    /** 依次尝试域名池，直到拿到 code=200 */
    public JSONObject callWithFallback(String path, Map<String, ?> params) throws Exception {
        JSONObject last = null;
        Exception lastErr = null;
        for (String h : OneProtocol.HOSTS) {
            try {
                JSONObject r = callOn(h, path, params);
                last = r;
                int code = r.optInt("code", -1);
                if (code == 200 || code == 450 || code == 451) {
                    host = h;
                    return r;
                }
            } catch (Exception e) {
                lastErr = e;
            }
        }
        if (last != null) return last;
        throw lastErr == null ? new IOException("所有域名均不可用") : lastErr;
    }

    // ---------------- 业务封装 ----------------

    /** bootstrap 会下发游客/用户 token，必须最先调用 */
    public JSONObject bootstrap() throws Exception {
        JSONObject r = callWithFallback("bootstrap", new java.util.HashMap<>());
        if (r.optInt("code") == 200) {
            JSONObject user = r.optJSONObject("data") != null
                    ? r.getJSONObject("data").optJSONObject("user") : null;
            if (user != null) {
                setToken(user.optString("token", token), user.optString("user_key", userKey));
            }
        }
        return r;
    }

    // ---------------- 登录 ----------------

    /** 是否已用真实账号登录（游客的 user_key 为空） */
    public boolean isLoggedIn() {
        return userKey != null && !userKey.isEmpty();
    }

    /** 发短信验证码 */
    public JSONObject sendSms(String mobile, String area) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("mobile", mobile);
        p.put("area", area == null || area.isEmpty() ? "86" : area);
        return callWithFallback("user/sendsms", p);
    }

    /** 验证码登录，成功后自动保存 token / user_key */
    public JSONObject loginByCode(String mobile, String area, String code) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("mobile", mobile);
        p.put("area", area == null || area.isEmpty() ? "86" : area);
        p.put("code", code);
        p.put("login_type", 0);
        JSONObject r = callWithFallback("user/login", p);
        adoptLogin(r);
        return r;
    }

    /** 密码登录 */
    public JSONObject loginByPassword(String mobile, String area, String password) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("mobile", mobile);
        p.put("area", area == null || area.isEmpty() ? "86" : area);
        p.put("password", password);
        p.put("login_type", 1);
        JSONObject r = callWithFallback("user/login", p);
        adoptLogin(r);
        return r;
    }

    /** 用本地缓存的 user_key 一键登录 */
    public JSONObject quickLogin() throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("user_key", userKey);
        JSONObject r = callWithFallback("user/quickLogin", p);
        adoptLogin(r);
        return r;
    }

    public JSONObject logout() throws Exception {
        JSONObject r = callWithFallback("user/logout", null);
        setToken("", "");
        return r;
    }

    private void adoptLogin(JSONObject r) throws Exception {
        if (r == null || r.optInt("code") != 200) return;
        JSONObject d = r.optJSONObject("data");
        if (d == null) return;
        JSONObject user = d.optJSONObject("user");
        if (user == null) user = d;
        String t = user.optString("token", "");
        String k = user.optString("user_key", "");
        if (!t.isEmpty()) setToken(t, k);
    }


    public JSONObject mainNavigations() throws Exception {
        return callWithFallback("actor/getMainNavigations", null);
    }

    public JSONObject navActors(Object navId, int page, int size, String tagIds) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("main_navigation_id", navId);
        p.put("page", page);
        p.put("size", size);
        p.put("tag_ids", tagIds == null ? "" : tagIds);
        return callWithFallback("actor/getMainNavigationActors", p);
    }

    public JSONObject hotActors(int page, int size) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("page", page);
        p.put("size", size);
        p.put("keyword", "");
        return callWithFallback("actor/getHotActors", p);
    }

    public JSONObject search(String keyword, int modelId, int page, int size) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("keyword", keyword);
        p.put("model_id", modelId);
        p.put("series_category", 0);
        p.put("page", page);
        p.put("size", size);
        return callWithFallback("article/search", p);
    }

    public JSONObject articleDetail(Object id) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("id", id);
        return callWithFallback("article/detail", p);
    }

    public JSONObject articleDiscovery(String publishedAt) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("published_at", publishedAt);
        return callWithFallback("article/discovery", p);
    }

    public JSONObject articleDay(String publishedAt) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("published_at", publishedAt);
        return callWithFallback("article/day", p);
    }

    public JSONObject lastDate() throws Exception {
        return callWithFallback("article/last/date", null);
    }

    public JSONObject mangaList(int page, int size) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("page", page);
        p.put("size", size);
        return callWithFallback("series/manga/list", p);
    }

    public JSONObject comments(Object articleId, int page, int size) throws Exception {
        Map<String, Object> p = new java.util.LinkedHashMap<>();
        p.put("article_id", articleId);
        p.put("page", page);
        p.put("size", size);
        p.put("sorting", 0);
        return callWithFallback("comment/list", p);
    }

    public JSONObject demandTags() throws Exception {
        return callWithFallback("navigation/getDemandTagList", null);
    }

    /** 图片等相对路径补全成绝对地址 */
    public String absoluteUrl(String path) {
        if (path == null || path.isEmpty()) return "";
        if (path.startsWith("http://") || path.startsWith("https://")) return path;
        return "https://" + host + (path.startsWith("/") ? path : "/" + path);
    }
}
