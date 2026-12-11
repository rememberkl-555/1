# DroidCtl — Android 一体化 MCP 服务器与 SSH 反向隧道

> ### ⚠️ 安全红线（提交代码前必读）
> - 本仓库内**严禁出现**任何真实中转机 IP、真实域名、路径令牌、应用层令牌、SSH 私钥、`.jks` / `.keystore` 签名文件或包含凭据的任务书/笔记。
> - 文档、示例与测试中的占位符**统一使用**：域名 `mcp.example.com`、路径令牌 `phone-<TOKEN>`、示例 IP `203.0.113.13`（RFC 5737 文档保留网段）。
> - `.gitignore` 已屏蔽 `/public/assets/aistudio/`、`*.txt.notes`、`*.jks`、`*.keystore` 与 `debug.keystore`。
> - **每次 `git commit` 前必须执行自查**：
>   ```bash
>   git diff --cached | grep -nE '([0-9]{1,3}\.){3}[0-9]{1,3}|[0-9a-f]{32}'
>   ```
> - 若历史提交曾误入敏感文件，请在推送前于本地清理 Git 历史并通知协作者重新 clone：
>   ```bash
>   git filter-repo --path public/assets/aistudio --invert-paths
>   git push --force-with-lease origin main
>   ```

---

DroidCtl 将完整的 **MCP（Model Context Protocol）Streamable HTTP 服务端**（监听 `127.0.0.1:8767/mcp`）、**11 个原生 Android 设备工具**与**内置 SSH 反向隧道客户端**打包进单个 Android APK，无需安装 Termux、Python 或其他 SSH 客户端。

---

## 核心架构

- **MCP Streamable HTTP 服务端（`127.0.0.1:8767/mcp`）**：
  - 纯 Kotlin 实现 HTTP/1.1 + JSON-RPC 2.0，采用**每连接独立协程**并发处理。
  - `POST /mcp` 支持 `initialize`、`notifications/initialized`（202）、`ping`、`tools/list`、`tools/call`，放行 nginx 改写的 `Host: 127.0.0.1:8767`。
  - `GET /mcp` 在请求头 `Accept` 允许 `text/event-stream` 时返回合法的空 SSE 流（`200 OK`、`X-Accel-Buffering: no`，每 5 秒发送一次 `: keepalive\n\n`，共 6 次 / 30 秒后主动关闭）；不接受 SSE 时返回 `406`。
  - 支持可选**应用层 Bearer 令牌鉴权**（配置非空 `authToken` 时，`POST /mcp` 与 `GET /mcp` 均强制校验 `Authorization: Bearer <token>`，失败返回 `401`）。
- **内置 SSH 反向隧道**：基于 `com.github.mwiede:jsch:0.2.21`，支持公钥认证、仅绑定中转机回环端口（`127.0.0.1:<18765-18799> -> 127.0.0.1:<本地端口>`）、建隧道前探测本地端口就绪、20 秒心跳保活、`NET_CAPABILITY_VALIDATED` 网络监听与 `3s -> 60s` 指数退避重连。
- **截图授权主动提醒**：Android 14+ 重启或投屏被停后 `MediaProjection` 令牌会自动失效；DroidCtl 服务启动稳定 3 秒后若检测到未授权，会通过高优先级渠道（`droidctl_action`）弹出横幅提醒，点击直达状态页；授权完成后自动清除该通知。
- **Keystore 加密密钥库与日志脱敏**：SSH 私钥、应用层令牌与中转配置使用 **Android Keystore AES-256-GCM** 加密存储于 `filesDir/droidctl_config.enc`；5 MB 滚动日志（`filesDir/droidctl.log`）自动脱敏私钥、`/phone-<TOKEN>` 与 `authToken`。

---

## 构建与可复现说明

### 环境与版本约束
- **AGP 与 SDK 要求**：`compileSdk` 使用 `release(36) { minorApiLevel = 1 }`，本地编译需要 **AGP ≥ 8.9** 与 **Android SDK 36** 平台包、JDK 17。
- **SSH 依赖钉死**：保持 `com.github.mwiede:jsch:0.2.21`（**不要**替换为 `com.jcraft:jsch:0.1.55`，原版不支持 Ed25519 私钥导入）。
- **Gradle Wrapper**：仓库保留 `gradle/wrapper/gradle-wrapper.properties`，切勿将其加入 `.gitignore`。
- **CI 自动构建**：仓库已配置 `.github/workflows/build.yml`，每次 push / PR 自动生成临时调试签名、运行单测并产出 `droidctl-debug-apk`。

### 干净环境构建步骤

1. 生成本地调试签名（`debug.keystore` 不入库，clone 后需先执行一次）：
   ```bash
   keytool -genkeypair -v \
     -keystore debug.keystore -storetype PKCS12 \
     -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
     -storepass android -keypass android \
     -dname "CN=Android Debug,O=Android,C=US"
   ```
