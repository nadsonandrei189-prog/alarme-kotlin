package com.nadson.alarme

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.nadson.alarme.alarm.Scheduler
import com.nadson.alarme.data.Db
import com.nadson.alarme.data.Prefs
import com.nadson.alarme.ui.AlarmEditSheet
import com.nadson.alarme.ui.CalendarScreen
import com.nadson.alarme.ui.IconView
import com.nadson.alarme.ui.Pal
import com.nadson.alarme.ui.ScreenHost
import com.nadson.alarme.ui.Sheets
import com.nadson.alarme.ui.SkyView
import com.nadson.alarme.ui.Theme
import com.nadson.alarme.ui.rounded
import com.nadson.alarme.ui.buildHomeScreen
import com.nadson.alarme.ui.buildSettingsScreen
import com.nadson.alarme.ui.buildStatsScreen
import com.nadson.alarme.ui.circle
import com.nadson.alarme.ui.dp
import com.nadson.alarme.ui.dpF
import com.nadson.alarme.ui.hbox
import com.nadson.alarme.ui.label
import com.nadson.alarme.ui.showSleepTimerSheet
import com.nadson.alarme.ui.toastShort
import com.nadson.alarme.ui.vbox
import java.util.Calendar

class MainActivity : Activity(), ScreenHost {

    override lateinit var pal: Pal
    override lateinit var prefs: Prefs

    private lateinit var contentBox: FrameLayout
    private lateinit var tabBar: LinearLayout
    private lateinit var fab: FrameLayout
    private var currentTab = 0
    private var calendarScreen: CalendarScreen? = null
    private var dirty = true
    private var lastBuiltMinute = -1

    private var audioCallback: ((String) -> Unit)? = null
    private var lastSleepRunning = false

    private val sleepListener: () -> Unit = {
        val running = com.nadson.alarme.alarm.SleepTimerService.isRunning
        if (running != lastSleepRunning) {
            lastSleepRunning = running
            if (currentTab == 0) showTab(0)
        }
    }

    companion object {
        private const val REQ_NOTIFICATIONS = 2001
        private const val REQ_FULL_SCREEN = 2002
        private const val REQ_BATTERY = 2003
        private const val REQ_AUDIO = 2004
        private const val REQ_EXPORT = 2005
        private const val REQ_IMPORT = 2006
        private const val REQ_STEPS = 2007
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pal = Theme.resolve(this, prefs)
        currentTab = savedInstanceState?.getInt("tab", 0) ?: 0
        buildUi()
        lastSleepRunning = com.nadson.alarme.alarm.SleepTimerService.isRunning
        com.nadson.alarme.alarm.SleepTimerService.addListener(sleepListener)
        Scheduler.rescheduleAll(this)
        handleIntent(intent)
        startPermissionFlow()
    }

    override fun onDestroy() {
        com.nadson.alarme.alarm.SleepTimerService.removeListener(sleepListener)
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", currentTab)
    }

    override fun onResume() {
        super.onResume()
        val minute = Calendar.getInstance().get(Calendar.MINUTE)
        if (dirty || minute != lastBuiltMinute) {
            showTab(currentTab)
        }
        Scheduler.rescheduleAll(this)
    }

    // ------------------------------------------------------------------
    // Estrutura
    // ------------------------------------------------------------------

