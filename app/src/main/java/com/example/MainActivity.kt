package com.example

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.DroidCtlConfig
import com.example.service.DroidCtlRuntimeState
import com.example.service.DroidCtlService
import com.example.service.ServerPhase
import com.example.ui.DroidCtlViewModel
import com.example.ui.screens.ConfigScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.StatusScreen
import com.example.ui.screens.ToolsScreen
import com.example.ui.theme.DroidCtlTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class DroidCtlTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    STATUS("status", "状态", Icons.Filled.MonitorHeart, Icons.Outlined.MonitorHeart),
    TOOLS("tools", "工具", Icons.Filled.Build, Icons.Outlined.Build),
    LOGS("logs", "日志", Icons.Filled.Terminal, Icons.Outlined.Terminal),
    CONFIG("config", "配置", Icons.Filled.Settings, Icons.Outlined.Settings)
}

class MainActivity : ComponentActivity() {
    private val pendingNavTarget = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNavIntent(intent)
        enableEdgeToEdge()
        setContent {
            DroidCtlTheme(darkTheme = true) {
                DroidCtlAppRoot(
                    pendingNavTarget = pendingNavTarget,
                    onConsumeNavTarget = { pendingNavTarget.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavIntent(intent)
    }

    private fun handleNavIntent(intent: Intent?) {
        val target = intent?.getStringExtra("goto")
        if (!target.isNullOrBlank()) {
            pendingNavTarget.value = target
        }
    }

    override fun onResume() {
        super.onResume()
        DroidCtlRuntimeState.setAppInForeground(true)
    }

    override fun onPause() {
        super.onPause()
        DroidCtlRuntimeState.setAppInForeground(false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DroidCtlAppRoot(
    pendingNavTarget: MutableStateFlow<String?>,
    onConsumeNavTarget: () -> Unit,
    viewModel: DroidCtlViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val runtime by viewModel.runtime.collectAsStateWithLifecycle()
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val selfTestState by viewModel.selfTestState.collectAsStateWithLifecycle()
    val toolRunState by viewModel.toolRunState.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val navTarget by pendingNavTarget.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by rememberSaveable { mutableStateOf(DroidCtlTab.STATUS) }
    var pendingExportConfig by remember { mutableStateOf<DroidCtlConfig?>(null) }
    var showImportKeyNotice by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(navTarget) {
        when (navTarget) {
            "status" -> {
                currentTab = DroidCtlTab.STATUS
                onConsumeNavTarget()
            }
            "tools" -> {
                currentTab = DroidCtlTab.TOOLS
                onConsumeNavTarget()
            }
            "logs" -> {
                currentTab = DroidCtlTab.LOGS
                onConsumeNavTarget()
            }
            "config" -> {
                currentTab = DroidCtlTab.CONFIG
                onConsumeNavTarget()
            }
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshPermissions()
    }

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissions()
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            DroidCtlRuntimeState.setMediaProjectionConsent(result.resultCode, result.data!!)
            DroidCtlService.cancelScreenshotConsentNotification(context)
            if (runtime.serverPhase == ServerPhase.RUNNING) {
                DroidCtlService.refreshProjectionForegroundType(context)
            }
        }
        viewModel.refreshPermissions()
    }

    val exportDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val cfg = pendingExportConfig
        pendingExportConfig = null
        if (uri != null && cfg != null) {
            val result = runCatching {
                val jsonText = viewModel.exportConfigJson(cfg)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(jsonText.toByteArray(StandardCharsets.UTF_8))
                } ?: error("无法打开写入流")
            }
            uiScope.launch {
                if (result.isSuccess) {
                    snackbarHostState.showSnackbar("配置已导出（不含 SSH 私钥）。")
                } else {
                    snackbarHostState.showSnackbar("导出失败：${result.exceptionOrNull()?.message}")
                }
            }
        }
    }

    val importDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val readResult = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    input.readBytes().toString(StandardCharsets.UTF_8)
                } ?: error("无法读取所选文件")
            }
            readResult.fold(
                onSuccess = { raw ->
                    viewModel.importConfigJson(
                        rawJson = raw,
                        onSuccess = {
                            showImportKeyNotice = true
                        },
                        onError = { err ->
                            uiScope.launch { snackbarHostState.showSnackbar(err) }
                        }
                    )
                },
                onFailure = { err ->
                    uiScope.launch { snackbarHostState.showSnackbar("读取文件失败：${err.message}") }
                }
            )
        }
    }

    if (showImportKeyNotice) {
        AlertDialog(
            onDismissRequest = { showImportKeyNotice = false },
            title = { Text("配置已导入") },
            text = {
                Text("私钥不在导出文件里，导入后需要重新生成密钥并把新公钥添加到中转机的 authorized_keys。")
            },
            confirmButton = {
                Button(onClick = { showImportKeyNotice = false }) {
                    Text("我知道了")
                }
            }
        )
    }

    // 首次启动引导页
    if (!config.hasCompletedOnboarding) {
        OnboardingScreen(
            initialConfig = config,
            onGenerateKey = viewModel::generateKeyPair,
            onImportPrivateKey = viewModel::importPrivateKey,
            onCompleteSetup = { saved ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.notificationsGranted) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                viewModel.saveConfig(saved, restartIfRunning = true)
            }
        )
        return
    }

    if (currentTab != DroidCtlTab.STATUS) {
        BackHandler { currentTab = DroidCtlTab.STATUS }
    }

    val requestNotifications: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.refreshPermissions()
        }
    }

    val openAllFilesSettings: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            runCatching { settingsLauncher.launch(intent) }.onFailure {
                settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        }
    }

    @SuppressLint("BatteryLife")
    val requestBatteryWhitelist: () -> Unit = {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        runCatching { settingsLauncher.launch(intent) }.onFailure {
            settingsLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    val requestScreenCapture: () -> Unit = {
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mpm != null) {
            mediaProjectionLauncher.launch(mpm.createScreenCaptureIntent())
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = "DroidCtl · ${currentTab.label}",
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        DroidCtlTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        DroidCtlTab.entries.forEach { tab ->
                            val selected = tab == currentTab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_rail_${tab.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    ) {
                        when (currentTab) {
                            DroidCtlTab.STATUS -> StatusScreen(
                                config = config,
                                runtime = runtime,
                                permissions = permissions,
                                recentLogs = logs.takeLast(50),
                                selfTestState = selfTestState,
                                onStartService = viewModel::startService,
                                onRestartService = viewModel::restartService,
                                onStopService = viewModel::stopService,
                                onRunSelfTest = viewModel::runLocalSelfTest,
                                onRequestNotifications = requestNotifications,
                                onOpenAllFilesSettings = openAllFilesSettings,
                                onRequestBatteryWhitelist = requestBatteryWhitelist,
                                onRequestScreenCapture = requestScreenCapture,
                                onOpenFullLogs = { currentTab = DroidCtlTab.LOGS },
                                onOpenConfig = { currentTab = DroidCtlTab.CONFIG }
                            )

                            DroidCtlTab.TOOLS -> ToolsScreen(
                                toolRunState = toolRunState,
                                onInvokeTool = viewModel::invokeTool,
                                onResetToolRun = viewModel::resetToolRunState
                            )

                            DroidCtlTab.LOGS -> LogsScreen(
                                logs = logs,
                                logFilePath = viewModel.logFilePath(),
                                onClearLogs = viewModel::clearLogs
                            )

                            DroidCtlTab.CONFIG -> ConfigScreen(
                                config = config,
                                onSaveConfig = { viewModel.saveConfig(it, restartIfRunning = true) },
                                onGenerateKey = viewModel::generateKeyPair,
                                onImportPrivateKey = viewModel::importPrivateKey,
                                onRequestExportConfig = { draft ->
                                    pendingExportConfig = draft
                                    val dateStr = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
                                    exportDocumentLauncher.launch("droidctl-config-$dateStr.json")
                                },
                                onRequestImportConfig = {
                                    importDocumentLauncher.launch(arrayOf("application/json", "text/plain"))
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
