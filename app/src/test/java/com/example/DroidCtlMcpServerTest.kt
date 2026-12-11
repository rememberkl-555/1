package com.example

import android.content.Context
import android.os.Build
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.StandardCharsets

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
        val logFile = File(context.cacheDir, "test_droidctl.log").apply { delete() }
        logger = DroidCtlLogger(logFile)
        val executor = McpToolExecutor(context, logger)
        val handler = McpProtocolHandler(executor, logger)
        // Bind to ephemeral free port on 127.0.0.1 for reliable parallel test execution
        server = McpHttpServer(0, handler, logger)
        server.start()
    }

    @After
    fun tearDown() {
        server.stop()
        DroidCtlRuntimeState.clearMediaProjectionConsent()
        DroidCtlRuntimeState.setAppInForeground(false)
    }

    private fun mcpUrl(): String = "http://127.0.0.1:${server.boundPort}/mcp"

    private fun postMcp(body: String, hostHeader: String = "127.0.0.1:8767"): Pair<Int, String> {
        val req = Request.Builder()
            .url(mcpUrl())
            .header("Accept", "application/json, text/event-stream")
            .header("Host", hostHeader)
            .post(body.toRequestBody(jsonMediaType))
            .build()
        httpClient.newCall(req).execute().use { resp ->
            return resp.code to (resp.body?.string() ?: "")
        }
    }

    @Test
    fun initialize_and_notifications_and_ping_follow_mcp_spec() {
        // initialize with rewritten nginx Host: 127.0.0.1:8767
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

        // notifications/initialized returns 202 with empty body
        val (notifCode, notifBody) = postMcp("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, notifCode)
        assertTrue(notifBody.isEmpty())

        // ping returns empty result object
        val (pingCode, pingBody) = postMcp("""{"jsonrpc":"2.0","id":2,"method":"ping"}""")
        assertEquals(200, pingCode)
        assertEquals(0, JSONObject(pingBody).getJSONObject("result").length())
    }

    @Test
    fun get_mcp_returns_405_json_rpc_error_not_html() {
        val req = Request.Builder().url(mcpUrl()).get().build()
        httpClient.newCall(req).execute().use { resp ->
            assertEquals(405, resp.code)
            val body = resp.body?.string() ?: ""
            assertFalse(body.contains("<html", ignoreCase = true))
            val json = JSONObject(body)
            assertTrue(json.has("error"))
            assertEquals(-32600, json.getJSONObject("error").getInt("code"))
        }
    }

    @Test
    fun tools_list_returns_all_11_tools_with_valid_schemas() {
        val (code, body) = postMcp("""{"jsonrpc":"2.0","id":10,"method":"tools/list"}""")
        assertEquals(200, code)
        val tools = JSONObject(body).getJSONObject("result").getJSONArray("tools")
        assertTrue("Expected at least 11 tools", tools.length() >= 11)

        val names = mutableSetOf<String>()
        for (i in 0 until tools.length()) {
            val tool = tools.getJSONObject(i)
            names.add(tool.getString("name"))
            assertTrue(tool.getString("description").isNotBlank())
            val schema = tool.getJSONObject("inputSchema")
            assertEquals("object", schema.getString("type"))
            assertTrue(schema.has("properties"))
        }

        val required = setOf(
            "env_check", "sh_exec", "fs_list", "fs_read", "fs_write",
            "http_fetch", "clip_get", "clip_set", "app_launch", "notify", "screenshot"
        )
        assertTrue("Missing tools: ${required - names}", names.containsAll(required))
    }

    @Test
    fun tools_call_env_check_and_filesystem_roundtrip() {
        // 1. env_check
        val (envCode, envBody) = postMcp(
            """{"jsonrpc":"2.0","id":20,"method":"tools/call","params":{"name":"env_check","arguments":{}}}"""
        )
        assertEquals(200, envCode)
        val envRes = JSONObject(envBody).getJSONObject("result")
        assertFalse("env_check returned error: $envBody", envRes.getBoolean("isError"))
        val envData = JSONObject(envRes.getJSONArray("content").getJSONObject(0).getString("text"))
        assertEquals(Build.VERSION.SDK_INT, envData.getInt("sdk_int"))
        assertTrue(envData.getInt("pid") >= 0)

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
    fun clip_get_background_and_screenshot_unauthorized_return_explicit_errors() {
        // Background clipboard guard (§8.4)
        DroidCtlRuntimeState.setAppInForeground(false)
        val (clipCode, clipBody) = postMcp(
            """{"jsonrpc":"2.0","id":30,"method":"tools/call","params":{"name":"clip_get","arguments":{}}}"""
        )
        assertEquals(200, clipCode)
        val clipRes = JSONObject(clipBody).getJSONObject("result")
        assertTrue(clipRes.getBoolean("isError"))
        val clipMsg = clipRes.getJSONArray("content").getJSONObject(0).getString("text")
        assertTrue(clipMsg.contains("foreground", ignoreCase = true))

        // Unauthorized screenshot guidance (§4.2)
        val (shotCode, shotBody) = postMcp(
            """{"jsonrpc":"2.0","id":31,"method":"tools/call","params":{"name":"screenshot","arguments":{}}}"""
        )
        assertEquals(200, shotCode)
        val shotRes = JSONObject(shotBody).getJSONObject("result")
        assertTrue(shotRes.getBoolean("isError"))
        val shotMsg = shotRes.getJSONArray("content").getJSONObject(0).getString("text")
        assertTrue(shotMsg.contains("MediaProjection", ignoreCase = true))
    }

    @Test
    fun encrypted_config_store_and_ssh_keygen_and_log_redaction() {
        // 1. On-device ECDSA-256 keypair generation & re-inspection
        val generated = SshKeyGenerator.generate(SshKeyType.ECDSA_256)
        assertTrue(generated.privateKeyPem.contains("PRIVATE KEY"))
        assertTrue(generated.publicKeyOpenSsh.startsWith("ecdsa-sha2-nistp256 "))
        assertTrue(generated.sha256Fingerprint.startsWith("SHA256:"))

        val reimported = SshKeyGenerator.inspectPrivateKey(generated.privateKeyPem)
        assertEquals(generated.sha256Fingerprint, reimported.sha256Fingerprint)

        // 2. Encrypted config store never writes plaintext private key to disk
        val xorCipher = object : KeyCipher {
            override fun encrypt(plaintext: ByteArray): ByteArray = plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
            override fun decrypt(payload: ByteArray): ByteArray = payload.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
        val encFile = File(context.cacheDir, "test_config.enc").apply { delete() }
        val store = SecureConfigStore(encFile, xorCipher)
        val original = DroidCtlConfig(
            relayHost = "198.51.100.10",
            relayPort = 22,
            relayUser = "root",
            remoteBindPort = 18765,
            localMcpPort = 8767,
            publicMcpUrl = "https://mcp.example.com/phone-SECRETTOKEN123/mcp",
            sshPrivateKeyPem = generated.privateKeyPem,
            sshPublicKeyOpenSsh = generated.publicKeyOpenSsh,
            sshKeyFingerprint = generated.sha256Fingerprint,
            hasCompletedOnboarding = true
        )
        store.save(original)
        val rawOnDisk = String(encFile.readBytes(), StandardCharsets.UTF_8)
        assertFalse("Private key must never appear in plaintext on disk", rawOnDisk.contains("PRIVATE KEY"))
        assertEquals(original, store.reload())

        // 3. Log secret redaction (§10)
        val dirtyLog = "URL https://mcp.example.com/phone-SUPERSECRET99/mcp key ${generated.privateKeyPem}"
        val scrubbed = DroidCtlLogger.redactSecrets(dirtyLog)
        assertFalse(scrubbed.contains("SUPERSECRET99"))
        assertFalse(scrubbed.contains("BEGIN"))
        assertTrue(scrubbed.contains("/phone-[REDACTED]"))
        assertTrue(scrubbed.contains("[REDACTED_PRIVATE_KEY]"))
    }
}
