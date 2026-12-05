package dev.archdroid

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import com.termux.terminal.TerminalSession
import com.termux.view.TerminalView
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout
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
    val command = if (useArch) ProotInstaller.command(context) else listOf("/system/bin/false")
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
    val preferences = remember { context.getSharedPreferences("archdroid-ui", android.content.Context.MODE_PRIVATE) }
    var backgroundUri by remember { mutableStateOf(preferences.getString("background_uri", null)?.let(Uri::parse)) }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            backgroundUri = uri
            preferences.edit().putString("background_uri", uri.toString()).apply()
        }
    }
    val gifImageLoader = remember(context) {
        ImageLoader.Builder(context).components { add(GifDecoder.Factory()) }.build()
    }
    val isVideoBackground = remember(backgroundUri) {
        backgroundUri?.let { context.contentResolver.getType(it)?.startsWith("video/") == true } == true
    }
    val backgroundPlayer = remember(backgroundUri, isVideoBackground) {
        if (backgroundUri != null && isVideoBackground) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(backgroundUri!!))
                repeatMode = Player.REPEAT_MODE_ONE
                volume = 0f
                prepare()
                playWhenReady = true
            }
        } else null
    }
    DisposableEffect(backgroundPlayer) {
        onDispose { backgroundPlayer?.release() }
    }
    var installing by remember { mutableStateOf(false) }
    var rootfsInstalled by remember { mutableStateOf(RootfsInstaller.isInstalled(context)) }
    var prootInstalled by remember { mutableStateOf(ProotInstaller.isInstalled(context)) }
    val sessions = remember { mutableStateMapOf<Int, ShellSession>() }
    val ptySessions = remember { mutableStateMapOf<Int, TerminalSession>() }
    val ptyClients = remember { mutableStateMapOf<Int, ArchTerminalClient>() }
    val session = sessions[selected]
    val fallbackOutput = remember { MutableStateFlow("[INFO] Starting ArchDroid…\n") }
    val outputFlow = session?.output ?: fallbackOutput.asStateFlow()
    val output by outputFlow.collectAsState()
    val terminalScroll = rememberScrollState()

    fun terminalLog(line: String) {
        sessions.values.forEach { it.appendSystemMessage(line) }
        if (sessions.isEmpty()) fallbackOutput.value += line.trimEnd() + "\n"
    }

    fun runCommand() {
        val line = command
        if (line.isNotBlank()) {
            val pty = ptySessions[selected]
            if (pty != null && pty.isRunning()) (line + "\n").toByteArray(Charsets.UTF_8).let { pty.write(it, 0, it.size) } else session?.execute(line)
            command = ""
        }
    }

    LaunchedEffect(Unit) {
        sessions[1] = createArchSession(context, rootfsInstalled && prootInstalled)
        if (!rootfsInstalled || !prootInstalled) {
            installing = true
            terminalLog("[INFO] First-run environment setup started")
            if (!rootfsInstalled) {
                val result = RootfsInstaller.install(context) { message, _ -> scope.launch { terminalLog(message) } }
                rootfsInstalled = result.installed
                if (!result.installed) terminalLog("[ERROR] Rootfs setup stopped: ${result.message}")
            }
            if (rootfsInstalled && !prootInstalled) {
                terminalLog("[INFO] Installing PRoot runtime")
                val result = ProotInstaller.install(context)
                prootInstalled = result.installed
                terminalLog(if (result.installed) "[INFO] PRoot runtime installed" else "[ERROR] PRoot setup failed: ${result.message}")
            }
            if (rootfsInstalled && prootInstalled) {
                sessions.values.forEach { it.close() }
                sessions.keys.toList().forEach { id -> sessions[id] = createArchSession(context, true) }
                terminalLog("[INFO] Arch Linux ARM is ready")
                tabs.forEach { tab ->
                    if (ptySessions[tab.id] == null) {
                        val client = ArchTerminalClient()
                        val argv = ProotInstaller.command(context)
                        val env = ProotInstaller.environment(context).map { (k, v) -> "$k=$v" }.toTypedArray()
                        ptyClients[tab.id] = client
                        ptySessions[tab.id] = TerminalSession(argv.first(), context.filesDir.absolutePath, argv.drop(1).toTypedArray(), env, 2000, client)
                    }
                }
            } else {
                terminalLog("[ERROR] Linux environment is not ready; inspect Logcat tag ArchDroid.Rootfs")
            }
            installing = false
        } else {
            terminalLog("[INFO] Arch Linux ARM environment detected")
        }
    }

    LaunchedEffect(rootfsInstalled, prootInstalled, selected) {
        if (rootfsInstalled && prootInstalled && ptySessions[selected] == null) {
            val client = ArchTerminalClient()
            val argv = ProotInstaller.command(context)
            val env = ProotInstaller.environment(context).map { (k, v) -> "$k=$v" }.toTypedArray()
            ptyClients[selected] = client
            ptySessions[selected] = TerminalSession(
                argv.first(),
                context.filesDir.absolutePath,
                argv.drop(1).toTypedArray(),
                env,
                2000,
                client
            )
        }
    }

    LaunchedEffect(output) {
        terminalScroll.animateScrollTo(terminalScroll.maxValue)
    }

    DisposableEffect(Unit) {
        onDispose { sessions.values.forEach { it.close() }; sessions.clear(); ptySessions.values.forEach { it.finishIfRunning() }; ptySessions.clear(); ptyClients.clear() }
    }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).imePadding()
        ) {
            // Minimal tab strip only.
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF080808)).padding(horizontal = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    tabs.forEach { tab ->
                        Text(
                            tab.title,
                            color = if (selected == tab.id) Color.White else Color(0xFF888888),
                            fontSize = 13.sp,
                            modifier = Modifier.clickable { selected = tab.id }.padding(horizontal = 9.dp, vertical = 10.dp)
                        )
                    }
                }
                Text("+", color = Color(0xFFBBBBBB), fontSize = 23.sp,
                    modifier = Modifier.clickable {
                        val id = nextId++
                        tabs = tabs + TerminalTab(id, "Session $id")
                        sessions[id] = createArchSession(context, rootfsInstalled && prootInstalled)
                        selected = id
                    }.padding(horizontal = 10.dp, vertical = 5.dp))
                Text("⚙", color = Color(0xFFBBBBBB), fontSize = 18.sp,
                    modifier = Modifier.clickable { showSettings = true }.padding(horizontal = 8.dp, vertical = 8.dp))
            }

            // Terminal canvas: edge-to-edge, pure black by default.
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            fontSize = (fontSize * zoom).coerceIn(6f, 72f)
                        }
                    }
            ) {
                if (backgroundUri != null) {
                    if (isVideoBackground && backgroundPlayer != null) {
                        AndroidView(
                            factory = { viewContext -> PlayerView(viewContext).apply {
                                player = backgroundPlayer
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } },
                            update = { it.player = backgroundPlayer },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AsyncImage(
                            model = backgroundUri, imageLoader = gifImageLoader,
                            contentDescription = "Terminal background", contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                val ptySession = ptySessions[selected]
                if (ptySession != null) {
                    AndroidView(
                        factory = { viewContext ->
                            TerminalView(viewContext, null).apply {
                                setTerminalViewClient(ptyClients[selected] ?: ArchTerminalClient())
                                setTextSize(fontSize.toInt())
                                attachSession(ptySession)
                            }
                        },
                        update = { view ->
                            view.setTextSize(fontSize.toInt())
                            if (view.mTermSession !== ptySession) {
                                view.setTerminalViewClient(ptyClients[selected] ?: ArchTerminalClient())
                                view.attachSession(ptySession)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        AnsiParser.parse(output),
                        color = Color(0xFFE0E0E0),
                        fontSize = fontSize.sp,
                        lineHeight = (fontSize * 1.3f).sp,
                        modifier = Modifier.fillMaxSize().verticalScroll(terminalScroll).padding(horizontal = 3.dp, vertical = 2.dp)
                    )
                }
            }

            // Plain-text shortcut row; no button surfaces or opaque background.
            Row(
                Modifier.fillMaxWidth().background(Color.Transparent).padding(horizontal = 4.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val keys = listOf("ESC", "TAB", "CTRL-C", "↑", "↓", "←", "→")
                keys.forEach { key ->
                    Text(
                        key, color = Color(0xFFAAAAAA), fontSize = 12.sp,
                        modifier = Modifier.clickable {
                            when (key) {
                                "ESC" -> ptySessions[selected]?.let { it.write(byteArrayOf(27), 0, 1) } ?: session?.sendControl("\u001B")
                                "TAB" -> ptySessions[selected]?.let { it.write(byteArrayOf(9), 0, 1) } ?: session?.sendControl("\t")
                                "CTRL-C" -> ptySessions[selected]?.let { it.write(byteArrayOf(3), 0, 1) } ?: session?.interrupt()
                                "↑" -> ptySessions[selected]?.let { val b = "\u001B[A".toByteArray(); it.write(b, 0, b.size) } ?: session?.sendControl("\u001B[A")
                                "↓" -> ptySessions[selected]?.let { val b = "\u001B[B".toByteArray(); it.write(b, 0, b.size) } ?: session?.sendControl("\u001B[B")
                                "←" -> ptySessions[selected]?.let { val b = "\u001B[D".toByteArray(); it.write(b, 0, b.size) } ?: session?.sendControl("\u001B[D")
                                "→" -> ptySessions[selected]?.let { val b = "\u001B[C".toByteArray(); it.write(b, 0, b.size) } ?: session?.sendControl("\u001B[C")
                            }
                        }.padding(horizontal = 5.dp, vertical = 5.dp)
                    )
                }
            }

            // Single-line terminal input. IME Enter sends the command; no Run button.
            Row(
                Modifier.fillMaxWidth().background(Color(0xFF050505)).padding(horizontal = 8.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("$", color = Color(0xFF7BCB8A), fontSize = 15.sp, modifier = Modifier.padding(end = 8.dp))
                BasicTextField(
                    value = command,
                    onValueChange = { command = it },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Send
                    ),
                    keyboardActions = KeyboardActions(onSend = { runCommand() }),
                    decorationBox = { inner ->
                        Box {
                            if (command.isEmpty()) Text(
                                if (installing) "Setting up Arch Linux ARM…" else "Enter command",
                                color = Color(0xFF666666), fontSize = 15.sp
                            )
                            inner()
                        }
                    }
                )
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("Terminal settings") },
                text = {
                    Column {
                        Text("Font size: ${fontSize.toInt()} sp")
                        Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 6f..72f)
                        Spacer(Modifier.height(8.dp))
                        Text("Background media", fontSize = 13.sp)
                        TextButton(onClick = { backgroundPicker.launch(arrayOf("image/*", "video/*")) }) { Text("Choose image / GIF / video") }
                        TextButton(onClick = { backgroundUri = null; preferences.edit().remove("background_uri").apply() }, enabled = backgroundUri != null) { Text("Clear background") }
                        Text("Media access is granted to the selected file only.", fontSize = 11.sp)
                    }
                },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } }
            )
        }
    }
}
