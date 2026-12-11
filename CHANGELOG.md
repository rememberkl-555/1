# 更新日志

## [1.0.0] - 2026-12-11

### 新增功能
- **Streamable HTTP MCP 服务端**：监听 `127.0.0.1:8767/mcp`，完整支持 JSON-RPC 2.0（`initialize`、`notifications/initialized`、`ping`、`tools/list`、`tools/call`）、一次性 JSON 响应、`GET /mcp` 返回 405、`Mcp-Session-Id` 头及反代 `Host` 头放行。
- **11 项 Phase 1 设备工具**：`env_check`、`sh_exec`、`fs_list`、`fs_read`、`fs_write`、`http_fetch`、`clip_get`、`clip_set`、`app_launch`、`notify`、`screenshot`。
- **内置 SSH 反向隧道**：基于 `mwiede/jsch` 实现公钥认证反向端口转发、本地端口就绪探测、网络可用性监听（`NET_CAPABILITY_VALIDATED`）、20 秒保活心跳及 `3s -> 60s` 指数退避重连。
- **本机加密密钥库**：支持手机端直接生成 ECDSA-256 / RSA-4096 密钥对（及导入已有 Ed25519/ECDSA/RSA 私钥），全部配置通过 Android Keystore AES-256-GCM 加密存储。
- **后台保活与开机自启**：`START_STICKY` 前台服务、常驻控制通知、`PARTIAL_WAKE_LOCK` 与 `BOOT_COMPLETED` 自动拉起。
- **全中文 Jetpack Compose 界面**：首次 3 步引导配置、实时运行状态与一键自检、工具在线调试抽屉、5 MB 脱敏滚动日志查看器与完整配置页。
