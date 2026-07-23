package com.example.messagerelay

import android.Manifest
import android.content.res.Resources
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RelayApp(RelayStore(this)) }
    }
}

private val Blue = Color(0xFF315CEA)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RelayApp(store: RelayStore) {
    val context = LocalContext.current
    val strings = remember(context) { context.resources }
    var tab by remember { mutableIntStateOf(0) }
    var rules by remember { mutableStateOf(store.rules()) }
    var running by remember { mutableStateOf(store.isRunning()) }
    var editing by remember { mutableStateOf<RelayRule?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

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
                        onRunning = { value ->
                            if (value) {
                                permission.launch(
                                    arrayOf(
                                        Manifest.permission.RECEIVE_SMS,
                                        Manifest.permission.READ_SMS,
                                        Manifest.permission.SEND_SMS
                                    )
                                )
                            }
                            running = value
                            store.setRunning(value)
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
    onRunning: (Boolean) -> Unit,
    onEdit: (RelayRule) -> Unit,
    onToggle: (RelayRule) -> Unit,
    onDelete: (RelayRule) -> Unit
) {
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

        if (rules.isEmpty()) {
            item {
                Column(
                    Modifier.fillParentMaxSize(.65f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Rule, null, Modifier.size(54.dp), tint = Color.Gray)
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
                                    R.string.rule_target_format,
                                    if (rule.targetType == TargetType.SMS) strings.getString(R.string.sms_label) else "웹훅",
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
                                rule.senderContains.takeIf { it.isNotBlank() }?.let { strings.getString(R.string.rule_sender_label, it) },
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
    var body by remember { mutableStateOf(old?.bodyContains ?: "") }
    var type by remember { mutableStateOf(old?.targetType ?: TargetType.SMS) }
    var target by remember { mutableStateOf(old?.target ?: "") }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (old == null) strings.getString(R.string.dialog_new_rule) else strings.getString(R.string.dialog_edit_rule)) },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    OutlinedTextField(name, { name = it }, label = { Text(strings.getString(R.string.field_rule_name)) }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        FilterChip(type == TargetType.SMS, { type = TargetType.SMS }, label = { Text(strings.getString(R.string.sms_label)) })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(type == TargetType.WEBHOOK, { type = TargetType.WEBHOOK }, label = { Text("웹훅") })
                    }
                    OutlinedTextField(sender, { sender = it }, label = { Text(strings.getString(R.string.field_sender)) }, singleLine = true)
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
                            old?.id ?: UUID.randomUUID().toString(),
                            name.trim(), sender.trim(), body.trim(), type, target.trim(),
                            old?.enabled ?: true
                        )
                    )
                },
                enabled = name.isNotBlank() && target.isNotBlank() &&
                    (type != TargetType.WEBHOOK || target.startsWith("https://"))
            ) { Text(strings.getString(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(strings.getString(R.string.action_cancel)) } }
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
