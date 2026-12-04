package com.example.messagerelay

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationManagerCompat
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Rule
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.SimpleDateFormat
import java.util.*
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = RelayStore(applicationContext)
        setContent { RelayApp(store) }
    }
}

private val Blue = Color(0xFF315CEA)
private val Teal = Color(0xFF0B7168)
private val Ink = Color(0xFF142A35)
private val Canvas = Color(0xFFF3F7F6)
private val Muted = Color(0xFF64757D)

private data class AppOption(val label: String, val packageName: String)

private fun requiredRuntimePermissions(rules: List<RelayRule>): Array<String> {
    val permissions = linkedSetOf<String>()
    rules.filter { it.enabled }.forEach { rule ->
        if (rule.sourceType == SourceType.SMS) {
            permissions += Manifest.permission.RECEIVE_SMS
        }
        if (rule.targetType == TargetType.SMS) {
            permissions += Manifest.permission.SEND_SMS
        }
    }
    return permissions.toTypedArray()
}

private fun missingRuntimePermissions(context: Context, rules: List<RelayRule>) =
    requiredRuntimePermissions(rules).filter {
        androidx.core.content.ContextCompat.checkSelfPermission(context, it) !=
            PackageManager.PERMISSION_GRANTED
    }

private fun requiresNotificationAccess(rules: List<RelayRule>): Boolean =
    rules.any { it.enabled && it.sourceType == SourceType.NOTIFICATION }

private fun loadLaunchableApps(context: android.content.Context): List<AppOption> {
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val packageManager = context.packageManager
    val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.queryIntentActivities(
            intent,
            PackageManager.ResolveInfoFlags.of(0L)
        )
    } else {
        @Suppress("DEPRECATION")
        packageManager.queryIntentActivities(intent, 0)
    }
    return activities
        .map {
            AppOption(
                label = it.loadLabel(packageManager).toString(),
                packageName = it.activityInfo.packageName
            )
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase(Locale.getDefault()) }
}

private fun loadAppIcon(
    context: android.content.Context,
    packageName: String,
    sizePx: Int = 96
): ImageBitmap? = runCatching {
    val drawable = context.packageManager.getApplicationIcon(packageName).mutate()
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, sizePx, sizePx)
    drawable.draw(canvas)
    bitmap.asImageBitmap()
}.getOrNull()

