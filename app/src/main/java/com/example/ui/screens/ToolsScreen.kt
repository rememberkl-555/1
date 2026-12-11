package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.mcp.McpToolDefinitions
import com.example.mcp.McpToolSpec
import com.example.ui.ToolRunState
import com.example.ui.theme.DroidCtlThemeTokens
import com.example.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsScreen(
    toolRunState: ToolRunState,
    onInvokeTool: (String, String) -> Unit,
    onResetToolRun: () -> Unit
) {
    val allTools = remember { McpToolDefinitions.allTools() }
    val categories = remember { listOf("全部", "系统", "文件系统", "网络", "设备") }
    var selectedCategory by remember { mutableStateOf("全部") }
    var activeTool by remember { mutableStateOf<McpToolSpec?>(null) }
    var argsText by remember { mutableStateOf("{}") }

    val filteredTools = remember(selectedCategory) {
        if (selectedCategory == "全部") allTools else allTools.filter { it.category == selectedCategory }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Build,
                    contentDescription = "MCP 工具列表",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "MCP 工具目录（共 ${allTools.size} 项）",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Text(
                text = "通过 Streamable HTTP POST /mcp 暴露，点击任意工具可直接在线调试",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEachIndexed { idx, cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) },
                        modifier = Modifier.testTag("tools_filter_$idx")
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(filteredTools, key = { it.name }) { spec ->
                ToolCard(
                    spec = spec,
                    onTestClick = {
                        onResetToolRun()
                        argsText = spec.sampleArgumentsJson
                        activeTool = spec
                    }
                )
            }
        }
    }

    activeTool?.let { spec ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeTool = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            ToolTestSheetContent(
                spec = spec,
                argsText = argsText,
                onArgsChange = { argsText = it },
                toolRunState = toolRunState,
                onRun = { onInvokeTool(spec.name, argsText) }
            )
        }
    }
}

@Composable
private fun ToolCard(
    spec: McpToolSpec,
    onTestClick: () -> Unit
) {
    val ext = DroidCtlThemeTokens.extended
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ext.subtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tool_card_${spec.name}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = spec.name,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = spec.category,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                FilledTonalButton(
                    onClick = onTestClick,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(40.dp)
                        .testTag("tool_test_btn_${spec.name}")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = "调试 ${spec.name}", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("调试")
                }
            }
            Text(
                text = spec.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "权限要求：${spec.requiredPermissionNote}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ToolTestSheetContent(
    spec: McpToolSpec,
    argsText: String,
    onArgsChange: (String) -> Unit,
    toolRunState: ToolRunState,
    onRun: () -> Unit
) {
    val ext = DroidCtlThemeTokens.extended
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "调用工具 · ${spec.name}",
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = spec.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = argsText,
            onValueChange = onArgsChange,
            label = { Text("JSON 入参") },
            minLines = 3,
            maxLines = 6,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tool_sheet_args_input")
        )
        Button(
            onClick = onRun,
            enabled = toolRunState !is ToolRunState.Running,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("tool_sheet_run_button")
        ) {
            if (toolRunState is ToolRunState.Running) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("正在请求 POST /mcp...")
            } else {
                Icon(Icons.Filled.PlayArrow, contentDescription = "执行工具", modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("通过 POST /mcp 执行")
            }
        }

        when (toolRunState) {
            is ToolRunState.Completed -> {
                val badgeColor = if (toolRunState.isError) MaterialTheme.colorScheme.error else ext.liveGreen
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = ext.terminalSurface,
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "HTTP ${toolRunState.httpStatus} · 耗时 ${toolRunState.durationMs}ms · ${if (toolRunState.isError) "返回错误" else "执行成功"}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor
                        )
                        Text(
                            text = toolRunState.responseJson.take(4000),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = ext.terminalText
                        )
                    }
                }
            }

            is ToolRunState.Failed -> {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = toolRunState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            else -> Unit
        }
    }
}
