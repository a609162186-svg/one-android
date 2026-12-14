# One Android Client

把 iOS 应用 `com.ios151.one` 逆向出的 API 协议，重写成一个独立的 Android 原生客户端（Java + View 体系）。

## 这是什么

- **不解包、不修改**原 App，只是复用了它的公开 HTTP 协议
- 协议来自静态分析：`One-unsigned.ipa`（未加密 Mach-O）+ 远端 `https://j7tu.com/main.dart.js`
- 完整的协议说明见 [PROTOCOL.md](PROTOCOL.md)

## 功能

| 模块 | 状态 |
|---|---|
| 域名池自动切换 + 签名 | 已实现 |
| bootstrap 取游客 token | 已实现 |
| 分类导航 + 作者列表（分页） | 已实现 |
| 详情页（49 字段解析） | 已实现 |
| HLS / 直链播放（ExoPlayer） | 已实现 |
| 搜索 | 接口已封装，待接 UI |
| 登录（SMS / 账号） | 接口已定位，待调通 |
| 下载（分块 + 断点） | 未实现 |

## 构建

### 本地
```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
gradle assembleDebug
```

### GitHub Actions
推送到 `main` 分支即自动构建，产物在同一 commit 的 Actions 页面
**Artifacts → one-client-debug** 下载。

打 tag 会自动建 Release 并附 APK：
```bash
git tag v0.1.0 && git push origin v0.1.0
```

## 已知限制

1. **游客 token 权限低**：搜索、作者作品列表多为空，`my/*` 返回 450。需要真实账号登录才能看到完整内容。
2. **HLS 可能加密**：原 App 内置 `HLSProxyServer` + `HLSLease` + `hlsKey`，说明分片需要额外签名或解密。当前直接交给 ExoPlayer，若播放失败说明需要补齐这层逻辑。
3. 详情页的 `video_file` / `video_hls` 在游客态下为空，属正常现象。

## 目录

```
app/src/main/java/com/one/client/
├── net/
│   ├── OneProtocol.java   # 签名 + AES 双向加解密
│   ├── OneClient.java     # OkHttp 客户端 + 业务封装 + 域名切换
│   └── Item.java          # 列表视图模型
└── ui/
    ├── MainActivity.java  # 分类 Tab + 网格列表 + 分页
    ├── DetailActivity.java
    └── PlayerActivity.java # Media3 ExoPlayer
```

## 免责

本项目仅用于协议研究与学习。内容版权归原站所有，使用者需自行承担合规责任。
