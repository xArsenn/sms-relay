// POST_NOTIFICATIONS 仅在 Build.VERSION.SDK_INT >= TIRAMISU 分支使用，Lint 的 InlinedApi 属误报
@file:Suppress("InlinedApi")

package com.github.xarsenn.smsrelay

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.xarsenn.smsrelay.data.AppUpdater
import com.github.xarsenn.smsrelay.data.Preferences
import com.github.xarsenn.smsrelay.data.StatusAction
import com.github.xarsenn.smsrelay.data.StatusDiagnostics
import com.github.xarsenn.smsrelay.forwarder.NotificationHelper
import com.github.xarsenn.smsrelay.ui.I18n
import com.github.xarsenn.smsrelay.ui.LogsScreen
import com.github.xarsenn.smsrelay.ui.RulesScreen
import com.github.xarsenn.smsrelay.ui.SettingsScreen
import com.github.xarsenn.smsrelay.ui.SmsRelayTheme
import com.github.xarsenn.smsrelay.ui.TargetsScreen
import com.github.xarsenn.smsrelay.ui.MainViewModel
import com.github.xarsenn.smsrelay.ui.tr
import com.github.xarsenn.smsrelay.worker.SmsObserverService
import kotlinx.coroutines.launch

private data class TabItem(val label: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3Api::class)
class MainActivity : FragmentActivity() {

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun copyToClipboard(label: String, text: String, successMessage: String) {
        runCatching {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
            toast(successMessage)
        }.onFailure { toast("${tr("复制失败", "Copy failed")}：${it.message}") }
    }

    private fun exportConfigText(json: String) {
        copyToClipboard("SmsRelay 配置备份", json, tr("配置已复制到剪贴板（密钥已脱敏）", "Config copied (secrets redacted)"))
    }

