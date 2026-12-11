package com.example.mcp

import org.json.JSONArray
import org.json.JSONObject

data class McpToolSpec(
    val name: String,
    val description: String,
    val category: String,
    val requiredPermissionNote: String,
    val sampleArgumentsJson: String,
    val inputSchema: JSONObject
) {
    fun toMcpJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("description", description)
        put("inputSchema", inputSchema)
    }
}

object McpToolDefinitions {

    fun allTools(): List<McpToolSpec> = listOf(
        McpToolSpec(
            name = "env_check",
            description = "检查 Android 设备信息、进程 UID/包名、能力声明（capabilities）、鉴权模式（auth_mode）、服务 PID、SSH 隧道状态及各项权限就绪情况。只读操作，无副作用。",
            category = "系统",
            requiredPermissionNote = "无需额外权限",
            sampleArgumentsJson = "{}",
            inputSchema = schema(
                properties = JSONObject(),
                required = emptyList()
            )
        ),
        McpToolSpec(
            name = "sh_exec",
            description = "运行在应用沙箱 uid（非 shell、非 root）。可用：echo/cat/ls/find/grep/curl 等普通命令；不可用：pm、input、uiautomator、pkg/pip/apt、su。需要系统级操作请用 app_launch 或等待 Shizuku 接入。超时单位为秒（默认 20 秒，最大 120 秒）。",
            category = "系统",
            requiredPermissionNote = "应用 UID 沙箱权限",
            sampleArgumentsJson = """{"cmd":"uname -a && id","timeout_s":10}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("cmd", prop("string", "要通过 /system/bin/sh -c 执行的 Shell 命令字符串。"))
                    put("timeout_s", prop("integer", "最大执行超时时间，单位：秒（默认 20，范围 1-120）。"))
                },
                required = listOf("cmd")
            )
        ),
        McpToolSpec(
            name = "fs_list",
            description = "列出指定目录中的文件与子目录，返回大小（字节）、修改时间（毫秒时间戳及 ISO-8601）与是否目录。访问 /sdcard 需授予所有文件访问权限；应用私有目录始终可用。只读。",
            category = "文件系统",
            requiredPermissionNote = "访问 /sdcard 需「所有文件访问权限」",
            sampleArgumentsJson = """{"path":"."}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("path", prop("string", "绝对路径，或相对于应用私有目录 filesDir 的路径（例如 '.' 或 '/sdcard/Download'）。"))
                },
                required = listOf("path")
            )
        ),
        McpToolSpec(
            name = "fs_read",
            description = "读取文件内容，最多读取 max_bytes 字节（默认 65536 字节）。文本文件返回 UTF-8 文本，二进制文件自动返回 Base64。只读。",
            category = "文件系统",
            requiredPermissionNote = "访问 /sdcard 需「所有文件访问权限」",
            sampleArgumentsJson = """{"path":"droidctl.log","max_bytes":4096}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("path", prop("string", "绝对路径，或相对于应用私有目录 filesDir 的路径。"))
                    put("max_bytes", prop("integer", "最大读取字节数，单位：字节（默认 65536，上限 1048576）。"))
                },
                required = listOf("path")
            )
        ),
        McpToolSpec(
            name = "fs_write",
            description = "向文件写入或追加 UTF-8 文本内容，若父目录不存在会自动创建。副作用：会在磁盘创建或修改文件。",
            category = "文件系统",
            requiredPermissionNote = "访问 /sdcard 需「所有文件访问权限」",
            sampleArgumentsJson = """{"path":"mcp_probe.txt","content":"你好，来自 DroidCtl\n","append":false}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("path", prop("string", "绝对路径，或相对于应用私有目录 filesDir 的路径。"))
                    put("content", prop("string", "要写入的 UTF-8 文本内容。"))
                    put("append", prop("boolean", "为 true 时追加写入，为 false 时覆盖写入（默认 false）。"))
                },
                required = listOf("path", "content")
            )
        ),
        McpToolSpec(
            name = "http_fetch",
            description = "由手机侧网络栈发起 HTTP/HTTPS 请求，返回状态码、响应头与响应体（UTF-8 或 Base64），可用于抓取手机侧网络环境内容。副作用取决于请求方法。",
            category = "网络",
            requiredPermissionNote = "网络权限（INTERNET）",
            sampleArgumentsJson = """{"url":"https://httpbin.org/get","method":"GET"}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("url", prop("string", "目标 http:// 或 https:// 地址。"))
                    put("method", prop("string", "HTTP 方法：GET、POST、PUT、PATCH、DELETE、HEAD（默认 GET）。"))
                    put(
                        "headers",
                        JSONObject().apply {
                            put("type", "object")
                            put("description", "可选的 HTTP 请求头键值对。")
                            put("additionalProperties", JSONObject().put("type", "string"))
                        }
                    )
                    put("body", prop("string", "可选的 UTF-8 请求体（用于 POST/PUT/PATCH）。"))
                },
                required = listOf("url")
            )
        ),
        McpToolSpec(
            name = "clip_get",
            description = "读取 Android 系统剪贴板中的文本。Android 10 及以上系统限制必须应用处于前台才可读，后台调用会返回明确错误提示。只读。",
            category = "设备",
            requiredPermissionNote = "Android 10+ 需应用位于前台",
            sampleArgumentsJson = "{}",
            inputSchema = schema(
                properties = JSONObject(),
                required = emptyList()
            )
        ),
        McpToolSpec(
            name = "clip_set",
            description = "向 Android 系统剪贴板写入纯文本。副作用：会覆盖当前系统剪贴板内容。",
            category = "设备",
            requiredPermissionNote = "无需额外权限",
            sampleArgumentsJson = """{"text":"DroidCtl MCP 剪贴板测试"}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("text", prop("string", "要写入剪贴板的纯文本内容。"))
                },
                required = listOf("text")
            )
        ),
        McpToolSpec(
            name = "app_launch",
            description = "通过 Android Intent 按包名及可选 Activity 类名启动已安装应用。副作用：会在手机前台打开目标应用。",
            category = "设备",
            requiredPermissionNote = "桌面应用查询声明",
            sampleArgumentsJson = """{"package":"com.android.settings"}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("package", prop("string", "目标应用的 Android 包名（例如 'com.android.settings'）。"))
                    put("activity", prop("string", "可选的完整 Activity 类名。"))
                },
                required = listOf("package")
            )
        ),
        McpToolSpec(
            name = "notify",
            description = "在 DroidCtl 工具通知渠道发送一条本地系统通知。副作用：会在状态栏弹出通知。",
            category = "设备",
            requiredPermissionNote = "通知权限（Android 13+）",
            sampleArgumentsJson = """{"title":"DroidCtl 测试","body":"MCP 系统通知发送成功。"}""",
            inputSchema = schema(
                properties = JSONObject().apply {
                    put("title", prop("string", "通知标题文本。"))
                    put("body", prop("string", "通知正文内容。"))
                },
                required = listOf("title", "body")
            )
        ),
        McpToolSpec(
            name = "screenshot",
            description = "通过 MediaProjection 截取当前设备屏幕并返回 Base64 编码的 PNG 图片；未授权时返回引导文本。只读。",
            category = "设备",
            requiredPermissionNote = "MediaProjection 屏幕截图授权",
            sampleArgumentsJson = "{}",
            inputSchema = schema(
                properties = JSONObject(),
                required = emptyList()
            )
        )
    )

    private fun schema(properties: JSONObject, required: List<String>): JSONObject =
        JSONObject().apply {
            put("type", "object")
            put("properties", properties)
            if (required.isNotEmpty()) {
                put("required", JSONArray(required))
            }
            put("additionalProperties", false)
        }

    private fun prop(type: String, description: String): JSONObject =
        JSONObject().apply {
            put("type", type)
            put("description", description)
        }
}