2. 执行构建与安装：
   ```bash
   ./build.sh debug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   *（如需发布签名包，请配置环境变量 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_PASSWORD` 后运行 `./build.sh release`；`build.sh` 已内置前置检查，缺文件或缺变量会直接给出明确报错。）*

---

## 中转机 nginx 反向代理配置

在公网中转机上将暗路径反代至手机隧道绑定的本地回环端口（默认 `18765`）：

```nginx
location ^~ /phone-<TOKEN>/ {
    proxy_pass http://127.0.0.1:18765/;
    proxy_http_version 1.1;
    proxy_set_header Host 127.0.0.1:8767;      # 必须改写，否则服务端或上游校验会触发 421
    proxy_set_header Connection "";
    proxy_buffering off;                        # GET /mcp SSE 保活流必须关闭缓冲
    proxy_read_timeout 3600s;

    # 若未启用 DroidCtl 应用层令牌，保持清空 Authorization：
    # proxy_set_header Authorization "";

    # 若启用了 DroidCtl 应用层 Bearer 令牌，必须改为透传（两者必须成对修改，只改一边必返回 401）：
    proxy_set_header Authorization $http_authorization;
}
```

> **重要提醒**：启用「应用层令牌（`authToken`）」时，客户端请求必须携带 `Authorization: Bearer <AUTH_TOKEN>`，且中转机 nginx **必须**将 `proxy_set_header Authorization "";` 改为 `proxy_set_header Authorization $http_authorization;`。只改 App 或只改 nginx 都会导致 `401 Unauthorized`。

---

## 多设备与配置迁移

### 多台手机接入同一中转机
- **一台中转机 = 一个远端端口 = 一台设备**（同一端口不能被两台手机同时绑定）。
- DroidCtl 允许的远端落点端口范围为 **`18765` ~ `18799`**。
- 接入第二台手机时：在第二台手机的「配置」页将远端落点端口改为 **`18766`**，并在中转机 nginx 新建一条独立的 `location ^~ /phone-<TOKEN_2>/` 指向 `http://127.0.0.1:18766/`。

### 换机 / 重装配置导出与导入
- 在「配置」页点击 **「导出 JSON」**，会生成 `droidctl-config-<yyyyMMdd>.json`，包含中转地址、端口、公网 URL、应用层令牌（导出前会二次确认）与公钥参考信息。
- **私钥永不导出**：导出文件中**绝不包含** `sshPrivateKeyPem`。
- 在新手机上点击 **「导入 JSON」** 恢复参数后，按提示重新点击「生成 SSH 密钥」，再将新公钥追加到中转机 `~/.ssh/authorized_keys` 即可。

---

## 已内置的 11 个 Phase 1 工具

| 工具名 | 入参 | 说明 |
|---|---|---|
| `env_check` | 无 | 返回设备信息、`process`（UID/包名）、`capabilities` 能力矩阵、`auth_mode`、服务/隧道状态与权限就绪情况 |
| `sh_exec` | `cmd`, `timeout_s`（默认 20） | 以应用沙箱 UID 执行普通 Shell 命令，返回 stdout/stderr/exit_code |
| `fs_list` | `path` | 列出目录内容，含文件大小、修改时间与是否目录 |
| `fs_read` | `path`, `max_bytes`（默认 65536） | 读取 UTF-8 文本，二进制文件自动返回 Base64 |
| `fs_write` | `path`, `content`, `append`（bool） | 写入或追加 UTF-8 文件内容 |
| `http_fetch` | `url`, `method`, `headers`, `body` | 由手机侧发起 HTTP/HTTPS 请求 |
| `clip_get` | 无 | 读取系统剪贴板；Android 10+ 后台调用时会先尝试自动拉起前台，失败返回结构化 JSON（含 `error`/`auto_tried`/`hint`） |
| `clip_set` | `text` | 写入纯文本到系统剪贴板 |
| `app_launch` | `package`, `activity`（可选） | 通过 Intent 启动已安装应用 |
| `notify` | `title`, `body` | 发送本地系统通知 |
| `screenshot` | 无 | MediaProjection 截屏返回 Base64 PNG；未授权时返回结构化 JSON（含 `error`/`hint`/`auto_resolvable`/`since_boot`）并弹出提醒通知 |

---

## 它做不到什么（沙箱能力边界）

`sh_exec` 运行在 DroidCtl 应用自身的沙箱 UID（非 `shell` uid 2000，非 `root` uid 0），因此明确存在以下权限边界（也可通过调用 `env_check` 查看 `capabilities` 字段实时获取）：