    private fun openMiuiPermissionSettings(fallbackMessage: String) {
        val opened = runCatching {
            startActivity(Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                putExtra("extra_pkgname", packageName)
            })
        }.isSuccess || runCatching {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        }.isSuccess
        if (!opened) toast(fallbackMessage)
    }

    private fun requestBatteryOptimization() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (_: ActivityNotFoundException) {
            toast(tr("当前系统不支持此设置页，请手动关闭电池优化",
                "Battery optimization settings unavailable; please disable manually"))
        }
    }

    private fun installUpdateApk() {
        val file = AppUpdater.downloadedFile(this)
        if (!file.exists() || file.length() < 100_000L) {
            toast(tr("更新包不存在，请重新检查更新", "Update file missing; please check for updates again"))
            return
        }
        if (!AppUpdater.verifyApkSignature(this, file)) {
            toast(tr("更新包签名与当前应用不一致，已拒绝安装", "Update signature mismatch; installation blocked"))
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            val opened = runCatching {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName")
                    )
                )
            }.isSuccess
            toast(
                if (opened) tr("请先允许「安装未知应用」，返回后再次点击立即安装",
                    "Allow \"Install unknown apps\", then come back and tap Install again")
                else tr("请在系统设置中允许本应用安装未知应用",
                    "Please allow installing unknown apps for this app in system settings")
            )
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }.onFailure {
            toast("${tr("无法启动安装程序", "Unable to start installer")}：${it.message}")
        }
    }

    private fun handleStatusAction(
        action: StatusAction,
        requestSms: () -> Unit,
        requestCallLog: () -> Unit,
        requestNotifications: () -> Unit,
        requestReadSms: () -> Unit
    ) {
        when (action) {
            StatusAction.SMS_PERMISSION -> requestSms()
            StatusAction.READ_SMS_PERMISSION -> requestReadSms()
            StatusAction.CALL_LOG_PERMISSION -> requestCallLog()
            StatusAction.BATTERY_OPTIMIZATION -> requestBatteryOptimization()
            StatusAction.NOTIFICATION_PERMISSION -> requestNotifications()
            StatusAction.MIUI_NOTIFICATION_SMS -> openMiuiPermissionSettings(
                tr("请到系统设置 → 应用管理 → 权限中开启「通知类短信」",
                    "Enable notification SMS permission in system app settings")
            )
            StatusAction.MIUI_AUTO_START -> {
                val opened = runCatching {
                    startActivity(Intent().setComponent(
                        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")
                    ))
                }.isSuccess
                if (!opened) openMiuiPermissionSettings(
                    tr("请到系统设置 → 应用管理 → 自启动中允许本应用",
                        "Enable autostart for this app in system settings")
                )
            }
            StatusAction.EXACT_ALARM -> {
                if (Build.VERSION.SDK_INT >= 31) {
                    try {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM))
                    } catch (_: ActivityNotFoundException) {
                        toast(tr("请到系统设置 → 应用 → 闹钟与提醒中允许精确闹钟",
                            "Enable exact alarms in System Settings → Apps → Alarms & reminders"))
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Preferences(this).wizardDone) {
            startActivity(Intent(this, SetupWizardActivity::class.java))
            finish()
            return
        }
        runCatching { I18n.apply(this) }
        setContent {
            val vm: MainViewModel = viewModel(factory = MainViewModel.Factory(this))
            // Compose 必须订阅 Flow 才能随数据库变化重组；直接读 StateFlow.value 不会触发重组。
            val rules by vm.rules.collectAsState()
            val targets by vm.targets.collectAsState()
            val decryptError by vm.decryptError.collectAsState()
            val logs by vm.logs.collectAsState()
            var appearanceVersion by remember { mutableIntStateOf(0) }
            var tab by remember { mutableIntStateOf(0) }
            var updateBusy by remember { mutableStateOf(false) }
            var updateMessage by remember { mutableStateOf("") }
            var updateReady by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val checkForUpdate: () -> Unit = {
                if (!updateBusy) {
                    updateBusy = true
                    updateReady = false
                    updateMessage = tr("正在检查更新…", "Checking for updates…")
                    scope.launch {
                        try {
                            val info = AppUpdater.checkLatest()
                            if (info == null) {
                                updateMessage = tr(
                                    "当前已是最新版本 v${BuildConfig.VERSION_NAME}",
                                    "Already on the latest version v${BuildConfig.VERSION_NAME}"
                                )
                            } else {
                                updateMessage = tr(
                                    "发现新版本 v${info.versionName}，正在下载…",
                                    "New version v${info.versionName} found, downloading…"
                                )
                                val file = AppUpdater.downloadApk(
                                    context = this@MainActivity,
                                    url = info.apkUrl,
                                    onProgress = { percent ->
                                        updateMessage = tr(
                                            "正在下载 v${info.versionName}… $percent%",
                                            "Downloading v${info.versionName}… $percent%"
                                        )
                                    },
                                    expectedSha256 = info.sha256
                                )
                                updateReady = file.exists()
                                updateMessage = tr(
                                    "v${info.versionName} 下载完成，点击「立即安装」",
                                    "v${info.versionName} downloaded. Tap Install now."
                                )
                            }
                        } catch (e: Exception) {
                            updateMessage = tr(
                                "检查或下载更新失败：${e.message ?: "网络异常"}",
                                "Update check/download failed: ${e.message ?: "network error"}"
                            )
                        } finally {
                            updateBusy = false
                        }
                    }
                }
            }
            var smsGranted by remember {
                mutableStateOf(
                    ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECEIVE_SMS)
                        == PackageManager.PERMISSION_GRANTED
                )
            }
            val requestSms = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                smsGranted = granted
                toast(if (granted) tr("短信权限已授予", "SMS permission granted")
                else tr("未授予短信权限，无法自动转发", "SMS permission denied; forwarding disabled"))
            }
            val requestCallLog = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                toast(if (granted) tr("通话记录权限已授予", "Call log permission granted")
                else tr("未授予通话记录权限，无法转发未接来电", "Call log permission denied"))
            }
            val requestNotifications = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { }
            val requestReadSms = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                if (results[Manifest.permission.READ_SMS] == true) {
                    SmsObserverService.start(this@MainActivity)
                    toast(tr("已授予读取短信权限，兜底监听已启动",
                        "READ_SMS granted; fallback watcher started"))
                } else {
                    toast(tr("未授予读取短信权限，兜底监听不会启动",
                        "READ_SMS denied; fallback watcher cannot start"))
                }
            }

            // 配置备份存为文件（SAF）：重装 / 换机时比剪贴板更可靠
            val saveConfigToFile = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(vm.exportConfig().toByteArray(Charsets.UTF_8))
                    } ?: error(tr("无法写入所选位置", "Cannot write to the selected location"))
                    toast(tr("配置已保存为文件", "Config saved to file"))
                }.onFailure { toast("${tr("导出失败", "Export failed")}：${it.message}") }
            }
            val loadConfigFromFile = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                runCatching {
                    contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull()?.let { json ->
                    vm.importConfig(json) { msg ->
                        toast(msg ?: tr("导入完成", "Import complete"))
                    }
                } ?: toast(tr("无法读取所选文件", "Cannot read the selected file"))
            }

            LaunchedEffect(Unit) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= 33 &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED
                    ) {
                        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    if (vm.preferences.forwardMissedCalls &&
                        ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_CALL_LOG)
                        != PackageManager.PERMISSION_GRANTED
                    ) {
                        requestCallLog.launch(Manifest.permission.READ_CALL_LOG)
                    }
                    if (vm.preferences.observerFallbackEnabled &&
                        (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_SMS)
                            != PackageManager.PERMISSION_GRANTED ||
                            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_PHONE_STATE)
                            != PackageManager.PERMISSION_GRANTED)
                    ) {
                        requestReadSms.launch(
                            arrayOf(Manifest.permission.READ_SMS, Manifest.permission.READ_PHONE_STATE)
                        )
                    } else {
                        SmsObserverService.start(this@MainActivity)
                    }
                    // ROM 重置 MIUI 特殊权限后主动提醒，避免静默漏转
                    if (!StatusDiagnostics.miuiNotificationSmsAllowed(this@MainActivity) ||
                        !StatusDiagnostics.miuiAutoStartAllowed(this@MainActivity)
                    ) {
                        NotificationHelper.notifyPermissionReset(this@MainActivity)
                    } else {
                        NotificationHelper.cancelPermissionReset(this@MainActivity)
                    }
                }
            }

            val appLockEnabled = vm.preferences.appLockEnabled && Build.VERSION.SDK_INT >= 28
            var unlocked by remember { mutableStateOf(!appLockEnabled) }

            DisposableEffect(appLockEnabled) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP && appLockEnabled) unlocked = false
                }
                this@MainActivity.lifecycle.addObserver(observer)
                onDispose { this@MainActivity.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(appLockEnabled, unlocked) {
                if (!appLockEnabled || unlocked) return@LaunchedEffect
                val executor = ContextCompat.getMainExecutor(this@MainActivity)
                val prompt = BiometricPrompt(
                    this@MainActivity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            unlocked = true
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            val noCredential = errorCode == BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL ||
                                errorCode == BiometricPrompt.ERROR_HW_NOT_PRESENT
                            if (noCredential) {
                                unlocked = true
                            } else {
                                toast("${tr("解锁失败", "Unlock failed")}：$errString")
                            }
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(tr("解锁短信转发器", "Unlock SmsRelay"))
                    .setSubtitle(tr("验证指纹或锁屏密码以查看转发日志", "Verify fingerprint or device credential"))
                    .setAllowedAuthenticators(
                        BiometricManager.Authenticators.BIOMETRIC_STRONG or
                            BiometricManager.Authenticators.DEVICE_CREDENTIAL
                    )
                    .build()
                runCatching { prompt.authenticate(info) }.onFailure {
                    toast("${tr("解锁组件不可用", "Biometric unavailable")}：${it.message}")
                    unlocked = true
                }
            }

            key(appearanceVersion) {
                SmsRelayTheme(themeMode = Preferences(this@MainActivity).themeMode) {
                    val tabs = listOf(
                        TabItem(tr("规则", "Rules"), Icons.Rounded.Home),
                        TabItem(tr("通道", "Targets"), Icons.Rounded.Email),
                        TabItem(tr("日志", "Logs"), Icons.Rounded.Notifications),
                        TabItem(tr("设置", "Settings"), Icons.Rounded.Settings)
                    )

                    if (!unlocked) {
                        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            Text(tr("已锁定，请验证身份", "Locked — verify your identity"),
                                style = MaterialTheme.typography.titleMedium)
                        }
                        return@SmsRelayTheme
                    }

                    Scaffold(
                        topBar = { TopAppBar(title = { Text(tr("短信转发器", "SmsRelay")) }) },
                        bottomBar = {
                            NavigationBar {
                                tabs.forEachIndexed { index, item ->
                                    NavigationBarItem(
                                        selected = tab == index,
                                        onClick = { tab = index },
                                        icon = { Icon(item.icon, contentDescription = item.label) },
                                        label = { Text(item.label) }
                                    )
                                }
                            }
                        }
                    ) { padding ->
                        Box(Modifier.padding(padding)) {
                            when (tab) {
                                0 -> RulesScreen(
                                    rules = rules,
                                    targets = targets,
                                    onSave = vm::saveRule,
                                    onDelete = vm::deleteRule,
                                    onPreview = { sender, body, sim, onResult ->
                                        vm.previewRules(sender, body, sim, onResult)
                                    },
                                    onSimulate = {
                                        vm.simulateIncomingSms()
                                        toast(tr("已模拟一条测试短信", "Simulated an incoming SMS"))
                                    }
                                )
                                1 -> TargetsScreen(
                                    targets = targets,
                                    decryptError = decryptError,
                                    onSave = vm::saveTarget,
                                    onDelete = vm::deleteTarget,
                                    onTest = { target ->
                                        vm.sendTest(target) { error ->
                                            toast(if (error == null) tr("测试消息已发送", "Test message sent")
                                            else "${tr("发送失败", "Send failed")}：$error")
                                        }
                                    }
                                )
                                2 -> LogsScreen(
                                    logs = logs,
                                    onClear = vm::clearLogs,
                                    onRetryPending = {
                                        vm.retryPending()
                                        toast(tr("已尝试补发待发队列", "Triggered pending queue retry"))
                                    },
                                    onResend = { log ->
                                        vm.resend(log) { error ->
                                            toast(if (error == null) tr("已重发", "Resent")
                                            else "${tr("重发失败", "Resend failed")}：$error")
                                        }
                                    },
                                    onExportCsv = { csv ->
                                        copyToClipboard("SmsRelay logs", csv,
                                            tr("日志 CSV 已复制到剪贴板", "Log CSV copied to clipboard"))
                                    }
                                )
                                3 -> key(vm.settingsVersion.intValue) {
                                    SettingsScreen(
                                        preferences = vm.preferences,
                                        smsPermissionGranted = smsGranted,
                                        onRequestSmsPermission = { requestSms.launch(Manifest.permission.RECEIVE_SMS) },
                                        onRequestBatteryOptimization = ::requestBatteryOptimization,
                                        onExportConfig = {
                                            runCatching { exportConfigText(vm.exportConfig()) }
                                                .onFailure { toast("${tr("导出失败", "Export failed")}：${it.message}") }
                                        },
                                        onImportConfig = { json ->
                                            vm.importConfig(json) { msg ->
                                                toast(msg ?: tr("导入完成", "Import complete"))
                                            }
                                        },
                                        onSaveConfigToFile = {
                                            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                                                .format(java.util.Date())
                                            saveConfigToFile.launch("sms-relay-config-$stamp.json")
                                        },
                                        onLoadConfigFromFile = {
                                            loadConfigFromFile.launch(
                                                arrayOf("application/json", "text/plain", "application/octet-stream")
                                            )
                                        },
                                        onStatusAction = { action ->
                                            handleStatusAction(
                                                action,
                                                requestSms = { requestSms.launch(Manifest.permission.RECEIVE_SMS) },
                                                requestCallLog = {
                                                    requestCallLog.launch(Manifest.permission.READ_CALL_LOG)
                                                },
                                                requestNotifications = {
                                                    requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                                },
                                                requestReadSms = {
                                                    requestReadSms.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.READ_PHONE_STATE))
                                                }
                                            )
                                        },
                                        onCheckStatus = { onResult -> vm.runDiagnostics(onResult) },
                                        onAppearanceChanged = {
                                            I18n.apply(this@MainActivity)
                                            vm.settingsVersion.intValue++
                                            appearanceVersion++
                                        },
                                        onCopyCrashLog = {
                                            val log = CrashLogger.read(this@MainActivity)
                                            copyToClipboard(
                                                "SmsRelay crash log",
                                                log.ifBlank { tr("暂无崩溃记录", "No crash log yet") },
                                                tr("崩溃日志已复制", "Crash log copied")
                                            )
                                        },
                                        updateBusy = updateBusy,
                                        updateMessage = updateMessage,
                                        updateReady = updateReady,
                                        onCheckUpdate = checkForUpdate,
                                        onInstallUpdate = ::installUpdateApk,
                                        onToggleObserverFallback = { enabled ->
                                            if (!enabled) {
                                                SmsObserverService.stop(this@MainActivity)
                                            } else if (ContextCompat.checkSelfPermission(
                                                    this@MainActivity, Manifest.permission.READ_SMS
                                                ) == PackageManager.PERMISSION_GRANTED
                                            ) {
                                                SmsObserverService.start(this@MainActivity)
                                            } else {
                                                requestReadSms.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.READ_PHONE_STATE))
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
