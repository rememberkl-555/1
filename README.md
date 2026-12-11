# DroidCtl — Android 一体化 MCP 服务器与 SSH 反向隧道

DroidCtl 将完整的 **MCP（Model Context Protocol）Streamable HTTP 服务端**（监听 `127.0.0.1:8767/mcp`）、**11 个原生 Android 设备工具**与**内置 SSH 反向隧道客户端**打包进单个 Android APK，无需安装 Termux、Python 或其他 SSH 客户端。

---

## 核心架构

- **MCP Streamable HTTP 服务端（`127.0.0.1:8767/mcp`）**：纯 Kotlin 实现 HTTP/1.1 + JSON-RPC 2.0，接受 `Accept: application/json, text/event-stream` 并返回一次性 `application/json` 响应，`GET /mcp` 返回 `405`，`notifications/initialized` 返回 `202`，放行 nginx 改写的 `Host: 127.0.0.1:8767`（避免 421 拦截）。
- **内置 SSH 反向隧道**：基于 `com.github.mwiede:jsch`，支持公钥认证、仅绑定中转机回环端口（`127.0.0.1:<远端端口> -> 127.0.0.1:<本地端口>`）、建隧道前先探测本地端口就绪、20 秒心跳保活、基于 `NET_CAPABILITY_VALIDATED` 的网络状态监听与 `3s -> 60s` 指数退避重连。
- **Keystore 加密密钥库**：SSH 私钥与中转配置使用 **Android Keystore AES-256-GCM** 加密存储于 `filesDir/droidctl_config.enc`，绝不明文落盘；5 MB 滚动日志（`filesDir/droidctl.log`）自动脱敏私钥与路径令牌。
- **后台保活与开机自启**：`START_STICKY` 前台服务 + 不可滑动清除的常驻通知、`PARTIAL_WAKE_LOCK` 唤醒锁、开机广播自启。

---

## 安装与首次配置

1. 构建并安装 APK：
   ```bash
   ./build.sh debug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   *（如需发布签名包，请配置环境变量 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_PASSWORD` 后运行 `./build.sh release`。）*
2. 打开 **DroidCtl**，按首次引导完成 3 步配置：
   - **第 1 步（SSH 中转服务器）**：填写中转机 IP/域名、SSH 端口（默认 `22`）、用户名（默认 `root`）与远端落点端口（默认 `18765`）。
   - **第 2 步（公网 MCP 入口地址）**：填写公网连接器 URL（如 `https://mcp.example.com/phone-<TOKEN>/mcp`），页面展示与日志中均会自动脱敏令牌。
   - **第 3 步（本机 SSH 密钥对）**：点击「生成 SSH 密钥」（支持 ECDSA-256 / RSA-4096，亦支持导入已有 Ed25519/ECDSA/RSA 私钥），点击「复制公钥」并将其追加至中转机 `~/.ssh/authorized_keys`。*（私钥始终留在手机本机，绝不外传。）*
3. 点击「保存并启动 MCP 与隧道」（或先选「仅启动本地 MCP」测试本地接口）。
4. 在「状态」页按需点击权限卡片完成授权：
   - **通知权限**：Android 13+ 显示常驻服务通知及 `notify` 工具所需。
   - **所有文件 (`/sdcard`)**：跳转系统「所有文件访问权限」页；未授予时文件工具自动降级至应用私有目录并给出明确报错提示。
   - **电池优化白名单**：防止系统休眠杀后台。
   - **屏幕截图授权**：授予 `MediaProjection` 后即可通过 `screenshot` 工具截屏。

---

## 已内置的 11 个 Phase 1 工具

| 工具名 | 入参 | 说明 |
|---|---|---|
| `env_check` | 无 | 返回 Android 版本、机型、ABI、服务 PID、隧道状态与权限就绪情况 |
| `sh_exec` | `cmd`, `timeout_s`（默认 20） | 以应用 UID 通过 `ProcessBuilder` 执行命令，返回 stdout/stderr/exit_code |
| `fs_list` | `path` | 列出目录内容，含文件大小、修改时间与是否目录 |
| `fs_read` | `path`, `max_bytes`（默认 65536） | 读取 UTF-8 文本，二进制文件自动返回 Base64 |
| `fs_write` | `path`, `content`, `append`（bool） | 写入或追加 UTF-8 文件内容 |
| `http_fetch` | `url`, `method`, `headers`, `body` | 由手机侧发起 HTTP/HTTPS 请求 |
| `clip_get` | 无 | 读取系统剪贴板（Android 10+ 后台调用时返回明确提示） |
| `clip_set` | `text` | 写入纯文本到系统剪贴板 |
| `app_launch` | `package`, `activity`（可选） | 通过 Intent 启动已安装应用 |
| `notify` | `title`, `body` | 发送本地系统通知 |
| `screenshot` | 无 | MediaProjection 截屏返回 Base64 PNG，未授权时返回引导文本 |

---

## 接口验证

### 应用内一键自检
在「状态」页点击「自检」，自动向 `http://127.0.0.1:8767/mcp` 依次发起 `initialize`、`notifications/initialized`、`tools/list` 与 `tools/call env_check`。

### 公网 `curl` 验证
```bash
curl -sS -X POST https://<你的域名>/phone-<TOKEN>/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

---

## 权限声明说明

| 权限 | 用途说明 |
|---|---|
| `INTERNET` | 本地 MCP 回环服务、SSH 反向隧道与 `http_fetch` 工具 |
| `ACCESS_NETWORK_STATE` | 监听 `NET_CAPABILITY_VALIDATED`，断网/飞行模式恢复或开机后自动建连 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | Android 14+ 后台常驻运行 MCP 服务与 SSH 隧道 |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | 用户授权 `screenshot` 截屏时升级前台服务类型 |
| `WAKE_LOCK` | 可选持有 `PARTIAL_WAKE_LOCK`，保证锁屏期间 20 秒 SSH 心跳不掉线 |
| `RECEIVE_BOOT_COMPLETED` | 手机重启后自动拉起前台服务 |
| `POST_NOTIFICATIONS` | 显示常驻状态通知与支持 `notify` 工具 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 引导加入电池优化白名单，提升后台存活率 |
| `MANAGE_EXTERNAL_STORAGE` | 可选在系统设置中手动开启，允许 `fs_*` 工具读写 `/sdcard` |

---

## 常见故障排查

- **隧道一直处于重连状态**：确认已将应用内复制的公钥添加到中转机 `~/.ssh/authorized_keys`，且中转机 `/etc/ssh/sshd_config` 开启了 `AllowTcpForwarding yes`。
- **公网访问返回 502**：检查 DroidCtl「配置」页的「远端落点端口」是否与中转机 nginx 的 `proxy_pass http://127.0.0.1:<端口>/` 一致。
- **锁屏一段时间后断线**：请开启「电池优化白名单」，并按「配置」页中的国产厂商指引开启自启动与无限制后台权限。
- **`clip_get` 提示需前台运行**：Android 10+ 系统安全限制禁止后台读剪贴板，将 DroidCtl 切到前台后重试即可。