    private fun buildUi() {
        val root = FrameLayout(this).apply {
            setBackgroundColor(pal.bg)
        }
        // fundo vidro grafite com brilho verde atrás de tudo (prévia A)
        root.addView(
            SkyView(this, pal, Calendar.getInstance().get(Calendar.HOUR_OF_DAY)),
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        val column = vbox()
        contentBox = FrameLayout(this)
        column.addView(
            contentBox,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )
        tabBar = buildTabBar()
        column.addView(tabBar)
        root.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        // botão + flutuante em verde-sálvia (prévia A)
        fab = FrameLayout(this).apply {
            background = circle(pal.accent)
            elevation = dp(6).toFloat()
            isClickable = true
            setOnClickListener { newAlarm() }
            addView(
                IconView(this@MainActivity, "plus", pal.onAccent, 2.2f),
                FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER)
            )
        }
        root.addView(
            fab,
            FrameLayout.LayoutParams(dp(54), dp(54)).apply {
                gravity = Gravity.BOTTOM or Gravity.END
                rightMargin = dp(18)
                // base acima da pílula de abas; o inset real da barra de
                // navegação é somado no listener abaixo (botões ou gestos)
                bottomMargin = dp(92)
            }
        )

        // insets só na raiz, sem consumir
        root.setOnApplyWindowInsetsListener { v, insets ->
            val top: Int
            val bottom: Int
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(
                    android.view.WindowInsets.Type.systemBars()
                )
                top = bars.top
                bottom = bars.bottom
            } else {
                @Suppress("DEPRECATION")
                top = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottom = insets.systemWindowInsetBottom
            }
            column.setPadding(0, top, 0, bottom)
            // margem automática: o + acompanha a altura real da barra de
            // navegação, sem assumir botões nem gestos
            (fab.layoutParams as FrameLayout.LayoutParams).bottomMargin =
                bottom + dp(92)
            fab.requestLayout()
            insets
        }
        setContentView(root)
        showTab(currentTab)
    }

    private fun buildTabBar(): LinearLayout {
        // pílula de vidro flutuante (prévia A); a margem inferior real vem
        // do inset da barra de navegação aplicado na coluna (raiz)
        val bar = hbox().apply {
            background = rounded(pal.tabBar, dpF(34f), pal.cardBorder, dp(1))
            elevation = dp(8).toFloat()
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(14)
                rightMargin = dp(14)
                bottomMargin = dp(10)
            }
        }
        val tabs = listOf(
            "bell" to "Hoje",
            "calendar" to "Calendário",
            "chart" to "Estatísticas",
            "gear" to "Configurações"
        )
        tabs.forEachIndexed { index, (icon, text) ->
            val item = vbox().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(4), 0, dp(4))
                isClickable = true
                setOnClickListener {
                    if (currentTab != index) {
                        currentTab = index
                        showTab(index)
                    }
                }
            }
            val selected = index == currentTab
            item.addView(
                IconView(this, icon, if (selected) pal.accent else pal.faint),
                LinearLayout.LayoutParams(dp(25), dp(25))
            )
            item.addView(
                label(
                    text, 10.5f,
                    if (selected) pal.accent else pal.faint,
                    medium = selected, gravity = Gravity.CENTER
                ).apply {
                    setPadding(0, dp(3), 0, 0)
                    // nome sempre dentro da pílula, numa linha só
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }
            )
            bar.addView(
                item,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
        return bar
    }

    private fun showTab(index: Int) {
        currentTab = index
        dirty = false
        lastBuiltMinute = Calendar.getInstance().get(Calendar.MINUTE)
        // reconstrói a barra para refletir a seleção
        val parent = tabBar.parent as? LinearLayout
        if (parent != null) {
            val position = parent.indexOfChild(tabBar)
            parent.removeView(tabBar)
            tabBar = buildTabBar()
            parent.addView(tabBar, position)
        }
        contentBox.removeAllViews()
        val screen = when (index) {
            1 -> {
                if (calendarScreen == null) calendarScreen = CalendarScreen(this, this)
                calendarScreen!!.build()
            }
            2 -> buildStatsScreen(this, this)
            3 -> buildSettingsScreen(this, this)
            else -> buildHomeScreen(this, this)
        }
        contentBox.addView(
            screen,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        fab.visibility = if (index == 0 || index == 1) View.VISIBLE else View.GONE
    }

    // ------------------------------------------------------------------
    // ScreenHost
    // ------------------------------------------------------------------

    override fun alarms(): List<RustCore.Alarm> = Db.get(this).allAlarms()

    override fun history(): List<RustCore.HistoryEvent> = Db.get(this).allHistory()

    override fun refresh() {
        Scheduler.rescheduleAll(this)
        showTab(currentTab)
    }

    override fun editAlarm(alarm: RustCore.Alarm, isNew: Boolean) {
        AlarmEditSheet(
            context = this,
            pal = pal,
            prefs = prefs,
            alarm = alarm,
            isNew = isNew,
            onSave = { saved ->
                Db.get(this).saveAlarm(saved)
                refresh()
                toast(
                    "Alarme salvo: " +
                        com.nadson.alarme.ui.formatTime(
                            saved.hour, saved.minute, prefs.use24h
                        )
                )
            },
            onDelete = if (isNew) null else { toDelete ->
                Db.get(this).deleteAlarm(toDelete.id)
                Scheduler.cancelSnooze(this, toDelete.id)
                refresh()
                toast("Alarme excluído")
            },
            onPickAudioFile = { callback -> pickAudioFile(callback) },
            onRequestStepsPermission = { requestStepsPermission() }
        ).show()
    }

    override fun quickAddAlarm(alarm: RustCore.Alarm) {
        Db.get(this).saveAlarm(alarm)
        refresh()
    }

    override fun newAlarm() {
        val cal = Calendar.getInstance()
        // hoje se ainda dá tempo, senão amanhã
        val candidate = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, prefs.defaultHour)
            set(Calendar.MINUTE, prefs.defaultMinute)
            set(Calendar.SECOND, 0)
        }
        if (candidate.timeInMillis <= System.currentTimeMillis()) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        val alarm = RustCore.Alarm(
            kind = RustCore.KIND_ONCE,
            year = cal.get(Calendar.YEAR),
            month = cal.get(Calendar.MONTH) + 1,
            day = cal.get(Calendar.DAY_OF_MONTH),
            hour = prefs.defaultHour,
            minute = prefs.defaultMinute,
            enabled = true,
            label = prefs.calendarLabel,
            sound = prefs.defaultSound,
            vibrate = prefs.defaultVibrate,
            vibPattern = 1,
            gradual = prefs.defaultGradual,
            snoozeMinutes = prefs.defaultSnoozeMinutes,
            maxSnoozes = prefs.defaultMaxSnoozes,
            task = RustCore.TASK_NONE
        )
        editAlarm(alarm, true)
    }

    override fun toggleAlarm(alarm: RustCore.Alarm, enabled: Boolean) {
        Db.get(this).setEnabled(alarm.id, enabled)
        if (!enabled) Scheduler.cancelSnooze(this, alarm.id)
        refresh()
    }

    override fun deleteAlarm(alarm: RustCore.Alarm) {
        Db.get(this).deleteAlarm(alarm.id)
        Scheduler.cancelSnooze(this, alarm.id)
        refresh()
    }

    override fun deletePastAlarms() {
        val now = System.currentTimeMillis()
        val db = Db.get(this)
        for (alarm in db.allAlarms()) {
            if (alarm.kind != RustCore.KIND_ONCE) continue
            val cal = Calendar.getInstance().apply {
                set(Calendar.YEAR, alarm.year)
                set(Calendar.MONTH, alarm.month - 1)
                set(Calendar.DAY_OF_MONTH, alarm.day)
                set(Calendar.HOUR_OF_DAY, alarm.hour)
                set(Calendar.MINUTE, alarm.minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (cal.timeInMillis <= now) {
                db.deleteAlarm(alarm.id)
                Scheduler.cancelSnooze(this, alarm.id)
            }
        }
        refresh()
        toast("Anteriores limpos")
    }

    override fun openSleepTimer() {
        showSleepTimerSheet(this, this)
    }

    override fun testAlarm() {
        Scheduler.scheduleTest(this)
        toast("Teste em 10 segundos. Trave a tela para conferir.")
    }

    override fun exportBackup() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "backup-alarme.txt")
        }
        try {
            startActivityForResult(intent, REQ_EXPORT)
        } catch (e: Exception) {
            toast("Não foi possível abrir o seletor de arquivos")
        }
    }

    override fun importBackup() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQ_IMPORT)
        } catch (e: Exception) {
            toast("Não foi possível abrir o seletor de arquivos")
        }
    }

    override fun pickAudioFile(onPicked: (String) -> Unit) {
        audioCallback = onPicked
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, REQ_AUDIO)
        } catch (e: Exception) {
            toast("Não foi possível abrir o seletor de arquivos")
            audioCallback = null
        }
    }

    override fun permissionAction(kind: String) {
        when (kind) {
            "notifications" -> {
                if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    requestPermissions(
                        arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS
                    )
                } else {
                    // já permitido ou versão antiga: abre ajustes de notificação
                    try {
                        startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                            }
                        )
                    } catch (e: Exception) {
                        openAppInfo()
                    }
                }
            }
            "fullscreen" -> launchFullScreenSettings()
            "battery" -> launchBatterySettings()
            "appinfo" -> openAppInfo()
        }
    }

    override fun onThemeChanged() {
        recreate()
    }

    override fun toast(text: String) {
        toastShort(text)
    }

    // ------------------------------------------------------------------
    // Permissões (diálogos diretos do sistema, sem cartão explicativo)
    // ------------------------------------------------------------------

    private fun startPermissionFlow() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS
            )
        } else {
            continuePermissionFlow()
        }
    }

    private fun continuePermissionFlow() {
        if (Build.VERSION.SDK_INT >= 34 && !prefs.askedFullScreen) {
            val nm = getSystemService(NotificationManager::class.java)
            if (!nm.canUseFullScreenIntent()) {
                prefs.askedFullScreen = true
                launchFullScreenSettings()
                return
            }
        }
        if (!prefs.askedBattery) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                prefs.askedBattery = true
                launchBatterySettings()
            }
        }
    }

    private fun launchFullScreenSettings() {
        if (Build.VERSION.SDK_INT < 34) {
            toast("Nesta versão do Android já está liberado")
            return
        }
        try {
            startActivityForResult(
                Intent(
                    Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                    Uri.parse("package:$packageName")
                ),
                REQ_FULL_SCREEN
            )
        } catch (e: Exception) {
            openAppInfo()
        }
    }

    private fun launchBatterySettings() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            toast("Bateria já está sem restrição para o Alarme")
            return
        }
        try {
            startActivityForResult(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName")
                ),
                REQ_BATTERY
            )
        } catch (e: Exception) {
            openAppInfo()
        }
    }

    private fun openAppInfo() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            toast("Não foi possível abrir as informações do app")
        }
    }

    private fun requestStepsPermission() {
        if (Build.VERSION.SDK_INT >= 29 &&
            checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.ACTIVITY_RECOGNITION), REQ_STEPS
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIFICATIONS) {
            continuePermissionFlow()
        }
    }

    // ------------------------------------------------------------------
    // Resultados de seletores de arquivo
    // ------------------------------------------------------------------

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_FULL_SCREEN -> {
                // segue o fluxo para a bateria
                if (!prefs.askedBattery) {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                        prefs.askedBattery = true
                        launchBatterySettings()
                    }
                }
            }
            REQ_AUDIO -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (e: Exception) {
                        // sem permissão persistente: usa mesmo assim nesta sessão
                    }
                    audioCallback?.invoke(uri.toString())
                }
                audioCallback = null
            }
            REQ_EXPORT -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    writeBackup(uri)
                }
            }
            REQ_IMPORT -> {
                val uri = data?.data
                if (resultCode == RESULT_OK && uri != null) {
                    readBackup(uri)
                }
            }
        }
    }

    private fun writeBackup(uri: Uri) {
        try {
            val db = Db.get(this)
            val alarms = db.allAlarms()
            val history = db.allHistory()
            val content = RustCore.backupExport(
                alarms, history, prefs.exportable(), System.currentTimeMillis()
            )
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
            } ?: throw IllegalStateException("sem saída")
            toast("Backup salvo: ${alarms.size} alarme(s)")
        } catch (e: Exception) {
            toast("Falha ao salvar o backup")
        }
    }

    private fun readBackup(uri: Uri) {
        val content = try {
            contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
        } catch (e: Exception) {
            null
        }
        if (content == null) {
            toast("Não foi possível ler o arquivo")
            return
        }
        when (val result = RustCore.backupImport(content)) {
            is RustCore.BackupResult.Erro -> {
                Sheets.confirm(
                    this, pal, "Backup inválido", result.message,
                    "Entendi"
                ) {}.show()
            }
            is RustCore.BackupResult.Ok -> {
                Sheets.confirm(
                    this, pal, "Importar backup?",
                    "O arquivo tem ${result.alarms.size} alarme(s) e " +
                        "${result.history.size} evento(s) de histórico. " +
                        "Importar substitui os alarmes e ajustes atuais.",
                    "Importar"
                ) {
                    Db.get(this).replaceAll(result.alarms, result.history)
                    prefs.importable(result.prefs)
                    pal = Theme.resolve(this, prefs)
                    refresh()
                    toast("Backup importado: ${result.alarms.size} alarme(s)")
                }.show()
            }
        }
    }

    // ------------------------------------------------------------------
    // Intent de outros apps (assistente de voz: "defina um alarme...")
    // ------------------------------------------------------------------

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            "android.intent.action.SET_ALARM" -> {
                val hour = intent.getIntExtra("android.intent.extra.alarm.HOUR", -1)
                val minute = intent.getIntExtra("android.intent.extra.alarm.MINUTES", 0)
                val message = intent.getStringExtra("android.intent.extra.alarm.MESSAGE")
                val skipUi = intent.getBooleanExtra(
                    "android.intent.extra.alarm.SKIP_UI", false
                )
                if (hour !in 0..23) return
                val cal = Calendar.getInstance()
                val candidate = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, hour)
                    set(Calendar.MINUTE, minute)
                    set(Calendar.SECOND, 0)
                }
                if (candidate.timeInMillis <= System.currentTimeMillis()) {
                    cal.add(Calendar.DAY_OF_MONTH, 1)
                }
                val alarm = RustCore.Alarm(
                    kind = RustCore.KIND_ONCE,
                    year = cal.get(Calendar.YEAR),
                    month = cal.get(Calendar.MONTH) + 1,
                    day = cal.get(Calendar.DAY_OF_MONTH),
                    hour = hour, minute = minute,
                    enabled = true,
                    label = message ?: prefs.calendarLabel,
                    sound = prefs.defaultSound,
                    vibrate = prefs.defaultVibrate,
                    vibPattern = 1,
                    gradual = prefs.defaultGradual,
                    snoozeMinutes = prefs.defaultSnoozeMinutes,
                    maxSnoozes = prefs.defaultMaxSnoozes,
                    task = RustCore.TASK_NONE
                )
                if (skipUi) {
                    Db.get(this).saveAlarm(alarm)
                    refresh()
                    toast(
                        "Alarme criado: " +
                            com.nadson.alarme.ui.formatTime(hour, minute, prefs.use24h)
                    )
                } else {
                    editAlarm(alarm, true)
                }
            }
            "android.intent.action.SHOW_ALARMS" -> {
                currentTab = 0
                showTab(0)
            }
        }
    }
}
