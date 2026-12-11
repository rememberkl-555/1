# 更新日志

## [1.1.0] - 2026-12-11

### 安全与加固
- **清理敏感文件与防泄露护栏**：移除 `public/assets/aistudio/` 静态任务书文件；`.gitignore` 屏蔽 `/public/assets/aistudio/`、`*.txt.notes`、`*.jks`、`*.keystore`；所有示例占位统一替换为 RFC 5737 地址 `203.0.113.13` 与 `mcp.example.com`。
- **应用层 Bearer 鉴权（纵深防御）**：新增可选 `authToken` 配置与一键随机生成，`POST /mcp` 与 `GET /mcp` 统一采用恒定时间比对校验 `Authorization: Bearer <token>`；`DroidCtlLogger` 同步脱敏动态 `authToken`。

### 新增功能与协议完善
- **`GET /mcp` 合法 SSE 保活流**：兼容 MCP 2025-06-18 连接器探测，在 `Accept` 允许 `text/event-stream` 时返回 `200 OK` + `X-Accel-Buffering: no` + 每 5 秒 `: keepalive\n\n`（6 次后主动关闭），不接受 SSE 返回 `406`，每连接独立协程不阻塞 `POST /mcp`。
- **截图授权主动告警**：新增高优先级通知渠道 `droidctl_action`（`IMPORTANCE_HIGH`），服务启动 3 秒后或投屏令牌失效时自动推送横幅通知（点击直达状态页），授权完成后自动消除；`screenshot` 失败改为结构化 JSON（含 `error`/`hint`/`auto_resolvable`/`since_boot`）；状态页未授权卡片改为醒目橙色告警。
- **能力边界声明**：`env_check` 新增 `device`、`process`、`capabilities`、`auth_mode`、`notes` 段；`sh_exec` 描述明确列出沙箱 UID 可用与不可用命令。
- **`clip_get` 前台自救与结构化错误**：Android 10+ 后台调用剪贴板时先尝试自动拉起前台并轮询等待，失败时返回结构化 JSON（`error`/`hint`/`auto_tried`）。
- **多设备端口约束与配置迁移**：远端落点端口限定 `18765-18799` 并增加多设备冲突提示；支持导出/导入 JSON 配置（永不包含 SSH 私钥，含 `authToken` 时二次确认）。
- **构建可复现与 CI**：`build.sh` 增加 `debug.keystore` 与 release 环境变量前置检查；新增 `.github/workflows/build.yml` 自动构建与单测流水线。

## [1.0.0] - 2026-12-11

### 新增功能
- **Streamable HTTP MCP 服务端**：监听 `127.0.0.1:8767/mcp`，完整支持 JSON-RPC 2.0（`initialize`、`notifications/initialized`、`ping`、`tools/list`、`tools/call`）、一次性 JSON 响应、`Mcp-Session-Id` 头及反代 `Host` 头放行。
- **11 项 Phase 1 设备工具**：`env_check`、`sh_exec`、`fs_list`、`fs_read`、`fs_write`、`http_fetch`、`clip_get`、`clip_set`、`app_launch`、`notify`、`screenshot`。
- **内置 SSH 反向隧道**：基于 `mwiede/jsch` 实现公钥认证反向端口转发、本地端口就绪探测、网络可用性监听（`NET_CAPABILITY_VALIDATED`）、20 秒保活心跳及 `3s -> 60s` 指数退避重连。
- **本机加密密钥库**：支持手机端直接生成 ECDSA-256 / RSA-4096 密钥对（及导入已有 Ed25519/ECDSA/RSA 私钥），全部配置通过 Android Keystore AES-256-GCM 加密存储。
- **后台保活与开机自启**：`START_STICKY` 前台服务、常驻控制通知、`PARTIAL_WAKE_LOCK` 与 `BOOT_COMPLETED` 自动拉起。
- **全中文 Jetpack Compose 界面**：首次 3 步引导配置、实时运行状态与一键自检、工具在线调试抽屉、5 MB 脱敏滚动日志查看器与完整配置页。
