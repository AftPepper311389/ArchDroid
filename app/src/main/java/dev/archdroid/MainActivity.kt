package dev.archdroid

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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

private data class TerminalTab(val id: Int, val title: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setContent { ArchDroidApp() }
    }
}

@Composable
private fun ArchDroidApp() {
    var tabs by remember { mutableStateOf(listOf(TerminalTab(1, "Session 1"))) }
    var selected by remember { mutableIntStateOf(1) }
    var nextId by remember { mutableIntStateOf(2) }
    var fontSize by remember { mutableFloatStateOf(14f) }
    var command by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("ArchDroid 0.1.0\nNative terminal UI initialized.\nLinux runtime is not installed yet.\n") }
    var showSettings by remember { mutableStateOf(false) }

    MaterialTheme(colorScheme = darkColorScheme()) {
        Column(Modifier.fillMaxSize().background(Color(0xFF101318)).imePadding()) {
            Row(Modifier.fillMaxWidth().background(Color(0xFF1B2028)).padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    selected = id
                }) { Text("+", fontSize = 22.sp) }
                IconButton(onClick = { showSettings = true }) { Text("⚙", fontSize = 19.sp) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()
                .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> fontSize = (fontSize * zoom).coerceIn(6f, 72f) } }
                .padding(12.dp)) {
                Text(output, color = Color(0xFFE0E6ED), fontSize = fontSize.sp, lineHeight = (fontSize * 1.35f).sp)
            }
            Row(Modifier.fillMaxWidth().background(Color(0x22101010)).padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("ESC", "CTRL", "TAB", "↑", "↓", "←", "→").forEach { key ->
                    TextButton(onClick = { output += "\n[$key]" }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text(key, color = Color(0xFFB9C7D8), fontSize = 12.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth().background(Color(0xFF171C23)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(value = command, onValueChange = { command = it }, modifier = Modifier.weight(1f).padding(10.dp),
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                    decorationBox = { inner -> Box { if (command.isEmpty()) Text("Command input (runtime pending)", color = Color.Gray); inner() } })
                Button(onClick = {
                    if (command.isNotBlank()) {
                        output += "\n$ $command\nNo shell backend connected yet.\n"
                        command = ""
                    }
                }) { Text("Run") }
            }
        }
        if (showSettings) {
            AlertDialog(onDismissRequest = { showSettings = false }, title = { Text("Terminal appearance") },
                text = { Column { Text("Font size: ${fontSize.toInt()} sp"); Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 6f..72f) } },
                confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Done") } })
        }
    }
}