| 命令 / 操作 | 是否有权限 | 说明 |
|---|---|---|
| `echo` / `ls /data/data/<本应用包名>` / 读写应用私有目录 | **有** | 始终可用 |
| `ls /sdcard` 及共享存储读写 | **有（需授权）** | 需在状态页开启「所有文件访问（`MANAGE_EXTERNAL_STORAGE`）」 |
| `app_launch` 启动已安装应用 | **有** | 通过 Android Intent 启动 |
| `am start` / `pm list packages -3` / `pm install` | **无** | 需要 `shell` UID 或 Phase 2 Shizuku 接入 |
| `input tap` / `input swipe` / `uiautomator dump` | **无** | 需要 `shell` UID 或 Phase 2 Shizuku 接入 |
| `pkg` / `apt` / `pip`（Termux 生态工具链） | **无** | 本 APK 不内嵌 Termux prefix |
| `su`（超级用户提权） | **无** | 除非设备已 root 且手动放行，默认按非 root 沙箱处理 |

---

## 接口验证

### 应用内一键自检
在「状态」页点击 **「自检」**，会自动向 `http://127.0.0.1:8767/mcp`（若启用了 Bearer 令牌会自动附带请求头）依次发起 `initialize`、`notifications/initialized`、`tools/list` 与 `tools/call env_check`。

### 公网 `curl` 验证（SSE 流 + 工具列表）

```bash
# 1) 验证 GET /mcp SSE 保活流（应返回 200 + text/event-stream，5 秒内收到 ": keepalive"）
curl -N -m 12 -H 'Accept: text/event-stream' \
  https://mcp.example.com/phone-<TOKEN>/mcp -v 2>&1 | grep -E 'HTTP/|keepalive|Content-Type'

# 2) 验证 POST /mcp 返回 11 个工具（若启用应用层令牌，补充 -H 'Authorization: Bearer <AUTH_TOKEN>'）
curl -sS -X POST https://mcp.example.com/phone-<TOKEN>/mcp \
  -H 'Content-Type: application/json' \
  -H 'Accept: application/json, text/event-stream' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'
```

---

## 常见故障排查

- **`421 Misdirected Request`**：通常是中转机 nginx **没有改写 `Host` 请求头**。请在 `location` 内补上 `proxy_set_header Host 127.0.0.1:8767;` 并 reload nginx。
- **`401 Unauthorized`**：启用了 DroidCtl 应用层令牌（`authToken`），但请求未带 `Authorization: Bearer <AUTH_TOKEN>`，或 nginx 仍在执行 `proxy_set_header Authorization "";`。请检查两边配置是否成对修改，或调用 `env_check` 核对 `auth_mode`。
- **隧道一直重连**：确认已将应用内复制的公钥追加到中转机 `~/.ssh/authorized_keys`，中转机 `/etc/ssh/sshd_config` 已开启 `AllowTcpForwarding yes`，且远端端口（如 `18765`）未被另一台设备占用。
- **公网访问返回 `502`**：核对 DroidCtl「配置」页的「远端落点端口」与中转机 nginx 的 `proxy_pass http://127.0.0.1:<端口>/` 是否一致。
- **重启手机后截图工具报 `media_projection_not_authorized`**：Android 14+ 系统规定每次重启后必须手动重新点一次「屏幕截图授权」；服务启动 3 秒后会自动发高优先级提醒通知，点通知即可直达状态页重新授权。
- **`clip_get` 返回 `clipboard_needs_foreground`**：Android 10+ 限制后台读取剪贴板，DroidCtl 已尝试自动拉起前台但被系统后台启动策略拦截，手动切回 DroidCtl 前台即可读取。

### 国产与主流 ROM 重启自恢复 / 防后台冻结设置表

手机重启后要确保 `BootCompletedReceiver` 自动拉起前台服务并持续在线，请按机型完成以下设置：

| 厂商 / 系统 | 自启动管理 | 电池优化 / 后台策略 | 多任务锁定 / 附加项 |
|---|---|---|---|
| **小米（HyperOS / MIUI）** | 设置 → 应用设置 → 权限管理 → 自启动管理 → 允许 DroidCtl | 应用信息 → 省电策略 → **无限制** | 最近任务列表长按 DroidCtl → 加锁 |
| **华为（HarmonyOS / EMUI）** | 设置 → 应用和服务 → 应用启动管理 → 关闭「自动管理」 | 手动开启：**允许自启动 / 允许关联启动 / 允许后台活动** | 电池 → 更多电池设置 → 休眠时始终保持网络连接 |
| **OPPO（ColorOS）** | 设置 → 应用 → 自启动 → 允许 DroidCtl | 应用信息 → 耗电管理 → **允许完全后台行为** | 最近任务列表下拉或点右上角 → 锁定 |
| **vivo（OriginOS / FuntouchOS）** | i 管家 → 应用管理 → 权限管理 → 自启动 → 开启 | 设置 → 电池 → 后台耗电管理 → **允许后台高耗电** | 最近任务列表下滑锁定应用 |
| **三星（One UI）** | 设置 → 设备维护 → 电池 → 后台使用限制 → 加入「从不休眠的应用」 | 应用信息 → 电池 → **不受限制** | 最近任务列表点击应用图标 → 保持打开状态 |