@Composable
private fun AppIcon(
    packageName: String,
    label: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val icon = remember(packageName) {
        packageName.takeIf { it.isNotBlank() }?.let { loadAppIcon(context, it) }
    }
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = label,
            modifier = modifier
        )
    } else {
        Icon(
            imageVector = if (packageName.isBlank()) Icons.Default.Apps else Icons.Default.Android,
            contentDescription = label,
            modifier = modifier,
            tint = Blue
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelayApp(store: RelayStore) {
    val context = LocalContext.current
    val strings = remember(context) { context.resources }
    var tab by remember { mutableIntStateOf(0) }
    var rules by remember { mutableStateOf(store.rules()) }
    var running by remember { mutableStateOf(store.isRunning()) }
    var pendingStart by remember { mutableStateOf(false) }
    var notificationAccess by remember {
        mutableStateOf(
            NotificationManagerCompat.getEnabledListenerPackages(context)
                .contains(context.packageName)
        )
    }
    var editing by remember { mutableStateOf<RelayRule?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var ruleToDelete by remember { mutableStateOf<RelayRule?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val permissionsGranted = missingRuntimePermissions(context, rules).isEmpty()
        if (!permissionsGranted) {
            running = false
            store.setRunning(false)
            scope.launch { snackbarHostState.showSnackbar(strings.getString(R.string.permission_required_message)) }
        } else if (requiresNotificationAccess(rules) && !notificationAccess) {
            pendingStart = true
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } else if (rules.none { it.enabled }) {
            running = false
            store.setRunning(false)
        } else {
            pendingStart = false
            running = true
            store.setRunning(true)
        }
    }
    DisposableEffect(lifecycleOwner, context, rules) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val hasNotificationAccess =
                    NotificationManagerCompat.getEnabledListenerPackages(context)
                        .contains(context.packageName)
                notificationAccess = hasNotificationAccess
                val hasRules = rules.any { it.enabled }
                val hasPermissions = missingRuntimePermissions(context, rules).isEmpty()
                if (pendingStart) {
                    pendingStart = false
                    val canStart = hasRules && hasPermissions &&
                        (!requiresNotificationAccess(rules) || hasNotificationAccess)
                    running = canStart
                    store.setRunning(canStart)
                    if (!canStart) {
                        scope.launch {
                            snackbarHostState.showSnackbar(strings.getString(R.string.activation_incomplete_message))
                        }
                    }
                } else {
                    val shouldRun = store.isRunning() && hasRules && hasPermissions &&
                        (!requiresNotificationAccess(rules) || hasNotificationAccess)
                    running = shouldRun
                    if (!shouldRun && store.isRunning()) store.setRunning(false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun persistRules(updated: List<RelayRule>) {
        rules = updated
        store.saveRules(updated)
        if (running) {
            val ready = updated.any { it.enabled } &&
                missingRuntimePermissions(context, updated).isEmpty() &&
                (!requiresNotificationAccess(updated) || notificationAccess)
            if (!ready) {
                running = false
                store.setRunning(false)
                scope.launch {
                    snackbarHostState.showSnackbar(strings.getString(R.string.configuration_paused_message))
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Teal,
            onPrimary = Color.White,
            secondary = Blue,
            background = Canvas,
            surface = Color.White,
            surfaceVariant = Color(0xFFE8EFED),
            onSurface = Ink,
            onSurfaceVariant = Muted,
            error = Color(0xFFB3261E)
        )
    ) {
        Scaffold(
            containerColor = Canvas,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Canvas),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.SwapHoriz, null, tint = Teal)
                            Spacer(Modifier.width(8.dp))
                            Text(strings.getString(R.string.top_bar_title), fontWeight = FontWeight.Bold)
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    val tabs = listOf(
                        strings.getString(R.string.tab_rules) to Icons.Default.FilterAlt,
                        strings.getString(R.string.tab_logs) to Icons.Default.History,
                        strings.getString(R.string.tab_guide) to Icons.Default.Security
                    )
                    tabs.forEachIndexed { index, entry ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Icon(entry.second, contentDescription = null) },
                            label = { Text(entry.first) }
                        )
                    }
                }
            },
            floatingActionButton = {
                if (tab == 0) {
                    FloatingActionButton(
                        onClick = { editing = null; showEditor = true },
                        containerColor = Teal,
                        contentColor = Color.White
                    ) { Icon(Icons.Default.Add, contentDescription = strings.getString(R.string.fab_add_rule)) }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    0 -> RulesScreen(
                        strings = strings,
                        rules = rules,
                        running = running,
                        notificationAccess = notificationAccess,
                        onOpenNotificationAccess = {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            )
                        },
                        onRunning = { value ->
                            if (!value) {
                                pendingStart = false
                                running = false
                                store.setRunning(false)
                            } else if (rules.none { it.enabled }) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(strings.getString(R.string.add_rule_before_start_message))
                                }
                            } else {
                                val missingPermissions = missingRuntimePermissions(context, rules)
                                if (missingPermissions.isNotEmpty()) {
                                    permission.launch(missingPermissions.toTypedArray())
                                } else if (requiresNotificationAccess(rules) && !notificationAccess) {
                                    pendingStart = true
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                } else {
                                    pendingStart = false
                                    running = true
                                    store.setRunning(true)
                                }
                            }
                        },
                        onEdit = { editing = it; showEditor = true },
                        onToggle = { rule ->
                            persistRules(rules.map {
                                if (it.id == rule.id) it.copy(enabled = !it.enabled) else it
                            })
                        },
                        onDelete = { ruleToDelete = it }
                    )
                    1 -> LogsScreen(store, strings)
                    else -> GuideScreen(strings)
                }
            }
        }

        if (showEditor) {
            RuleEditor(editing, close = { showEditor = false }) { rule ->
                val updated = if (editing == null) {
                    rules + rule
                } else {
                    rules.map { if (it.id == rule.id) rule else it }
                }
                persistRules(updated)
                showEditor = false
            }
        }

        ruleToDelete?.let { rule ->
            AlertDialog(
                onDismissRequest = { ruleToDelete = null },
                title = { Text(strings.getString(R.string.delete_rule_title)) },
                text = { Text(strings.getString(R.string.delete_rule_message, rule.name)) },
                confirmButton = {
                    TextButton(onClick = {
                        persistRules(rules.filterNot { it.id == rule.id })
                        ruleToDelete = null
                    }) { Text(strings.getString(R.string.action_delete), color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { ruleToDelete = null }) {
                        Text(strings.getString(R.string.action_cancel))
                    }
                }
            )
        }
    }
}

