package com.example

import android.content.Context
import android.os.Build
import android.os.Process
import androidx.test.core.app.ApplicationProvider
import com.example.data.DroidCtlConfig
import com.example.data.KeyCipher
import com.example.data.SecureConfigStore
import com.example.data.SshKeyGenerator
import com.example.data.SshKeyType
import com.example.logging.DroidCtlLogger
import com.example.mcp.McpHttpServer
import com.example.mcp.McpProtocolHandler
import com.example.mcp.McpToolExecutor
import com.example.service.DroidCtlRuntimeState
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DroidCtlMcpServerTest {

    private lateinit var context: Context
    private lateinit var logger: DroidCtlLogger
    private lateinit var server: McpHttpServer
    private val httpClient = OkHttpClient()
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DroidCtlRuntimeState.updateCurrentConfig(DroidCtlConfig())
        DroidCtlRuntimeState.clearMediaProjectionConsent()
        DroidCtlRuntimeState.resetScreenshotBootFlag()
        DroidCtlRuntimeState.setAppInForeground(false)
        DroidCtlLogger.setSensitiveAuthToken("")

        val logFile = File(context.cacheDir, "test_droidctl.log").apply { delete() }
        logger = DroidCtlLogger(logFile)
        val executor = McpToolExecutor(
            context = context,
            logger = logger,
            clipForegroundWaitAttempts = 2,
            clipForegroundWaitDelayMs = 10L
        )
        val handler = McpProtocolHandler(executor, logger)
        server = McpHttpServer(
            port = 0,
            protocolHandler = handler,
            logger = logger,
            sseHeartbeatCount = 2,
            sseHeartbeatIntervalMs = 50L
        )
        server.start()
    }

    @After
    fun tearDown() {
        server.stop()
        DroidCtlRuntimeState.updateCurrentConfig(DroidCtlConfig())
        DroidCtlRuntimeState.clearMediaProjectionConsent()
        DroidCtlRuntimeState.resetScreenshotBootFlag()
        DroidCtlRuntimeState.setAppInForeground(false)
        DroidCtlLogger.setSensitiveAuthToken("")
    }

    private fun mcpUrl(): String = "http://127.0.0.1:${server.boundPort}/mcp"

    private fun postMcp(
        body: String,
        hostHeader: String = "127.0.0.1:8767",
        authHeader: String? = null
    ): Pair<Int, String> {
        val builder = Request.Builder()
            .url(mcpUrl())
            .header("Accept", "application/json, text/event-stream")
            .header("Host", hostHeader)
            .post(body.toRequestBody(jsonMediaType))
        if (authHeader != null) {
            builder.header("Authorization", authHeader)
        }
        httpClient.newCall(builder.build()).execute().use { resp ->
            return resp.code to (resp.body?.string() ?: "")
        }
    }

    @Test
    fun initialize_and_notifications_and_ping_follow_mcp_spec() {
        val (initCode, initBody) = postMcp(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{}}}""",
            hostHeader = "127.0.0.1:8767"
        )
        assertEquals(200, initCode)
        val initJson = JSONObject(initBody)
        assertEquals("2.0", initJson.getString("jsonrpc"))
        assertEquals(1, initJson.getInt("id"))
        val result = initJson.getJSONObject("result")
        assertEquals("2025-06-18", result.getString("protocolVersion"))
        assertEquals("droidctl", result.getJSONObject("serverInfo").getString("name"))

        val (notifCode, notifBody) = postMcp("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, notifCode)
        assertTrue(notifBody.isEmpty())

        val (pingCode, pingBody) = postMcp("""{"jsonrpc":"2.0","id":2,"method":"ping"}""")
        assertEquals(200, pingCode)
        assertEquals(0, JSONObject(pingBody).getJSONObject("result").length())
    }

    @Test
    fun get_mcp_returns_sse_keepalive_stream_or_406_and_does_not_block_post() {
        // 1. Without Accept: text/event-stream -> 406 Not Acceptable
        val badReq = Request.Builder()
            .url(mcpUrl())
            .header("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(badReq).execute().use { resp ->
            assertEquals(406, resp.code)
            val body = resp.body?.string() ?: ""
            assertTrue(body.contains("Not Acceptable"))
        }

        // 2. With Accept: text/event-stream -> 200 OK SSE keepalive stream with no JSON-RPC payload
        val sseStarted = CountDownLatch(1)
        val postCodeRef = AtomicReference<Int>(0)

        val sseThread = Thread {
            val sseReq = Request.Builder()
                .url(mcpUrl())
                .header("Accept", "text/event-stream")
                .get()
                .build()
            httpClient.newCall(sseReq).execute().use { resp ->
                assertEquals(200, resp.code)
                assertTrue(resp.header("Content-Type").orEmpty().contains("text/event-stream"))
                assertEquals("no", resp.header("X-Accel-Buffering"))
                sseStarted.countDown()
                val body = resp.body?.string() ?: ""
                assertTrue("Expected : keepalive comment line, got: $body", body.contains(": keepalive\n\n"))
                assertFalse("SSE keepalive stream must not emit JSON-RPC messages", body.contains("\"jsonrpc\""))
            }
        }
        sseThread.start()
        assertTrue(sseStarted.await(3, TimeUnit.SECONDS))

        // 3. Concurrent POST /mcp works while SSE connection is open
        val (postCode, postBody) = postMcp("""{"jsonrpc":"2.0","id":77,"method":"ping"}""")
        postCodeRef.set(postCode)
        assertEquals(200, postCodeRef.get())
        assertTrue(postBody.contains("\"result\""))
        sseThread.join(3_000)
        assertFalse(sseThread.isAlive)
    }

    @Test
    fun bearer_auth_enforced_when_configured_on_both_post_and_get() {
        val secretToken = "test_bearer_token_9876543210abcdef"
        DroidCtlRuntimeState.updateCurrentConfig(DroidCtlConfig(authToken = secretToken))
        DroidCtlLogger.setSensitiveAuthToken(secretToken)

        // Missing header on POST -> 401
        val (noAuthPostCode, _) = postMcp("""{"jsonrpc":"2.0","id":1,"method":"ping"}""")
        assertEquals(401, noAuthPostCode)

        // Wrong token on POST -> 401
        val (wrongPostCode, _) = postMcp(
            """{"jsonrpc":"2.0","id":2,"method":"ping"}""",
            authHeader = "Bearer wrong_token_value"
        )
        assertEquals(401, wrongPostCode)

        // Correct Bearer token on POST -> 200
        val (okPostCode, _) = postMcp(
            """{"jsonrpc":"2.0","id":3,"method":"ping"}""",
            authHeader = "Bearer $secretToken"
        )
        assertEquals(200, okPostCode)

        // Missing header on GET /mcp -> 401
        val unauthGet = Request.Builder()
            .url(mcpUrl())
            .header("Accept", "text/event-stream")
            .get()
            .build()
        httpClient.newCall(unauthGet).execute().use { resp ->
            assertEquals(401, resp.code)
        }

        // Correct Bearer token on GET /mcp -> 200 SSE
        val authGet = Request.Builder()
            .url(mcpUrl())
            .header("Accept", "text/event-stream")
            .header("Authorization", "Bearer $secretToken")
            .get()
            .build()
        httpClient.newCall(authGet).execute().use { resp ->
            assertEquals(200, resp.code)
            assertTrue(resp.body?.string().orEmpty().contains(": keepalive"))
        }

        // Logger redacts configured authToken even outside Authorization header
        val scrubbed = DroidCtlLogger.redactSecrets("token leaked: $secretToken")
        assertFalse(scrubbed.contains(secretToken))
        assertTrue(scrubbed.contains("[REDACTED_AUTH_TOKEN]"))
    }

    @Test
    fun tools_list_returns_all_11_tools_and_sh_exec_declares_sandbox_limits() {
        val (code, body) = postMcp("""{"jsonrpc":"2.0","id":10,"method":"tools/list"}""")
        assertEquals(200, code)
        val tools = JSONObject(body).getJSONObject("result").getJSONArray("tools")
        assertTrue("Expected at least 11 tools", tools.length() >= 11)

        val names = mutableSetOf<String>()
        var shExecDesc = ""
        for (i in 0 until tools.length()) {
            val tool = tools.getJSONObject(i)
            val name = tool.getString("name")
            names.add(name)
            val desc = tool.getString("description")
            assertTrue(desc.isNotBlank())
            if (name == "sh_exec") shExecDesc = desc
            val schema = tool.getJSONObject("inputSchema")
            assertEquals("object", schema.getString("type"))
            assertTrue(schema.has("properties"))
        }

        val required = setOf(
            "env_check", "sh_exec", "fs_list", "fs_read", "fs_write",
            "http_fetch", "clip_get", "clip_set", "app_launch", "notify", "screenshot"
        )
        assertTrue("Missing tools: ${required - names}", names.containsAll(required))
        assertTrue("sh_exec description must mention sandbox uid limits", shExecDesc.contains("沙箱 uid"))
        assertTrue("sh_exec description must mention pm/input/uiautomator", shExecDesc.contains("uiautomator"))
    }

    @Test
    fun tools_call_env_check_declares_capabilities_and_filesystem_roundtrip() {
        // 1. env_check includes process, capabilities, auth_mode, notes
        val (envCode, envBody) = postMcp(
            """{"jsonrpc":"2.0","id":20,"method":"tools/call","params":{"name":"env_check","arguments":{}}}"""
        )
        assertEquals(200, envCode)
        val envRes = JSONObject(envBody).getJSONObject("result")
        assertFalse("env_check returned error: $envBody", envRes.getBoolean("isError"))
        val envData = JSONObject(envRes.getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals(Build.VERSION.SDK_INT, envData.getInt("sdk_int"))
        assertTrue(envData.getInt("pid") >= 0)
        assertEquals("path_token_only", envData.getString("auth_mode"))

        val proc = envData.getJSONObject("process")
        assertEquals(Process.myUid(), proc.getInt("uid"))
        assertEquals(context.packageName, proc.getString("package"))
        assertFalse(proc.getBoolean("is_shell_uid"))
        assertFalse(proc.getBoolean("shizuku_available"))

        val caps = envData.getJSONObject("capabilities")
        assertTrue(caps.getBoolean("shell_echo"))
        assertTrue(caps.getBoolean("read_own_sandbox"))
        assertTrue(caps.getBoolean("app_launch_intent"))
        assertTrue(caps.getBoolean("clipboard_read_fg_only"))
        assertFalse(caps.getBoolean("screenshot_media_projection"))
        assertFalse(caps.getBoolean("pm_install"))
        assertFalse(caps.getBoolean("input_tap"))
        assertFalse(caps.getBoolean("uiautomator_dump"))
        assertFalse(caps.getBoolean("termux_pkg_pip"))
        assertTrue(envData.getJSONArray("notes").length() >= 2)

        // 2. fs_write -> fs_read -> fs_list in app-private dir
        val (wCode, wBody) = postMcp(
            """{"jsonrpc":"2.0","id":21,"method":"tools/call","params":{"name":"fs_write","arguments":{"path":"unit_test.txt","content":"hello-mcp","append":false}}}"""
        )
        assertEquals(200, wCode)
        assertFalse(JSONObject(wBody).getJSONObject("result").getBoolean("isError"))

        val (rCode, rBody) = postMcp(
            """{"jsonrpc":"2.0","id":22,"method":"tools/call","params":{"name":"fs_read","arguments":{"path":"unit_test.txt","max_bytes":1024}}}"""
        )
        assertEquals(200, rCode)
        val readText = JSONObject(rBody).getJSONObject("result")
            .getJSONArray("content").getJSONObject(0).getString("text")
        assertEquals("hello-mcp", JSONObject(readText).getString("content"))

        val (lCode, lBody) = postMcp(
            """{"jsonrpc":"2.0","id":23,"method":"tools/call","params":{"name":"fs_list","arguments":{"path":"."}}}"""
        )
        assertEquals(200, lCode)
        val listText = JSONObject(lBody).getJSONObject("result")
            .getJSONArray("content").getJSONObject(0).getString("text")
        assertTrue(listText.contains("unit_test.txt"))
    }

    @Test
    fun clip_get_background_and_screenshot_unauthorized_return_structured_json_errors() {
        // 1. Background clipboard attempts auto-recovery and returns structured JSON error
        DroidCtlRuntimeState.setAppInForeground(false)
        val (clipCode, clipBody) = postMcp(
            """{"jsonrpc":"2.0","id":30,"method":"tools/call","params":{"name":"clip_get","arguments":{}}}"""
        )
        assertEquals(200, clipCode)
        val clipRes = JSONObject(clipBody).getJSONObject("result")
        assertTrue(clipRes.getBoolean("isError"))
        val clipJson = JSONObject(clipRes.getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("clipboard_needs_foreground", clipJson.getString("error"))
        assertTrue(clipJson.getBoolean("auto_tried"))
        assertTrue(clipJson.getString("hint").isNotBlank())

        // 2. Unauthorized screenshot returns structured JSON with since_boot=true & auto_resolvable=false
        val (shotCode, shotBody) = postMcp(
            """{"jsonrpc":"2.0","id":31,"method":"tools/call","params":{"name":"screenshot","arguments":{}}}"""
        )
        assertEquals(200, shotCode)
        val shotRes = JSONObject(shotBody).getJSONObject("result")
        assertTrue(shotRes.getBoolean("isError"))
        val shotJson = JSONObject(shotRes.getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals("media_projection_not_authorized", shotJson.getString("error"))
        assertFalse(shotJson.getBoolean("auto_resolvable"))
        assertTrue(shotJson.getBoolean("since_boot"))
        assertTrue(shotJson.getString("hint").contains("屏幕截图授权"))
    }

    @Test
    fun config_export_never_leaks_private_key_and_import_validates_port_range() {
        val generated = SshKeyGenerator.generate(SshKeyType.ECDSA_256)
        assertTrue(generated.privateKeyPem.contains("PRIVATE KEY"))
        assertTrue(generated.publicKeyOpenSsh.startsWith("ecdsa-sha2-nistp256 "))
        assertTrue(generated.sha256Fingerprint.startsWith("SHA256:"))

        val reimported = SshKeyGenerator.inspectPrivateKey(generated.privateKeyPem)
        assertEquals(generated.sha256Fingerprint, reimported.sha256Fingerprint)

        val xorCipher = object : KeyCipher {
            override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
            override fun decrypt(payload: ByteArray): ByteArray = payload.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
        val encFile = File(context.cacheDir, "test_config.enc").apply { delete() }
        val store = SecureConfigStore(encFile, xorCipher)
        val original = DroidCtlConfig(
            relayHost = "203.0.113.13",
            relayPort = 22,
            relayUser = "root",
            remoteBindPort = 18766,
            localMcpPort = 8767,
            publicMcpUrl = "https://mcp.example.com/phone-SECRETTOKEN123/mcp",
            authToken = "bearer_export_token_abc123",
            sshPrivateKeyPem = generated.privateKeyPem,
            sshPublicKeyOpenSsh = generated.publicKeyOpenSsh,
            sshKeyFingerprint = generated.sha256Fingerprint,
            hasCompletedOnboarding = true
        )
        store.save(original)
        val rawOnDisk = String(encFile.readBytes(), StandardCharsets.UTF_8)
        assertFalse("Private key must never appear in plaintext on disk", rawOnDisk.contains("PRIVATE KEY"))
        assertEquals(original, store.reload())

        // Export JSON must NEVER contain sshPrivateKeyPem
        val exportJson = original.toExportJson()
        val exportStr = exportJson.toString()
        assertFalse(exportJson.has("sshPrivateKeyPem"))
        assertFalse(exportStr.contains("PRIVATE KEY"))
        assertEquals(18766, exportJson.getInt("remoteBindPort"))
        assertEquals("bearer_export_token_abc123", exportJson.getString("authToken"))

        // Importing onto a fresh device restores fields and leaves sshPrivateKeyPem blank
        val imported = DroidCtlConfig.importFromJson(DroidCtlConfig(), exportStr)
        assertEquals("203.0.113.13", imported.relayHost)
        assertEquals(18766, imported.remoteBindPort)
        assertEquals("bearer_export_token_abc123", imported.authToken)
        assertEquals("", imported.sshPrivateKeyPem)
        assertEquals(generated.publicKeyOpenSsh, imported.sshPublicKeyOpenSsh)

        // Out-of-range remoteBindPort must be rejected
        try {
            DroidCtlConfig.importFromJson(DroidCtlConfig(), """{"relayHost":"203.0.113.13","remoteBindPort":18800}""")
            fail("Expected IllegalArgumentException for remoteBindPort=18800")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("18765-18799"))
        }

        // Log secret redaction
        val dirtyLog = "URL https://mcp.example.com/phone-SUPERSECRET99/mcp key ${generated.privateKeyPem}"
        val scrubbed = DroidCtlLogger.redactSecrets(dirtyLog)
        assertFalse(scrubbed.contains("SUPERSECRET99"))
        assertFalse(scrubbed.contains("BEGIN"))
        assertTrue(scrubbed.contains("/phone-[REDACTED]"))
        assertTrue(scrubbed.contains("[REDACTED_PRIVATE_KEY]"))
    }
}
