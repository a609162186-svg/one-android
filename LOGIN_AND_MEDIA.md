# 登录与媒体链路实测结论

记录于 2026-12-14，全部结论均由真实请求验证。

## 一、登录接口：已打通

### 验证码登录

```
POST /v2.5/user/login
params: mobile, area, code, login_type=0
```

- `login_type=0` 短信验证码登录
- `login_type=-1` 同上，走另一分支（无图形验证）
- `login_type=1` 密码登录，参数为 `mobile, area, password, login_type=1`
- 可选 `channel_code`（渠道码）

### 发验证码

```
POST /v2.5/sendsms
params: mobile, area
```

### 快速登录（复用上次 user_key）

```
POST /v2.5/user/quickLogin
params: user_key
```

这是原 App 的「一键登录」：本地存了 `user_key` 就直接换新 token。

### 实测证据

```
user/login (password, 假账号)  -> 412  "账户或者密码错误，还有4次机会"
user/login (code, 假验证码)    -> 412  "验证码不存在或已过期, 手机号：86-13800138000"
```

两条都返回**业务层的明确错误**（而不是 406/500/401），说明签名、加密、字段名全部正确，只缺真实凭据。

### 实现要点

1. 登录请求的 `sign` 计算中 `user-key` 传空字符串，登录成功后才用服务端下发的 `user_key`。
2. 登录成功后必须保存 `data.user.token` 与 `data.user.user_key`，后续所有请求都要带上。
3. `quickLogin` 需要 `user_key` 非空，否则客户端直接抛「用户密钥为空」。

## 二、媒体地址：已定位

### 域名池来源

`bootstrap` 响应的 `data.domain` 字段下发了完整的域名表：

| 键 | 用途 |
|---|---|
| `api` | 业务 API 备用域名 |
| `video` | 视频直链（mp4） |
| `video_hls` | 视频 HLS（m3u8） |
| `audio` / `audio_hls` | 音频 |
| `image` / `image_low` | 图片 |
| `flutter_video_play` | Flutter 端播放域名 |

详情接口返回的 `video_file` / `video_hls` 是**相对路径**，必须拼到对应域名上：

```
video_file: /one/compress/decry/vd/.../decrypt/WYxM.mp4
最终地址:   {domain.video[n]} + video_file
```

### 实测：直链可播

```
GET https://46e9nz.mfpt8g.com{path}
-> 307 Location: https://mk0603vd.upmf83.com{path}

GET https://mk0603vd.upmf83.com{path}
-> 200 OK
   Content-Type: video/mp4
   Content-Length: 402347321
   Accept-Ranges: bytes
   Access-Control-Allow-Origin: *
```

结论：**mp4 直链只需跟随 307 跳转即可播，不需要任何认证头**。ExoPlayer 默认就会跟随重定向。

### 实测：HLS 未取到样本

游客态下 `video_hls`、`audio_hls`、`video_hls_h265` 全部为空字符串。
`video_hls` 域名池请求详情里的相对路径返回 404，说明 HLS 的路径规则与 mp4 不同，
且需要登录后服务端才会下发 `video_hls` 字段。

**因此 HLS 层尚未验证**，原 App 里的这套机制仍未还原：

- `HLSProxyServer`：本地起 HTTP 服务改写 m3u8
- `HLSLease`：分片租约，带过期时间
- `laneSession`：多线路切换
- `hlsKey`：分片解密密钥

推测服务端 m3u8 内的分片 URL 需要签名或二次解密，无法直接交给播放器。
**待办：用真实账号登录后取一条 `video_hls` 非空的详情，拉 m3u8 原文确认。**

## 三、下一步

1. 真实账号登录 → 保存 token / user_key
2. 取一条 `video_hls` 非空的详情 → 下载 m3u8 → 判断是否加密
3. 若加密，还原 `HLSLease` 的签名算法，在客户端复刻或做本地代理
4. 接搜索 UI（接口已封装，游客态返回空数组）