@Composable
private fun RulesScreen(
    strings: Resources,
    rules: List<RelayRule>,
    running: Boolean,
    notificationAccess: Boolean,
    onOpenNotificationAccess: () -> Unit,
    onRunning: (Boolean) -> Unit,
    onEdit: (RelayRule) -> Unit,
    onToggle: (RelayRule) -> Unit,
    onDelete: (RelayRule) -> Unit
) {
    val context = LocalContext.current
    val appLabels = remember(context) {
        loadLaunchableApps(context).associate { it.packageName to it.label }
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, top = 12.dp, end = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(
                    containerColor = if (running) Color(0xFFE4F3EF) else Color(0xFFFFF3E8)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    Modifier.padding(horizontal = 18.dp, vertical = 20.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = if (running) Color(0xFFCBE8E0) else Color(0xFFFFE3C9),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                if (running) Icons.Default.CheckCircle else Icons.Default.PauseCircle,
                                contentDescription = null,
                                tint = if (running) Teal else Color(0xFFB85C20),
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (running) strings.getString(R.string.status_running) else strings.getString(R.string.status_stopped),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                            color = Ink
                        )
                        Text(
                            if (running) strings.getString(R.string.status_running_desc)
                            else strings.getString(R.string.status_stopped_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted
                        )
                    }
                    Switch(
                        checked = running,
                        onCheckedChange = onRunning,
                        enabled = rules.any { it.enabled } || running
                    )
                }
            }
        }

        if (rules.any { it.sourceType == SourceType.NOTIFICATION }) item {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(
                    containerColor = if (notificationAccess) {
                        Color(0xFFE8F5E9)
                    } else {
                        Color(0xFFFFF8E1)
                    }
                )
            ) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 14.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (notificationAccess) Icons.Default.NotificationsActive
                        else Icons.Default.NotificationsOff,
                        contentDescription = null,
                        tint = if (notificationAccess) Color(0xFF2E7D32) else Color(0xFF8A6200)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (notificationAccess) {
                                strings.getString(R.string.notification_access_on)
                            } else {
                                strings.getString(R.string.notification_access_off)
                            },
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            strings.getString(R.string.notification_access_desc),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    TextButton(onClick = onOpenNotificationAccess) {
                        Text(strings.getString(R.string.notification_access_action))
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    strings.getString(R.string.rules_section_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    strings.getString(R.string.rules_count_format, rules.count { it.enabled }, rules.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = Teal
                )
            }
        }

        if (rules.isEmpty()) {
            item {
                Card(
                    shape = MaterialTheme.shapes.extraLarge,
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 34.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = Color(0xFFE8F2F0),
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.Rule, null, Modifier.size(32.dp), tint = Teal)
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(strings.getString(R.string.empty_state_title), fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            strings.getString(R.string.empty_state_desc),
                            color = Muted,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }

        items(rules, key = { it.id }) { rule ->
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.name, fontWeight = FontWeight.Bold)
                            Text(
                                strings.getString(
                                    R.string.rule_summary_format,
                                    if (rule.sourceType == SourceType.SMS) {
                                        strings.getString(R.string.source_sms)
                                    } else {
                                        strings.getString(R.string.source_notification)
                                    },
                                    if (rule.targetType == TargetType.SMS) {
                                        strings.getString(R.string.target_sms)
                                    } else {
                                        strings.getString(R.string.target_webhook)
                                    },
                                    maskTarget(rule.target, rule.targetType)
                                ),
                                color = Muted
                            )
                        }
                        Switch(rule.enabled, onCheckedChange = { onToggle(rule) })
                    }
                    if (rule.senderContains.isNotBlank() || rule.bodyContains.isNotBlank()) {
                        Text(
                            listOfNotNull(
                                rule.senderContains.takeIf { it.isNotBlank() }?.let {
                                    if (rule.sourceType == SourceType.NOTIFICATION) {
                                        strings.getString(
                                            R.string.rule_app_label,
                                            appLabels[it]
                                                ?: strings.getString(R.string.unknown_app)
                                        )
                                    } else {
                                        strings.getString(
                                            if (rule.exactSmsSender) {
                                                R.string.rule_phone_label
                                            } else {
                                                R.string.rule_sender_label
                                            },
                                            it
                                        )
                                    }
                                },
                                rule.bodyContains.takeIf { it.isNotBlank() }?.let { strings.getString(R.string.rule_body_label, it) }
                            ).joinToString("  •  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted
                        )
                    }
                    Row(Modifier.align(Alignment.End)) {
                        TextButton(onClick = { onEdit(rule) }) { Text(strings.getString(R.string.action_edit)) }
                        TextButton(onClick = { onDelete(rule) }) {
                            Text(strings.getString(R.string.action_delete), color = Color(0xFFB3261E))
                        }
                    }
                }
            }
        }
    }
}

