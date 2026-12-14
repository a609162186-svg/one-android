package com.one.client.net;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * One.app 协议实现
 *
 * 来源：One-unsigned.ipa 静态分析 + https://j7tu.com/main.dart.js (dart2js)
 *
 * 认证（全部在 HTTP 头）：
 *   platform / uuid / timestamp / token / app-version / sign / user-key / ip
 *   sign = md5( md5("0.0.0.0.{platform}.{timestamp}.{user-key}.{uuid}") + SIGN_KEY )
 *
 * 请求体：base64( AES-128-CBC-PKCS7( urlencode(params) ) )
 * 响应体：base64 -> AES-128-CBC-PKCS7 -> JSON
 * 明文 body 或 query 传参会被 WAF 拦成 406。
 */
public final class OneProtocol {

    public static final java.util.List<String> HOSTS = java.util.Arrays.asList(
            "api.632d809.com", "api.5ce3771.com", "api.3459381.com",
            "api.43b8477.com", "api.35a46dd.com", "api.2b37894.com",
            "api.em1oifd0.com", "api.61c76a0.com", "api.j7y675.com");

    public static final String PREFIX = "/v2.5";
    public static final String SIGN_KEY = "m4n2hjPeYWkD6tFpqKF^3HO^h24P@idT";
    private static final byte[] AES_KEY = "l*bv%Ziq000Biaog".getBytes();
    private static final byte[] AES_IV = "8597506002939249".getBytes();
    public static final String PLATFORM = "3";
    public static final String APP_VERSION = "2.6.4.1";
    public static final String USER_AGENT = "One/2.1.0 (Android; SDK 34)";

    private OneProtocol() {
    }

    // ---------------- 基础工具 ----------------

    public static String md5Hex(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] out = md.digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** 生成小写 8-4-4-4-12 设备 id，服务端对大小写敏感 */
    public static String newDeviceId() {
        return UUID.randomUUID().toString().toLowerCase();
    }

    /** 校验并规范化设备 id，非法时重新生成 */
    public static String normalizeDeviceId(String id) {
        if (id != null
                && id.matches("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")) {
            return id;
        }
        return newDeviceId();
    }

    /** 请求签名 */
    public static String sign(String timestamp, String userKey, String deviceId) {
        String inner = "0.0.0.0." + PLATFORM + "." + timestamp + "." + userKey + "." + deviceId;
        return md5Hex(md5Hex(inner) + SIGN_KEY);
    }

    /** 组装认证头 */
    public static Map<String, String> authHeaders(String deviceId, String token, String userKey) {
        String ts = String.valueOf(System.currentTimeMillis() / 1000L);
        Map<String, String> h = new LinkedHashMap<>();
        h.put("platform", PLATFORM);
        h.put("uuid", normalizeDeviceId(deviceId));
        h.put("timestamp", ts);
        h.put("token", token == null ? "" : token);
        h.put("app-version", APP_VERSION);
        h.put("sign", sign(ts, userKey == null ? "" : userKey, normalizeDeviceId(deviceId)));
        h.put("user-key", userKey == null ? "" : userKey);
        h.put("ip", "0.0.0.0");
        h.put("User-Agent", USER_AGENT);
        h.put("Content-Type", "application/x-www-form-urlencoded");
        return h;
    }

    // ---------------- 参数编码 ----------------

    public static String encodeForm(Map<String, ?> params) {
        if (params == null || params.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        Iterator<? extends Map.Entry<String, ?>> it = params.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, ?> e = it.next();
            if (e.getValue() == null) continue;
            if (sb.length() > 0) sb.append('&');
            sb.append(urlEncode(e.getKey())).append('=').append(urlEncode(String.valueOf(e.getValue())));
        }
        return sb.toString();
    }

    private static String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }

    // ---------------- AES ----------------

    public static byte[] aesEncrypt(byte[] plain) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(AES_KEY, "AES"), new IvParameterSpec(AES_IV));
        return c.doFinal(plain);
    }

    public static byte[] aesDecrypt(byte[] cipher) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(AES_KEY, "AES"), new IvParameterSpec(AES_IV));
        return c.doFinal(cipher);
    }

    /** map -> 加密后的 base64 请求体 */
    public static String encodeBody(Map<String, ?> params) throws Exception {
        String form = encodeForm(params);
        byte[] enc = aesEncrypt(form.getBytes("UTF-8"));
        return android.util.Base64.encodeToString(enc, android.util.Base64.NO_WRAP);
    }

    /** base64 响应体 -> 明文字节 */
    public static byte[] decodeBody(String base64) throws Exception {
        byte[] raw = android.util.Base64.decode(base64.trim(), android.util.Base64.DEFAULT);
        return aesDecrypt(raw);
    }
}
