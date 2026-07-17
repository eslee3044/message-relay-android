package com.example.messagerelay

import android.Manifest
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
                    title = { Text("메시지 릴레이", fontWeight = FontWeight.Bold) }
                )
            },
            bottomBar = {
                NavigationBar {
                    val tabs = listOf(
                        "규칙" to Icons.Default.FilterAlt,
                        "기록" to Icons.Default.History,
                        "안내" to Icons.Default.Security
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
                    ) { Icon(Icons.Default.Add, contentDescription = "규칙 추가") }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    0 -> RulesScreen(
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
                    1 -> LogsScreen(store)
                    else -> GuideScreen()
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
                            if (running) "자동 전달 작동 중" else "자동 전달 멈춤",
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            if (running) "일치하는 새 문자를 안전하게 전달합니다"
                            else "스위치를 켜면 수신 문자 감지를 시작합니다",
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
                    Text("아직 전달 규칙이 없습니다", fontWeight = FontWeight.Bold)
                    Text("+ 버튼을 눌러 첫 규칙을 만드세요", color = Color.Gray)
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
                                "${if (rule.targetType == TargetType.SMS) "SMS" else "웹훅"} · ${mask(rule.target)}",
                                color = Color.Gray
                            )
                        }
                        Switch(rule.enabled, onCheckedChange = { onToggle(rule) })
                    }
                    if (rule.senderContains.isNotBlank() || rule.bodyContains.isNotBlank()) {
                        Text(
                            listOfNotNull(
                                rule.senderContains.takeIf { it.isNotBlank() }?.let { "발신자: $it" },
                                rule.bodyContains.takeIf { it.isNotBlank() }?.let { "본문: $it" }
                            ).joinToString("  •  "),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Row(Modifier.align(Alignment.End)) {
                        TextButton(onClick = { onEdit(rule) }) { Text("수정") }
                        TextButton(onClick = { onDelete(rule) }) {
                            Text("삭제", color = Color(0xFFB3261E))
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
    var name by remember { mutableStateOf(old?.name ?: "") }
    var sender by remember { mutableStateOf(old?.senderContains ?: "") }
    var body by remember { mutableStateOf(old?.bodyContains ?: "") }
    var type by remember { mutableStateOf(old?.targetType ?: TargetType.SMS) }
    var target by remember { mutableStateOf(old?.target ?: "") }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (old == null) "새 전달 규칙" else "전달 규칙 수정") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    OutlinedTextField(name, { name = it }, label = { Text("규칙 이름") }, singleLine = true)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        FilterChip(type == TargetType.SMS, { type = TargetType.SMS }, label = { Text("SMS") })
                        Spacer(Modifier.width(8.dp))
                        FilterChip(type == TargetType.WEBHOOK, { type = TargetType.WEBHOOK }, label = { Text("웹훅") })
                    }
                    OutlinedTextField(sender, { sender = it }, label = { Text("발신자 포함 (선택)") }, singleLine = true)
                    OutlinedTextField(body, { body = it }, label = { Text("본문 키워드 (선택)") }, singleLine = true)
                    OutlinedTextField(
                        target,
                        { target = it },
                        label = { Text(if (type == TargetType.SMS) "받을 전화번호" else "HTTPS 웹훅 URL") },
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
            ) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = close) { Text("취소") } }
    )
}

@Composable
private fun LogsScreen(store: RelayStore) {
    var logs by remember { mutableStateOf(store.logs()) }
    Column(Modifier.padding(16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "최근 전달 기록",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { store.clearLogs(); logs = emptyList() }) { Text("전체 삭제") }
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
private fun GuideScreen() {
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
                        Text("개인정보 보호", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("본인 소유 기기와 신뢰하는 수신처에만 전달하세요. 인증번호·금융 문자는 민감정보이며, 타인의 요청으로 설치하거나 전달하면 안 됩니다.")
                }
            }
        }
        item { Text("사용 순서", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item {
            Text("1. 규칙 탭에서 받을 대상과 필터를 등록합니다.\n2. 상단 스위치를 켜고 SMS 권한을 허용합니다.\n3. 새 SMS가 조건과 일치하면 자동 전달됩니다.\n4. 기록 탭에서 성공 여부를 확인합니다.")
        }
        item { HorizontalDivider() }
        item { Text("지원 범위", fontWeight = FontWeight.Bold) }
        item {
            Text(
                "현재 버전은 SMS 수신 → SMS 또는 HTTPS 웹훅 전달을 지원합니다. MMS, 알림 접근, 이메일, 텔레그램, 백업은 다음 단계에서 추가할 수 있습니다.",
                color = Color.Gray
            )
        }
    }
}
