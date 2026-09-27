package com.example.messagerelay

import android.Manifest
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RelayApp(RelayStore(this)) }
    }
}

private val Blue = Color(0xFF315CEA)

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
    val lifecycleOwner = LocalLifecycleOwner.current
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val smsPermissionsGranted = result.values.all { it }
        if (!smsPermissionsGranted) {
            running = false
            store.setRunning(false)
        } else if (requiresNotificationAccess(rules) && !notificationAccess) {
            pendingStart = true
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        } else {
            pendingStart = false
            running = true
            store.setRunning(true)
        }
    }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationAccess =
                    NotificationManagerCompat.getEnabledListenerPackages(context)
                        .contains(context.packageName)
                if (pendingStart && notificationAccess) {
                    pendingStart = false
                    running = true
                    store.setRunning(true)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Blue,
            background = Color(0xFFF7F8FC),
            surface = Color.White
        )
    ) {
        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = { Text(strings.getString(R.string.top_bar_title), fontWeight = FontWeight.Bold) }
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
                        containerColor = Blue,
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
                                running = false
                                store.setRunning(false)
                            } else {
                                val requiredPermissions = requiredRuntimePermissions(rules)
                                val missingPermissions = requiredPermissions.filter {
                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                        context,
                                        it
                                    ) != PackageManager.PERMISSION_GRANTED
                                }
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
                            rules = rules.map {
                                if (it.id == rule.id) it.copy(enabled = !it.enabled) else it
                            }
                            store.saveRules(rules)
                        },
                        onDelete = { rule ->
                            rules = rules.filterNot { it.id == rule.id }
                            store.saveRules(rules)
                        }
                    )
                    1 -> LogsScreen(store, strings)
                    else -> GuideScreen(strings)
                }
            }
        }

        if (showEditor) {
            RuleEditor(editing, close = { showEditor = false }) { rule ->
                rules = if (editing == null) {
                    rules + rule
                } else {
                    rules.map { if (it.id == rule.id) rule else it }
                }
                store.saveRules(rules)
                showEditor = false
            }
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
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (running) Color(0xFFE9EFFF) else Color(0xFFFFF2E8)
                )
            ) {
                Row(
                    Modifier.padding(20.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (running) Icons.Default.CheckCircle else Icons.Default.PauseCircle,
                        contentDescription = null,
                        tint = if (running) Blue else Color(0xFFE87524)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (running) strings.getString(R.string.status_running) else strings.getString(R.string.status_stopped),
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (running) strings.getString(R.string.status_running_desc)
                            else strings.getString(R.string.status_stopped_desc),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(checked = running, onCheckedChange = onRunning)
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (notificationAccess) {
                        Color(0xFFE8F5E9)
                    } else {
                        Color(0xFFFFF8E1)
                    }
                )
            ) {
                Row(
                    Modifier.padding(16.dp).fillMaxWidth(),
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

        if (rules.isEmpty()) {
            item {
                Column(
                    Modifier.fillParentMaxSize(.65f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.AutoMirrored.Filled.Rule, null, Modifier.size(54.dp), tint = Color.Gray)
                    Spacer(Modifier.height(12.dp))
                    Text(strings.getString(R.string.empty_state_title), fontWeight = FontWeight.Bold)
                    Text(strings.getString(R.string.empty_state_desc), color = Color.Gray)
                }
            }
        }

        items(rules, key = { it.id }) { rule ->
            Card {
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
                                    mask(rule.target)
                                ),
                                color = Color.Gray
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
                            style = MaterialTheme.typography.bodySmall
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

private fun mask(value: String) =
    if (value.length < 8) value else value.take(5) + "•••" + value.takeLast(4)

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

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (old == null) strings.getString(R.string.dialog_new_rule) else strings.getString(R.string.dialog_edit_rule)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    OutlinedTextField(name, { name = it }, label = { Text(strings.getString(R.string.field_rule_name)) }, singleLine = true)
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
                                sender,
                                { sender = it },
                                label = { Text(strings.getString(R.string.field_sms_sender_number)) },
                                supportingText = {
                                    Text(strings.getString(R.string.field_sms_sender_number_hint))
                                },
                                singleLine = true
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
                    OutlinedTextField(body, { body = it }, label = { Text(strings.getString(R.string.field_body)) }, singleLine = true)
                    OutlinedTextField(
                        target,
                        { target = it },
                        label = { Text(if (type == TargetType.SMS) strings.getString(R.string.field_sms_target) else strings.getString(R.string.field_webhook_target)) },
                        singleLine = true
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
                enabled = name.isNotBlank() && target.isNotBlank() &&
                    (source != SourceType.SMS || !specificSmsSender || sender.isNotBlank()) &&
                    (type != TargetType.WEBHOOK || target.startsWith("https://"))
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
    Column(Modifier.padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                strings.getString(R.string.logs_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { store.clearLogs(); logs = emptyList() }) { Text(strings.getString(R.string.logs_clear_all)) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(logs) { log ->
                ListItem(
                    headlineContent = { Text(log.ruleName) },
                    supportingContent = {
                        Text(
                            "${log.sender} · ${SimpleDateFormat("MM/dd HH:mm", Locale.KOREA).format(Date(log.time))}\n${log.detail}"
                        )
                    },
                    leadingContent = {
                        Icon(
                            if (log.success) Icons.Default.CheckCircle else Icons.Default.Error,
                            null,
                            tint = if (log.success) Color(0xFF2E7D32) else Color(0xFFB3261E)
                        )
                    }
                )
            }
        }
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
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3CD))) {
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
        item { Text(strings.getString(R.string.guide_steps_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item {
            Text(strings.getString(R.string.guide_steps_body))
        }
        item { HorizontalDivider() }
        item { Text(strings.getString(R.string.guide_scope_title), fontWeight = FontWeight.Bold) }
        item {
            Text(
                strings.getString(R.string.guide_scope_body),
                color = Color.Gray
            )
        }
    }
}
