package dev.archdroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private data class TerminalTab(val id: Int, val title: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContent { ArchDroidApp() }
    }
}

private fun createArchSession(context: android.content.Context, useArch: Boolean): ShellSession {
    val command = if (useArch) ProotInstaller.command(context) else listOf("/system/bin/sh")
    val env = if (useArch) ProotInstaller.environment(context) else mapOf(
        "HOME" to context.filesDir.absolutePath,
        "TERM" to "xterm-256color",
        "PATH" to "/system/bin:/system/xbin"
    )
    return ShellSession(context.filesDir.absolutePath, command, env)
}

@Composable
private fun ArchDroidApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tabs by remember { mutableStateOf(listOf(TerminalTab(1, "Session 1"))) }
    var selected by remember { mutableIntStateOf(1) }
    var nextId by remember { mutableIntStateOf(2) }
    var fontSize by remember { mutableFloatStateOf(14f) }
    var command by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var installRunning by remember { mutableStateOf(false) }
    var installMessage by remember { mutableStateOf("") }
    var installProgress by remember { mutableIntStateOf(0) }
    var rootfsInstalled by remember { mutableStateOf(RootfsInstaller.isInstalled(context)) }
    var prootInstalled by remember { mutableStateOf(ProotInstaller.isInstalled(context)) }
    val sessions = remember { mutableStateMapOf<Int, ShellSession>() }
    val session = sessions[selected]
    val fallbackOutput = remember { MutableStateFlow("Starting shell…\\n") }
    val outputFlow = session?.output ?: fallbackOutput.asStateFlow()
    val output by outputFlow.collectAsState()

    LaunchedEffect(Unit) {
        sessions[1] = createArchSession(context, rootfsInstalled && prootInstalled)
    }
    DisposableEffect(Unit) {
        onDispose { sessions.values.forEach { it.close() }; sessions.clear() }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(Modifier.fillMaxSize().background(Color(0xFF101318)).imePadding()) {
            Row(Modifier.fillMaxWidth().background(Color(0xFF1B2028)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    tabs.forEach { tab ->
                        TextButton(onClick = { selected = tab.id },
                            colors = ButtonDefaults.textButtonColors(contentColor = if (selected == tab.id) Color(0xFF8CC8FF) else Color.LightGray)) {
                            Text(tab.title)
                        }
                    }
                }
                IconButton(onClick = {
                    val id = nextId++
                    tabs = tabs + TerminalTab(id, "Session $id")
                    sessions[id] = createArchSession(context, rootfsInstalled && prootInstalled)
                    selected = id
                }) { Text("+", fontSize = 22.sp) }
                IconButton(onClick = { showSettings = true }) { Text("⚙", fontSize = 19.sp) }
            }

            if (!rootfsInstalled) {
                Column(Modifier.fillMaxWidth().background(Color(0xFF252D38)).padding(12.dp)) {
                    Text("Arch Linux ARM rootfs is bundled in this APK.", color = Color.White)
                    Text("Install it into private app storage before using the Linux environment.", color = Color.LightGray, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    Button(enabled = !installRunning, onClick = {
                        installRunning = true
                        installMessage = "Preparing extraction…"
                        scope.launch {
                            val result = RootfsInstaller.install(context) { message, percent ->
                                installMessage = message
                                installProgress = percent
                            }
                            rootfsInstalled = result.installed
                            if (result.installed) {
                                installMessage = "Installing PRoot runtime…"
                                val runtime = ProotInstaller.install(context)
                                prootInstalled = runtime.installed
                                installMessage = if (runtime.installed) "Arch Linux ARM is ready" else runtime.message
                            } else {
                                installMessage = result.message
                            }
                            sessions.remove(selected)?.close()
                            sessions[selected] = createArchSession(context, rootfsInstalled && prootInstalled)
                            installRunning = false
                        }
                    }) { Text(if (installRunning) "Installing…" else "Install Arch rootfs") }
                    if (installRunning) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (installMessage.isNotBlank()) Text(installMessage, color = Color(0xFFB9C7D8), fontSize = 12.sp)
                }
            } else {
                Text(if (prootInstalled) "Arch Linux ARM · PRoot runtime" else "Arch rootfs installed · PRoot runtime missing",
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF202832)).padding(horizontal = 12.dp, vertical = 5.dp),
                    color = if (prootInstalled) Color(0xFF8FD6A5) else Color(0xFFFFD27A), fontSize = 11.sp)
                if (!prootInstalled) {
                    Button(onClick = {
                        installRunning = true
                        scope.launch {
                            val result = ProotInstaller.install(context)
                            prootInstalled = result.installed
                            installMessage = result.message
                            sessions.remove(selected)?.close()
                            sessions[selected] = createArchSession(context, rootfsInstalled && prootInstalled)
                            installRunning = false
                        }
                    }, enabled = !installRunning, modifier = Modifier.padding(horizontal = 12.dp)) {
                        Text("Install PRoot runtime")
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()
                .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> fontSize = (fontSize * zoom).coerceIn(6f, 72f) } }
                .padding(12.dp)) {
                Text(AnsiParser.parse(output), fontSize = fontSize.sp, lineHeight = (fontSize * 1.35f).sp, modifier = Modifier.verticalScroll(rememberScrollState()))
            }

            Row(Modifier.fillMaxWidth().background(Color(0xFF202832)).padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("ESC", "TAB", "CTRL-C", "↑", "↓", "←", "→").forEach { key ->
                    TextButton(onClick = {
                        when (key) {
                            "ESC" -> session?.sendControl("\u001B")
                            "TAB" -> session?.sendControl("\t")
                            "CTRL-C" -> session?.interrupt()
                            "↑" -> session?.sendControl("\u001B[A")
                            "↓" -> session?.sendControl("\u001B[B")
                            "←" -> session?.sendControl("\u001B[D")
                            "→" -> session?.sendControl("\u001B[C")
                        }
                    }, contentPadding = PaddingValues(horizontal = 5.dp, vertical = 0.dp)) {
                        Text(key, color = Color(0xFFB9C7D8), fontSize = 11.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(Color(0xFF171C23)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(value = command, onValueChange = { command = it }, modifier = Modifier.weight(1f).padding(10.dp),
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                    decorationBox = { inner -> Box { if (command.isEmpty()) Text("Enter command", color = Color.Gray); inner() } })
                Button(onClick = {
                    session?.execute(command)
                    command = ""
                }, enabled = command.isNotBlank()) { Text("Run") }
            }
            Row(Modifier.fillMaxWidth().background(Color(0xFF171C23)), horizontalArrangement = Arrangement.End) {
                TextButton(enabled = tabs.size > 1, onClick = {
                    sessions.remove(selected)?.close()
                    tabs = tabs.filterNot { it.id == selected }
                    selected = tabs.first().id
                }) { Text("Close tab", color = Color(0xFFFF9A9A)) }
            }
        }

        if (showSettings) {
            AlertDialog(onDismissRequest = { showSettings = false }, title = { Text("Terminal appearance") },
                text = { Column { Text("Font size: ${fontSize.toInt()} sp"); Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 6f..72f) } },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } })
        }
    }
}
