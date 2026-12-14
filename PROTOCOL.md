# One.app 协议说明

协议来源：`One-unsigned.ipa` 静态分析 + `https://j7tu.com/main.dart.js`（dart2js 产物，7.2MB）。

## 1. 端点

```
POST https://{host}/v2.5/{path}
```

域名池（硬编码 9 个，均为 `*.com` 子域，DNS 指向 WAF 中转）：

```
api.632d809.com   api.5ce3771.com   api.3459381.com
api.43b8477.com   api.35a46dd.com   api.2b37894.com
api.em1oifd0.com  api.61c76a0.com   api.j7y675.com
```

任选其一即可，实测内容一致。

## 2. 认证头

| 头 | 值 |
|---|---|
| `platform` | `3`（3=iOS，Android 客户端沿用） |
| `uuid` | 小写 `8-4-4-4-12`。**大写会返回 code 412「设备id格式」** |
| `timestamp` | 秒级 Unix 时间戳 |
| `token` | JWT，bootstrap 对游客也会下发 |
| `app-version` | `2.6.4.1` |
| `user-key` | 用户 key，游客为空串 |
| `ip` | `0.0.0.0` |
| `sign` | 见下 |

### 签名

```
inner = "0.0.0.0.{platform}.{timestamp}.{user-key}.{uuid}"
sign  = md5( md5(inner) + SIGN_KEY )
SIGN_KEY = "m4n2hjPeYWkD6tFpqKF^3HO^h24P@idT"
```

注意是**两层 md5**：内层得到 32 位小写 hex，拼上 key 后再 md5 一次。

## 3. 请求体

必须加密，否则被 WAF 拦成 **406 Not Acceptable**。

```
明文 = urlencode(params)          // a=1&b=2
body = base64( AES-128-CBC-PKCS7(明文) )
key  = "l*bv%Ziq000Biaog"         // 16 字节，直接当 ASCII 用
iv   = "8597506002939249"         // 16 字节，同上
Content-Type: application/x-www-form-urlencoded
```

> 明文 body、query string 传参、JSON body 都会失败。
> body 为空串（`""`）时不会被拦，所以无参接口可以发空 body。

## 4. 响应体

```
base64 → AES-128-CBC/PKCS7（同 key/iv）→ JSON 字符串
```

结构统一为：
```json
{"code": 200, "message": "请求成功", "data": {...}}
```

少量错误响应是未加密的明文 JSON（如 401/406/412），解析时要兜底。

## 5. 常用错误码

| code | 含义 |
|---|---|
| 200 | 成功 |
| 401 | 缺少 token / 授权失败 |
| 406 | WAF 拦截（参数未加密或 query 传参） |
| 412 | 参数缺失或格式错误（含 uuid 大写） |
| 450 | 需要登录 |
| 451 | 登录态失效，需重新登录 |
| 500 | 服务端异常或域名失效 |

## 6. 已验证接口

| 路径 | 说明 |
|---|---|
| `/v2.5/bootstrap` | 初始化，返回 user + token + domain + switches + 广告位 |
| `/v2.5/article/last/date` | 服务器最新日期 |
| `/v2.5/article/detail?id=` | 详情，49 字段 |
| `/v2.5/article/day?published_at=` | 每日精选 |
| `/v2.5/article/discovery?published_at=` | 发现流 |
| `/v2.5/article/search?keyword=&model_id=&series_category=&page=&size=` | 搜索（游客结果为空） |
| `/v2.5/actor/getMainNavigations` | 分类导航 |
| `/v2.5/actor/getMainNavigationActors?main_navigation_id=&tag_ids=&page=&size=` | 分类下作者 |
| `/v2.5/actor/getHotActors?page=&size=&keyword=` | 热门作者 |
| `/v2.5/actor/getActorArticles?id=&page=&size=&keyword=&sort=` | 作者作品（游客为空） |
| `/v2.5/series/manga/list?page=&size=` | 漫画列表 |
| `/v2.5/series/album/list?page=&size=` | 写真集列表 |
| `/v2.5/comment/list?article_id=&page=&size=&sorting=` | 评论 |
| `/v2.5/navigation/getDemandTagList` | 需求标签 |

## 7. 详情字段（article/detail）

```
id title author content description thumb thumbnail tags tag_list
published_at created_at updated_at views like_number reply_counts
share_number download_count collection_number chapter vol series_id
series_category model_id pid folder_id folder_name sort status align
video video_file video_hls video_hls_h265 video_cover video_content video_length
audio_file audio_hls srt_path subtitle is_subtitle preview_video
is_collected is_like is_decode is_limit_free only_vip_download no_vip_download_coin
download_images download_original demand_activity collection_list command_set
```

播放优先级建议：`video_hls` → `video_file` → `video_hls_h265` → `audio_hls`。

## 8. HLS 机制（未完全还原）

原 App 原生层存在以下组件，说明 HLS 不是直接播：

```
HLSProxyServer   本地 127.0.0.1 起 HTTP 代理，改写 m3u8
HLSLease         分片租约，带过期时间
LaneSession      多线路会话切换
hlsKey           分片解密密钥（配置项）
hlsEnabled / hlsPreferH264 / hlsMinIndexMB   配置开关
```

推测流程：拉 m3u8 → 重写分片 URL 加签名参数 → 本地代理转给播放器 → 分片用 `hlsKey` 解密。

当前 Android 端直接把 m3u8 交给 ExoPlayer，**若播放 403/解码失败，说明这层逻辑必须补齐**。

## 9. 其它密钥（代码中出现，用途待确认）

```
8597506002939249    AES IV 同时用作某些场景的 key
kbJYtBJUECT0oyjo    用户缓存加密
saIZXc4yMvq0Iz56    用户缓存加密
v6lnc7yqkiof47q5    未定位
```

这些字符串统一走 `md5hex(x)` 转 16 字节后作为 key 使用。
