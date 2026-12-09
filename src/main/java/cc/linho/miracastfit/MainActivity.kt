package cc.linho.miracastfit

import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.overlay.OverlayBottomSheet
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.platform.LocalView
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.core.view.ViewCompat
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.lifecycle.lifecycleScope
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults

import top.yukonga.miuix.kmp.basic.RadioButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.*
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val settings get() = application as SettingsApp
    private val project = "https://github.com/Linho1219/miracast-fit"
    private var generation by mutableIntStateOf(0)
    private var restarting by mutableStateOf(false)
    private var cover by mutableIntStateOf(0)
    private var audioMode by mutableIntStateOf(0)
    private var saving by mutableStateOf(false)
    private val modeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = refreshMode()
    }

    override fun onStart() {
        super.onStart()
        contentResolver.registerContentObserver(Settings.Global.getUriFor(MODE_KEY), false, modeObserver)
        contentResolver.registerContentObserver(Settings.Global.getUriFor(AUDIO_KEY), false, modeObserver)
        refreshMode()
    }

    override fun onStop() {
        contentResolver.unregisterContentObserver(modeObserver)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        generation++
    }

    private fun refreshMode() {
        cover = Settings.Global.getInt(contentResolver, MODE_KEY, 0)
        audioMode = Settings.Global.getInt(contentResolver, AUDIO_KEY, 0)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MiuixTheme(controller = remember { ThemeController(ColorSchemeMode.System) }) {
                val service by settings.service.collectAsState()
                val active = remember(service, generation) { runCatching { "system" in service!!.scope }.getOrDefault(false) }
                val audioScoped = remember(service, generation) { runCatching { "com.milink.service" in service!!.scope }.getOrDefault(false) }
                val colors = MiuixTheme.colorScheme
                val page = colorResource(R.color.settings_background)
                val stateText = colorResource(if (active) R.color.active_text else R.color.inactive_text)
                val view = LocalView.current
                var confirm by rememberSaveable { mutableStateOf(false) }
                Scaffold(containerColor = page) { padding ->
                    Column(
                        Modifier.fillMaxSize().background(page).padding(padding)
                            .consumeWindowInsets(padding).safeDrawingPadding().padding(horizontal = 14.dp)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().height(76.dp).padding(start = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Miracast Fit", Modifier.weight(1f), fontSize = 28.sp, fontWeight = FontWeight.Medium)
                            val restartInteraction = remember { MutableInteractionSource() }
                            val restartPressed by restartInteraction.collectIsPressedAsState()
                            Box(
                                Modifier.size(48.dp).clickable(
                                    enabled = !restarting,
                                    role = Role.Button,
                                    interactionSource = restartInteraction,
                                    indication = null
                                ) { confirm = true }
                                    .semantics { contentDescription = "重启设备" },
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_restart),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    alpha = if (restartPressed) 0.5f else 1f,
                                    colorFilter = ColorFilter.tint(colors.onSurface)
                                )
                            }
                        }
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            SettingsCard(colorResource(if (active) R.color.active_background else R.color.inactive_background)) {
                                Column(Modifier.padding(18.dp)) {
                                    Text(
                                        if (active) "已激活" else if (service == null) "未激活" else "未启用系统框架作用域",
                                        color = stateText, fontSize = 21.sp
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text("模块 v" + packageManager.getPackageInfo(packageName, 0).versionName, color = stateText)
                                }
                            }
                            Heading("横屏画面适配模式")
                            SettingsCard {
                                Column(Modifier.selectableGroup()) {
                                    ModeOption("添加黑边（系统默认）", cover != 1) { saveMode(MODE_KEY, 0) }
                                    ModeOption("裁切", cover == 1) { saveMode(MODE_KEY, 1) }
                                }
                            }
                            Heading("音频投放模式")
                            if (service != null && !audioScoped) {
                                Text("请在 LSPosed 中勾选小米互联通信服务（com.milink.service）", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), fontSize = 14.sp)
                            }
                            SettingsCard {
                                Column(Modifier.selectableGroup()) {
                                    listOf("系统默认", "始终保持在本机", "始终投放到目标设备").forEachIndexed { index, label ->
                                        ModeOption(label, audioMode == index) { saveMode(AUDIO_KEY, index) }
                                    }
                                }
                            }
                            Heading("关于")
                            SettingsCard {
                                Column(Modifier.fillMaxWidth().clickable {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(project)).addCategory(Intent.CATEGORY_BROWSABLE))
                                }.padding(horizontal = 18.dp, vertical = 14.dp)) {
                                    Text("项目地址", fontSize = 17.sp)
                                    Text(project, color = colors.onSurfaceVariantSummary, fontSize = 13.sp)
                                }
                            }
                            Spacer(Modifier.height(22.dp))
                        }
                    }
                    OverlayBottomSheet(
                        show = confirm, title = "重启设备？",
                        onDismissRequest = { confirm = false },
                        backgroundColor = colors.surfaceContainer,
                        insideMargin = DpSize(24.dp, 16.dp)
                    ) {
                        Row(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = {
                                ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.REJECT)
                                confirm = false
                            })
                            TextButton(
                                text = "重启设备", modifier = Modifier.weight(1f), colors = ButtonDefaults.textButtonColorsPrimary(),
                                onClick = {
                                    ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.CONFIRM)
                                    confirm = false
                                    restartDevice()
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable private fun SettingsCard(color: Color = colorResource(R.color.settings_card), content: @Composable () -> Unit) {
        Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp, colors = CardDefaults.defaultColors(color = color)) {
            content()
        }
    }

    @Composable private fun Heading(title: String) {
        Text(
            title, Modifier.padding(start = 16.dp, top = 22.dp, bottom = 8.dp),
            fontSize = 14.sp, color = colorResource(R.color.settings_heading), fontWeight = FontWeight.Medium
        )
    }

    @Composable private fun ModeOption(label: String, selected: Boolean, onSelect: () -> Unit) {
        val view = LocalView.current

        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp)
                .selectable(selected = selected, enabled = !saving, role = Role.RadioButton) {
                    ViewCompat.performHapticFeedback(view, HapticFeedbackConstantsCompat.SEGMENT_TICK)
                    if (!selected) onSelect()
                }.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label, Modifier.weight(1f), fontSize = 17.sp,
                color = if (selected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface
            )
            RadioButton(selected, null, Modifier.clearAndSetSemantics { })
        }
    }

    private fun saveMode(key: String, mode: Int) {
        saving = true
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) {
                    runCatching { Settings.Global.putInt(contentResolver, key, mode) }.getOrDefault(false)
                } else {
                    runRoot("settings put global $key $mode")
                }
            }
            refreshMode()
            saving = false
            val message = if (ok && Settings.Global.getInt(contentResolver, key, 0) == mode)
                if (key == AUDIO_KEY) "已保存，Miracast 投屏时生效" else "已保存，旋转屏幕或重新投屏后生效"
                          else "保存失败，请在 KernelSU 中授予 Miracast Fit 超级用户权限"
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun restartDevice() {
        restarting = true
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) { runRoot("reboot") }
            restarting = false
            if (!ok) Toast.makeText(this@MainActivity, "重启失败，请检查 Root 授权", Toast.LENGTH_LONG).show()
        }
    }

    private fun runRoot(command: String): Boolean = runCatching {
        val process = ProcessBuilder("su", "-c", command).start()
        try {
            process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }.onFailure { Log.w("MiracastFit", "Root command failed", it) }.getOrDefault(false)
}