private fun maskTarget(value: String, type: TargetType): String = when (type) {
    TargetType.SMS -> value.filter(Char::isDigit).takeLast(4).let { "•••• $it" }
    TargetType.WEBHOOK -> runCatching { java.net.URI(value).host }
        .getOrNull()?.let { "https://$it" } ?: "HTTPS webhook"
}

@Composable
private fun RuleEditor(old: RelayRule?, close: () -> Unit, save: (RelayRule) -> Unit) {
    val context = LocalContext.current
    val strings = remember(context) { context.resources }
    var name by remember { mutableStateOf(old?.name ?: "") }
    var sender by remember { mutableStateOf(old?.senderContains ?: "") }
    var specificSmsSender by remember {
        mutableStateOf(old?.sourceType == SourceType.SMS && old.senderContains.isNotBlank())
    }
    var body by remember { mutableStateOf(old?.bodyContains ?: "") }
    var source by remember { mutableStateOf(old?.sourceType ?: SourceType.SMS) }
    var type by remember { mutableStateOf(old?.targetType ?: TargetType.SMS) }
    var target by remember { mutableStateOf(old?.target ?: "") }
    var showAppPicker by remember { mutableStateOf(false) }
    val installedApps = remember(context) { loadLaunchableApps(context) }
    val selectedApp = installedApps.firstOrNull { it.packageName == sender }
    val targetIsValid = when (type) {
        TargetType.SMS -> target.filter(Char::isDigit).length >= 7
        TargetType.WEBHOOK -> runCatching {
            val uri = java.net.URI(target.trim())
            uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()
        }.getOrDefault(false)
    }
    val senderIsValid = source != SourceType.SMS || !specificSmsSender ||
        sender.filter(Char::isDigit).length >= 7
    val candidate = RelayRule(
        id = old?.id ?: "draft",
        name = name.trim(),
        sourceType = source,
        senderContains = if (source == SourceType.SMS && !specificSmsSender) "" else sender.trim(),
        exactSmsSender = source == SourceType.SMS && specificSmsSender,
        bodyContains = body.trim(),
        targetType = type,
        target = target.trim()
    )

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (old == null) strings.getString(R.string.dialog_new_rule) else strings.getString(R.string.dialog_edit_rule)) },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(strings.getString(R.string.field_rule_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(strings.getString(R.string.field_source), fontWeight = FontWeight.SemiBold)
                    Row {
                        FilterChip(
                            source == SourceType.SMS,
                            {
                                if (source != SourceType.SMS) {
                                    sender = ""
                                    specificSmsSender = false
                                }
                                source = SourceType.SMS
                            },
                            label = { Text(strings.getString(R.string.source_sms)) }
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            source == SourceType.NOTIFICATION,
                            {
                                if (source != SourceType.NOTIFICATION) sender = ""
                                specificSmsSender = false
                                source = SourceType.NOTIFICATION
                            },
                            label = { Text(strings.getString(R.string.source_notification)) }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(strings.getString(R.string.field_target_type), fontWeight = FontWeight.SemiBold)
                    Row {
                        FilterChip(
                            type == TargetType.SMS,
                            { type = TargetType.SMS },
                            label = { Text(strings.getString(R.string.target_sms)) }
                        )
                        Spacer(Modifier.width(8.dp))
                        FilterChip(
                            type == TargetType.WEBHOOK,
                            { type = TargetType.WEBHOOK },
                            label = { Text(strings.getString(R.string.target_webhook)) }
                        )
                    }
                    if (source == SourceType.SMS) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            strings.getString(R.string.field_sms_sender_filter),
                            fontWeight = FontWeight.SemiBold
                        )
                        Row {
                            FilterChip(
                                selected = !specificSmsSender,
                                onClick = {
                                    specificSmsSender = false
                                    sender = ""
                                },
                                label = { Text(strings.getString(R.string.sms_sender_all)) }
                            )
                            Spacer(Modifier.width(8.dp))
                            FilterChip(
                                selected = specificSmsSender,
                                onClick = { specificSmsSender = true },
                                label = { Text(strings.getString(R.string.sms_sender_specific)) }
                            )
                        }
                        if (specificSmsSender) {
                            OutlinedTextField(
                                value = sender,
                                onValueChange = { sender = it },
                                label = { Text(strings.getString(R.string.field_sms_sender_number)) },
                                supportingText = {
                                    Text(
                                        if (sender.isBlank() || senderIsValid) {
                                            strings.getString(R.string.field_sms_sender_number_hint)
                                        } else strings.getString(R.string.phone_number_invalid)
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            strings.getString(R.string.field_notification_app),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showAppPicker = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AppIcon(
                                packageName = sender,
                                label = selectedApp?.label
                                    ?: strings.getString(R.string.all_apps),
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Text(
                                    selectedApp?.label
                                        ?: sender.takeIf { it.isNotBlank() }?.let {
                                            strings.getString(R.string.unknown_app)
                                        }
                                        ?: strings.getString(R.string.all_apps)
                                )
                            }
                            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                        }
                    }
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it },
                        label = { Text(strings.getString(R.string.field_body)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = target,
                        onValueChange = { target = it },
                        label = { Text(if (type == TargetType.SMS) strings.getString(R.string.field_sms_target) else strings.getString(R.string.field_webhook_target)) },
                        supportingText = {
                            if (target.isNotBlank() && !targetIsValid) {
                                Text(
                                    strings.getString(
                                        if (type == TargetType.SMS) R.string.phone_number_invalid
                                        else R.string.webhook_url_invalid
                                    ),
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (type == TargetType.SMS) KeyboardType.Phone else KeyboardType.Uri
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    save(
                        RelayRule(
                            id = old?.id ?: UUID.randomUUID().toString(),
                            name = name.trim(),
                            sourceType = source,
                            senderContains = if (
                                source == SourceType.SMS && !specificSmsSender
                            ) "" else sender.trim(),
                            exactSmsSender = source == SourceType.SMS && specificSmsSender,
                            bodyContains = body.trim(),
                            targetType = type,
                            target = target.trim(),
                            enabled = old?.enabled ?: true
                        )
                    )
                },
                enabled = candidate.isValid()
            ) { Text(strings.getString(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(strings.getString(R.string.action_cancel)) } }
    )

    if (showAppPicker) {
        AppPickerDialog(
            apps = installedApps,
            selectedPackage = sender,
            strings = strings,
            onSelect = {
                sender = it.packageName
                showAppPicker = false
            },
            onDismiss = { showAppPicker = false }
        )
    }
}

@Composable
private fun AppPickerDialog(
    apps: List<AppOption>,
    selectedPackage: String,
    strings: Resources,
    onSelect: (AppOption) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val allApps = remember(strings) {
        AppOption(strings.getString(R.string.all_apps), "")
    }
    val filteredApps = remember(apps, query, allApps) {
        val candidates = listOf(allApps) + apps
        if (query.isBlank()) {
            candidates
        } else {
            candidates.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.getString(R.string.select_app_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(strings.getString(R.string.search_apps)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        ListItem(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(app) },
                            headlineContent = { Text(app.label) },
                            leadingContent = {
                                AppIcon(
                                    packageName = app.packageName,
                                    label = app.label,
                                    modifier = Modifier.size(40.dp)
                                )
                            },
                            trailingContent = {
                                RadioButton(
                                    selected = selectedPackage == app.packageName,
                                    onClick = { onSelect(app) }
                                )
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.getString(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun LogsScreen(store: RelayStore, strings: Resources) {
    var logs by remember { mutableStateOf(store.logs()) }
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    strings.getString(R.string.logs_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Ink
                )
                Text(
                    strings.getString(R.string.logs_count_format, logs.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted
                )
            }
            if (logs.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Text(strings.getString(R.string.logs_clear_all), color = MaterialTheme.colorScheme.error)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (logs.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = Color.White)
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 34.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.History, null, tint = Teal, modifier = Modifier.size(38.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(strings.getString(R.string.logs_empty_title), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(strings.getString(R.string.logs_empty_desc), color = Muted)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                items(logs) { log ->
                    Card(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = Color.White)
                    ) {
                        ListItem(
                            headlineContent = { Text(log.ruleName, fontWeight = FontWeight.SemiBold) },
                            supportingContent = {
                                Text(
                                    "${log.sender} · ${SimpleDateFormat("MM/dd HH:mm", Locale.getDefault()).format(Date(log.time))}\n${log.detail}",
                                    color = Muted
                                )
                            },
                            leadingContent = {
                                Icon(
                                    if (log.success) Icons.Default.CheckCircle else Icons.Default.Error,
                                    null,
                                    tint = if (log.success) Teal else MaterialTheme.colorScheme.error
                                )
                            }
                        )
                    }
                }
            }
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(strings.getString(R.string.logs_clear_confirm_title)) },
            text = { Text(strings.getString(R.string.logs_clear_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    store.clearLogs()
                    logs = emptyList()
                    confirmClear = false
                }) { Text(strings.getString(R.string.logs_clear_all), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(strings.getString(R.string.action_cancel)) }
            }
        )
    }
}

@Composable
private fun GuideScreen(strings: Resources) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3CD))
            ) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Warning, null, tint = Color(0xFF8A6200))
                        Spacer(Modifier.width(10.dp))
                        Text(strings.getString(R.string.guide_privacy_title), fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(strings.getString(R.string.guide_privacy_body))
                }
            }
        }
        item {
            Card(shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(18.dp)) {
                    Text(strings.getString(R.string.guide_steps_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text(strings.getString(R.string.guide_steps_body), color = Muted)
                }
            }
        }
        item {
            Card(shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(18.dp)) {
                    Text(strings.getString(R.string.guide_scope_title), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(strings.getString(R.string.guide_scope_body), color = Muted)
                }
            }
        }
    }
}
