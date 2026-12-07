package com.jbecher.vanish

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Mint = Color(0xFF7CF2B0)
private val Amber = Color(0xFFFFC857)
private val Coral = Color(0xFFFF6B6B)
private val Sky = Color(0xFF8AB4F8)
private val Bg = Color(0xFF0E1116)
private val CardBg = Color(0xFF181C23)
private val Dim = Color.White.copy(alpha = .6f)

private val scheme = darkColorScheme(
    primary = Mint, onPrimary = Bg, secondary = Amber, background = Bg, surface = Bg,
    onBackground = Color(0xFFE6EDF3), onSurface = Color(0xFFE6EDF3), onSurfaceVariant = Color(0xFFB4BDC8),
    surfaceVariant = CardBg, surfaceContainer = CardBg, surfaceContainerHigh = CardBg, error = Coral,
)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = scheme) {
                // Root surface: dark background and light text for every screen, setup included.
                Surface(color = Bg, contentColor = Color(0xFFE6EDF3)) { App(vm) }
            }
        }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Brokers("Brokers", Icons.Filled.PersonSearch),
    Companies("Companies", Icons.Filled.Business),
    Checklist("Checklist", Icons.Filled.Checklist),
    Breaches("Breaches", Icons.Filled.Shield),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(vm: MainViewModel) {
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(vm.setupDone) {
        if (vm.setupDone && Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    vm.toast?.let { msg -> LaunchedEffect(msg) { Toast.makeText(context, msg, Toast.LENGTH_LONG).show(); vm.toast = null } }

    if (!vm.setupDone || settings) {
        BackHandler(enabled = vm.setupDone && settings) { settings = false }
        SetupScreen(vm, first = !vm.setupDone, onClose = { settings = false })
        return
    }
    if (about) {
        BackHandler { about = false }
        AboutScreen(onClose = { about = false })
        return
    }

    Scaffold(
        containerColor = Bg,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Vanish", fontWeight = FontWeight.Bold)
                        Text("F*CK DATA BROKERS", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Mint)
                    }
                },
                actions = {
                    IconButton(onClick = { vm.refresh() }) { Icon(Icons.Filled.Refresh, "Refresh") }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Menu") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Settings") },
                                leadingIcon = { Icon(Icons.Filled.Settings, null) },
                                onClick = { menu = false; settings = true },
                            )
                            DropdownMenuItem(
                                text = { Text("About & help") },
                                leadingIcon = { Icon(Icons.Filled.Info, null) },
                                onClick = { menu = false; about = true },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg),
            )
        },
        bottomBar = {
            NavigationBar(containerColor = CardBg) {
                Tab.entries.forEach { t ->
                    val badge = if (t == Tab.Brokers) vm.snapshot?.forms?.size ?: 0 else 0
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = { BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) { Icon(t.icon, t.label) } },
                        label = { Text(t.label, fontSize = 11.sp, maxLines = 1) },
                    )
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            vm.busy?.let { BusyBar(it) }
            vm.error?.let { ErrorBanner(it) { vm.error = null } }
            when (tab) {
                Tab.Home -> HomeScreen(vm) { tab = it }
                Tab.Brokers -> BrokersScreen(vm)
                Tab.Companies -> CompaniesScreen(vm)
                Tab.Checklist -> ChecklistScreen(vm)
                Tab.Breaches -> BreachesScreen(vm)
            }
        }
    }
}

// ---------------------------------------------------------------- shared bits

@Composable
private fun BusyBar(text: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(text, fontSize = 13.sp, color = Mint)
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp), color = Mint, trackColor = CardBg)
    }
}

@Composable
private fun ErrorBanner(text: String, onClose: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(12.dp).background(Coral.copy(alpha = .15f), RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.ErrorOutline, null, tint = Coral)
        Spacer(Modifier.width(10.dp))
        Text(text, Modifier.weight(1f), fontSize = 14.sp)
        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Dismiss") }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .background(CardBg, RoundedCornerShape(16.dp)).padding(16.dp),
    ) {
        if (title.isNotEmpty()) {
            Text(title.uppercase(), fontSize = 12.sp, letterSpacing = 1.sp, color = Color.White.copy(alpha = .55f))
            Spacer(Modifier.height(8.dp))
        }
        content()
    }
}

@Composable
private fun Intro(text: String) = Text(text, Modifier.padding(horizontal = 20.dp, vertical = 10.dp), fontSize = 14.sp, color = Color.White.copy(alpha = .8f))

@Composable
private fun Stat(value: String, label: String, color: Color = Color.White) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
        Text(label, fontSize = 11.sp, color = Dim)
    }
}

private fun stateColor(state: String) = when (state) {
    "done", "no_record" -> Mint
    "refused", "bounced", "id_wall" -> Coral
    "form", "draft" -> Amber
    else -> Sky
}

private val dayFmt = SimpleDateFormat("MMM d, yyyy", Locale.US)
private val timeFmt = SimpleDateFormat("MMM d, h:mm a", Locale.US)
private fun day(epochSeconds: Long) = dayFmt.format(Date(epochSeconds * 1000))

// ---------------------------------------------------------------- Home

@Composable
private fun HomeScreen(vm: MainViewModel, go: (Tab) -> Unit) {
    val snap = vm.snapshot
    val last = vm.history.firstOrNull()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Section("Status") {
            val alarm = last?.needsYou == true
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (alarm) Icons.Filled.Warning else Icons.Filled.CheckCircle, null, tint = if (alarm) Amber else Mint, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    when { last == null -> "Ready for your first run"; alarm -> "Something needs you"; else -> "All handled" },
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                )
            }
            if (last != null) {
                Spacer(Modifier.height(6.dp))
                Text("${if (last.auto) "Scheduled run" else "Run"} ${timeFmt.format(Date(last.time))}: ${last.summary()}", color = Color.White.copy(alpha = .8f), fontSize = 14.sp)
                last.notes.forEach { Text("• $it", fontSize = 13.sp, color = Amber) }
            }
            Spacer(Modifier.height(12.dp))
            Button(onClick = { vm.runNow() }, enabled = vm.busy == null, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Run now")
            }
            Text(
                "Finds brokers, writes letters, sends them from your email, reads replies and chases late ones. " +
                    when (vm.store.schedule) { "daily" -> "Also runs by itself every day."; "weekly" -> "Also runs by itself every week."; else -> "Automatic runs are off." },
                fontSize = 12.sp, color = Dim, modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (snap != null && snap.requests.isNotEmpty()) {
            Section("Progress") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Stat("${snap.brokersKnown}", "brokers known")
                    Stat("${snap.requests.count { it.sentAt > 0 }}", "sent")
                    Stat("${snap.finished}", "deleted", Mint)
                    Stat("${snap.overdue}", "overdue", if (snap.overdue > 0) Amber else Color.White)
                }
                Spacer(Modifier.height(12.dp))
                val total = snap.requests.size.coerceAtLeast(1)
                STATE_WORDS.forEach { (key, words) ->
                    val n = snap.byState[key] ?: 0
                    if (n > 0) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(words, Modifier.weight(1f), fontSize = 14.sp); Text("$n", fontWeight = FontWeight.SemiBold)
                        }
                        LinearProgressIndicator(progress = { n.toFloat() / total }, modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = stateColor(key), trackColor = Color.White.copy(alpha = .08f))
                    }
                }
                Text("A sent letter is not a deletion. \"Deleted\" means the company said so.", fontSize = 12.sp, color = Dim, modifier = Modifier.padding(top = 8.dp))
            }
        }
        if ((snap?.forms?.size ?: 0) > 0) {
            Section("Waiting for you") {
                Text("${snap!!.forms.size} broker(s) only take their own web form.")
                TextButton(onClick = { go(Tab.Brokers) }) { Text("Fill in forms") }
            }
        }
        if ((snap?.copiesAsked ?: 0) > 0) {
            Section("Copies of your data") {
                val got = snap!!.copiesReceived.size
                Text(if (got == 0) "Asked ${snap.copiesAsked} broker(s) for a copy of what they hold on you. Nothing back yet."
                     else "$got of ${snap.copiesAsked} broker(s) sent back what they hold on you.")
                if (got > 0) TextButton(onClick = { go(Tab.Brokers) }) { Text("See them under Brokers › Copies") }
            }
        }
        val openSteps = vm.officialSteps.size + PHONE_CHECKUP.size - vm.ticked.size
        if (openSteps > 0) {
            Section("More you can do") {
                Text("$openSteps free step(s) left on your privacy checklist.")
                TextButton(onClick = { go(Tab.Checklist) }) { Text("Open checklist") }
            }
        }
        if (vm.history.size > 1) {
            Section("Earlier runs") {
                vm.history.drop(1).take(8).forEach {
                    Text("${timeFmt.format(Date(it.time))} · ${it.summary()}", fontSize = 13.sp, color = if (it.error != null) Coral else Dim,
                        modifier = Modifier.padding(vertical = 3.dp))
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- Brokers

@Composable
private fun BrokersScreen(vm: MainViewModel) {
    var view by rememberSaveable { mutableStateOf("letters") }
    val forms = vm.snapshot?.forms?.size ?: 0
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            FilterChip(selected = view == "letters", onClick = { view = "letters" }, label = { Text("Letters") }, modifier = Modifier.padding(end = 8.dp))
            FilterChip(selected = view == "forms", onClick = { view = "forms" }, label = { Text("Forms ($forms)") }, modifier = Modifier.padding(end = 8.dp))
            FilterChip(selected = view == "copies", onClick = { view = "copies" }, label = { Text("Copies (${vm.snapshot?.copiesReceived?.size ?: 0})") })
        }
        when (view) {
            "letters" -> LettersList(vm)
            "forms" -> FormsList(vm)
            else -> CopiesList(vm)
        }
    }
}

@Composable
private fun LettersList(vm: MainViewModel) {
    val snap = vm.snapshot
    if (snap == null || snap.brokerRequests.isEmpty()) {
        Intro("No letters yet. Tap Run now on Home: Vanish downloads the public broker registries and writes to each broker.")
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf("all") }
    var open by remember { mutableStateOf<Request?>(null) }
    val list = snap.brokerRequests
    val counts = list.groupingBy { it.state }.eachCount()
    val shown = list.filter { (filter == "all" || it.state == filter) && (query.isBlank() || it.brokerName.contains(query, true)) }
    OutlinedTextField(
        value = query, onValueChange = { query = it }, singleLine = true,
        leadingIcon = { Icon(Icons.Filled.Search, null) }, placeholder = { Text("Search brokers") },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    )
    Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState())) {
        (listOf("all") + STATE_WORDS.keys.filter { (counts[it] ?: 0) > 0 }).forEach { s ->
            FilterChip(selected = filter == s, onClick = { filter = s },
                label = { Text(if (s == "all") "All ${list.size}" else "${s.replace('_', ' ')} ${counts[s]}") },
                modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(shown, key = { it.ref }) { r ->
            Row(Modifier.fillMaxWidth().clickable { open = r }.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(stateColor(r.state), RoundedCornerShape(5.dp)))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.brokerName, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text((STATE_WORDS[r.state] ?: r.state) + (if (r.dueAt > 0) " · due ${day(r.dueAt)}" else ""),
                        fontSize = 13.sp, color = if (r.overdue) Amber else Dim)
                }
            }
            HorizontalDivider(color = Color.White.copy(alpha = .06f))
        }
    }
    open?.let { r -> LetterDialog(vm, r) { open = null } }
}

@Composable
private fun LetterDialog(vm: MainViewModel, r: Request, onClose: () -> Unit) {
    var pasting by remember { mutableStateOf(false) }
    var reply by remember { mutableStateOf("") }
    var meaning by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            if (pasting && meaning == null) {
                TextButton(onClick = { vm.readReply(r.ref, reply) { meaning = it } }, enabled = reply.isNotBlank() && vm.busy == null) { Text("Read it") }
            } else TextButton(onClick = onClose) { Text("Close") }
        },
        dismissButton = {
            if (!pasting && r.sentAt > 0) TextButton(onClick = { pasting = true }) { Text("Paste their reply") }
            else if (!pasting && r.state == "draft") TextButton(onClick = { vm.skipBroker(r.brokerName); onClose() }) { Text("Never write to them") }
        },
        title = { Text(r.brokerName) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (pasting) {
                    if (meaning != null) {
                        Text(meaning!!, fontSize = 14.sp)
                    } else {
                        Text("Replies to your email are read automatically each run. If one came another way, paste it here with its subject line.", fontSize = 13.sp, color = Dim)
                        OutlinedTextField(reply, { reply = it }, Modifier.fillMaxWidth().heightIn(min = 140.dp).padding(top = 8.dp), placeholder = { Text("Their reply") })
                    }
                    return@Column
                }
                Text("${r.ref} · ${STATE_WORDS[r.state] ?: r.state}", fontSize = 13.sp, color = Mint)
                r.broker?.email?.takeIf { it.isNotBlank() }?.let { Text("To: $it", fontSize = 13.sp) }
                if (r.sentAt > 0) Text("Sent ${day(r.sentAt)}", fontSize = 13.sp)
                if (r.dueAt > 0) Text("Answer due ${day(r.dueAt)}", fontSize = 13.sp)
                CopySection(r)
                if (r.log.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp)); Text("History", fontWeight = FontWeight.SemiBold)
                    r.log.forEach { Text("• $it", fontSize = 13.sp) }
                }
                Spacer(Modifier.height(8.dp))
                Text(r.subject, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(r.body, fontSize = 13.sp)
            }
        },
    )
}

@Composable
private fun FormsList(vm: MainViewModel) {
    val snap = vm.snapshot
    val forms = snap?.forms.orEmpty()
    val uri = LocalUriHandler.current
    val clip = LocalClipboardManager.current
    val context = LocalContext.current
    fun copy(label: String, text: String) {
        clip.setText(AnnotatedString(text)); Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }
    if (forms.isEmpty()) {
        Intro("No forms waiting. Some brokers ignore email and only take their own web form; when Vanish finds one it shows up here.")
        return
    }
    val p = snap?.profile
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Intro("Open each form, choose \"delete\" and \"do not sell or share\", paste your details, do the CAPTCHA and submit. " +
                "Never upload a photo ID: if a form demands one, tap \"Wants ID\" and Vanish switches to email.")
        }
        items(forms, key = { it.ref }) { r ->
            Section(r.brokerName) {
                val url = r.broker?.formUrl.orEmpty()
                if (url.isNotBlank()) {
                    Button(onClick = { runCatching { uri.openUri(url) } }) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null); Spacer(Modifier.width(6.dp)); Text("Open their form")
                    }
                } else Text("No web address on file for this broker.", color = Amber, fontSize = 13.sp)
                Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
                    if (p != null) {
                        AssistChip(onClick = { copy("Name", p.name) }, label = { Text("Name") }, modifier = Modifier.padding(end = 6.dp))
                        AssistChip(onClick = { copy("Email", p.email) }, label = { Text("Email") }, modifier = Modifier.padding(end = 6.dp))
                        if (p.where.isNotBlank()) AssistChip(onClick = { copy("City", p.where) }, label = { Text("City") }, modifier = Modifier.padding(end = 6.dp))
                    }
                    AssistChip(onClick = { copy("Request text", r.body) }, label = { Text("Request text") })
                }
                Row(Modifier.padding(top = 6.dp)) {
                    Button(onClick = { vm.formSubmitted(r.ref) }, enabled = vm.busy == null) { Text("I submitted it") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { vm.formWantsId(r.ref) }, enabled = vm.busy == null) { Text("Wants ID") }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Companies

@Composable
private fun CompaniesScreen(vm: MainViewModel) {
    val uri = LocalUriHandler.current
    var query by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Company?>(null) }
    val shown = vm.companies.filter { query.isBlank() || it.name.contains(query, true) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Intro("Social media, shopping and big tech. Nothing is sent to these unless you choose a company. " +
                "A letter asks them to delete what they hold and stop selling it; your account stays unless you ask for that too.")
            OutlinedTextField(query, { query = it }, singleLine = true, leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text("Search companies") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        }
        items(shown, key = { it.key }) { c ->
            Section("") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                    if (c.state.isNotBlank()) Text(STATE_WORDS[c.state] ?: c.state, fontSize = 12.sp, color = stateColor(c.state))
                }
                Row(Modifier.padding(top = 6.dp).horizontalScroll(rememberScrollState())) {
                    if (c.privacyPage.isNotBlank()) AssistChip(onClick = { runCatching { uri.openUri(c.privacyPage) } }, label = { Text("Privacy page") }, modifier = Modifier.padding(end = 6.dp))
                    if (c.exportUrl.isNotBlank()) AssistChip(onClick = { runCatching { uri.openUri(c.exportUrl) } }, label = { Text("Download my data") }, modifier = Modifier.padding(end = 6.dp))
                    if (c.deleteUrl.isNotBlank()) AssistChip(onClick = { runCatching { uri.openUri(c.deleteUrl) } }, label = { Text("Delete my account") })
                }
                if (c.ref.isBlank()) {
                    if (c.email.isNotBlank()) TextButton(onClick = { confirm = c }, enabled = vm.busy == null) { Text("Send a deletion letter") }
                    else Text("No privacy email published; use their privacy page.", fontSize = 12.sp, color = Dim)
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    confirm?.let { c ->
        var everything by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Letter to ${c.name}") },
            text = {
                Column {
                    Text("Asks ${c.name} to delete the personal data they hold about you and stop selling or sharing it. It goes out with the next run.")
                    Row(Modifier.padding(top = 12.dp).clickable { everything = !everything }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(everything, { everything = it })
                        Text("Also close my account and delete everything. Download your data first; this can't be undone.", fontSize = 13.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.companyLetter(c, everything); confirm = null }) { Text("Write letter") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

// ---------------------------------------------------------------- Checklist

@Composable
private fun ChecklistScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    LazyColumn(Modifier.fillMaxSize()) {
        if (vm.officialSteps.isNotEmpty()) {
            item { Text("FREE OFFICIAL STEPS WHERE YOU LIVE", Modifier.padding(start = 20.dp, top = 12.dp), fontSize = 12.sp, letterSpacing = 1.sp, color = Dim) }
            items(vm.officialSteps, key = { "o:$it" }) { step ->
                val id = "official:" + step.hashCode()
                val (text, link) = splitLink(step)
                CheckRow(done = id in vm.ticked, onTick = { vm.toggleTick(id) }, title = text, why = null,
                    button = link?.let { l -> { runCatching { uri.openUri(l) }; Unit } })
            }
        }
        item { Text("PHONE PRIVACY CHECKUP", Modifier.padding(start = 20.dp, top = 16.dp), fontSize = 12.sp, letterSpacing = 1.sp, color = Dim) }
        items(PHONE_CHECKUP, key = { it.id }) { step ->
            CheckRow(done = "phone:${step.id}" in vm.ticked, onTick = { vm.toggleTick("phone:${step.id}") }, title = step.title, why = step.why,
                button = { openStep(context, step) })
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun CheckRow(done: Boolean, onTick: () -> Unit, title: String, why: String?, button: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Checkbox(done, { onTick() })
        Column(Modifier.weight(1f).padding(top = 12.dp)) {
            Text(title, fontWeight = if (why != null) FontWeight.Medium else FontWeight.Normal, fontSize = 14.sp,
                color = if (done) Dim else Color.White)
            if (why != null) Text(why, fontSize = 13.sp, color = Dim)
            if (button != null && !done) TextButton(onClick = button, contentPadding = PaddingValues(0.dp)) { Text("Open") }
        }
    }
}

// ---------------------------------------------------------------- Breaches

@Composable
private fun BreachesScreen(vm: MainViewModel) {
    var extra by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val emails = listOfNotNull(vm.snapshot?.profile?.email, vm.snapshot?.profile?.email2).filter { it.isNotBlank() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        Section("Your emails in data breaches") {
            Text("Checks ${if (emails.isEmpty()) "an email" else emails.joinToString()} against known breaches using XposedOrNot's free service (the address is sent to them).", fontSize = 14.sp)
            OutlinedTextField(extra, { extra = it }, label = { Text("Other emails to check (optional)") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Button(onClick = { vm.checkBreaches(extra) }, enabled = vm.busy == null, modifier = Modifier.padding(top = 8.dp)) { Text("Check now") }
            vm.breaches?.forEach { (email, names) ->
                Spacer(Modifier.height(10.dp))
                Text(email, fontWeight = FontWeight.SemiBold)
                if (names.isEmpty()) Text("Not found in any known breach.", color = Mint, fontSize = 14.sp)
                else {
                    Text("Found in ${names.size} breach(es). Change the password on these sites, and anywhere you reused it:", color = Amber, fontSize = 14.sp)
                    Text(names.joinToString(", "), fontSize = 13.sp)
                }
            }
            if (vm.store.breachWatch) Text("Vanish re-checks about once a week and notifies you of new breaches.", fontSize = 12.sp, color = Dim, modifier = Modifier.padding(top = 8.dp))
        }
        Section("Is a password leaked?") {
            Text("Checked with Have I Been Pwned. Your password never leaves the phone: only the first 5 characters of its fingerprint (hash) are sent.", fontSize = 14.sp)
            OutlinedTextField(password, { password = it; vm.clearPasswordResult() }, label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Button(onClick = { vm.checkPassword(password) }, enabled = password.isNotEmpty() && vm.busy == null, modifier = Modifier.padding(top = 8.dp)) { Text("Check password") }
            vm.passwordResult?.let { Text(it, color = if (it.startsWith("Found")) Coral else Mint, modifier = Modifier.padding(top = 8.dp)) }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------- Setup / Settings

@Composable
private fun SetupScreen(vm: MainViewModel, first: Boolean, onClose: () -> Unit) {
    val uri = LocalUriHandler.current
    val p = vm.snapshot?.profile
    var name by rememberSaveable { mutableStateOf(p?.name ?: "") }
    var email by rememberSaveable { mutableStateOf(p?.email ?: "") }
    var email2 by rememberSaveable { mutableStateOf(p?.email2 ?: "") }
    var city by rememberSaveable { mutableStateOf(p?.city ?: "") }
    var region by rememberSaveable { mutableStateOf(p?.region ?: "") }
    var country by rememberSaveable { mutableStateOf(p?.country?.ifBlank { null } ?: "United States") }
    var place by rememberSaveable { mutableStateOf(p?.place?.ifBlank { null } ?: "us_other") }
    var password by rememberSaveable { mutableStateOf("") }
    var smtp by rememberSaveable { mutableStateOf(vm.store.smtpHost) }
    var limit by rememberSaveable { mutableStateOf(vm.store.limit.toString()) }
    var schedule by rememberSaveable { mutableStateOf(vm.store.schedule) }
    var watch by rememberSaveable { mutableStateOf(vm.store.breachWatch) }
    var askCopy by rememberSaveable { mutableStateOf(vm.store.askCopy) }
    var confirmWipe by remember { mutableStateOf(false) }
    val hasPassword = vm.store.mailPassword.isNotBlank()

    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (first) "Welcome to Vanish" else "Settings", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (!first) IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
        }
        if (first) Text("F*CK DATA BROKERS", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Mint)
        vm.busy?.let { BusyBar(it) }
        vm.error?.let { ErrorBanner(it) { vm.error = null } }
        Text(
            "Vanish asks data brokers and companies to delete what they hold about you, using the privacy law where you live. " +
                "Everything stays on this phone. Letters go out from your own email, so brokers reply to you.",
            fontSize = 14.sp, color = Color.White.copy(alpha = .8f), modifier = Modifier.padding(vertical = 8.dp),
        )
        Text("ABOUT YOU", fontSize = 12.sp, letterSpacing = 1.sp, color = Dim, modifier = Modifier.padding(top = 8.dp))
        Text("Brokers get your name, email and city, nothing else.", fontSize = 12.sp, color = Dim)
        Field(name, { name = it }, "Full legal name")
        Field(email, { email = it }, "Your email (letters are sent from it)", KeyboardType.Email)
        Field(email2, { email2 = it }, "Another email brokers may have (optional)", KeyboardType.Email)
        Field(city, { city = it }, "City")
        Field(region, { region = it }, "State or province")
        Field(country, { country = it }, "Country")

        Text("WHICH LAW APPLIES", fontSize = 12.sp, letterSpacing = 1.sp, color = Dim, modifier = Modifier.padding(top = 16.dp))
        vm.places.forEach { (key, label) ->
            Row(Modifier.fillMaxWidth().selectable(place == key, onClick = { place = key }).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(place == key, { place = key }); Text(label)
            }
        }

        Text("SENDING", fontSize = 12.sp, letterSpacing = 1.sp, color = Dim, modifier = Modifier.padding(top = 16.dp))
        Text(
            "Vanish needs an app password for your email: a separate password just for Vanish, not your normal one. " +
                "Gmail: turn on 2-Step Verification, then create one at the link below. It's stored encrypted on this phone only.",
            fontSize = 13.sp, color = Color.White.copy(alpha = .8f),
        )
        TextButton(onClick = { runCatching { uri.openUri("https://myaccount.google.com/apppasswords") } }) { Text("Create a Gmail app password") }
        OutlinedTextField(
            password, { password = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
            label = { Text(if (hasPassword) "New app password (empty = keep current)" else "Email app password") },
            modifier = Modifier.fillMaxWidth(),
        )
        Field(smtp, { smtp = it }, "Mail server (only if not Gmail, Outlook, Yahoo, iCloud…)")
        Field(limit, { limit = it.filter(Char::isDigit).take(3) }, "New letters per run", KeyboardType.Number)

        Text("AUTOMATIC RUNS", fontSize = 12.sp, letterSpacing = 1.sp, color = Dim, modifier = Modifier.padding(top = 16.dp))
        listOf("weekly" to "Every week (recommended)", "daily" to "Every day", "off" to "Off, I'll tap Run now").forEach { (key, label) ->
            Row(Modifier.fillMaxWidth().selectable(schedule == key, onClick = { schedule = key }), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(schedule == key, { schedule = key }); Text(label)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Watch for new data breaches")
                Text("Checks your emails about once a week", fontSize = 12.sp, color = Dim)
            }
            Switch(watch, { watch = it })
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ask for a copy of my data first")
                Text("Each broker is asked to send what it holds on you before deleting it", fontSize = 12.sp, color = Dim)
            }
            Switch(askCopy, { askCopy = it })
        }
        Button(
            onClick = {
                vm.saveSetup(name, email, email2, city, region, country, place, password, smtp, limit.toIntOrNull() ?: 25, schedule, watch, askCopy)
                password = ""
                if (!first) onClose()
            },
            enabled = name.isNotBlank() && email.contains("@") && (hasPassword || password.isNotBlank()) && vm.busy == null,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text(if (first) "Start" else "Save") }

        if (!first) {
            OutlinedButton(
                onClick = { vm.testMail() }, enabled = vm.busy == null,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) { Text(if (vm.busy?.startsWith("Testing") == true) "Testing…" else "Test email connection") }
            Text("Signs in to your mailbox with the saved password and sends nothing. Save changes first.", fontSize = 12.sp, color = Dim)
            vm.mailTestResult?.let { result ->
                AlertDialog(
                    onDismissRequest = { vm.mailTestResult = null },
                    confirmButton = { TextButton(onClick = { vm.mailTestResult = null }) { Text("OK") } },
                    title = { Text("Email connection") },
                    text = { Text(result, modifier = Modifier.verticalScroll(rememberScrollState())) },
                )
            }
            TextButton(onClick = { confirmWipe = true }, modifier = Modifier.padding(top = 24.dp)) { Text("Delete all Vanish data from this phone", color = Coral) }
        }
        Text("Version ${appVersion()}", fontSize = 12.sp, color = Color.White.copy(alpha = .4f), modifier = Modifier.padding(top = 12.dp))
    }
    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Delete everything?") },
            text = { Text("Removes your details, every letter and its history, and the app password from this phone. Letters already sent stay sent.") },
            confirmButton = { TextButton(onClick = { vm.wipeEverything(); confirmWipe = false; onClose() }) { Text("Delete", color = Coral) } },
            dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
}

@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
}

// ---------------------------------------------------------------- About & help

private const val HARBOR_URL = "https://jbecher728.github.io/Harbor/"
private const val SOURCE_URL = "https://github.com/jbecher728/Vanish-Data"

private val HOW_IT_WORKS = listOf(
    "Finds the brokers" to "Vanish keeps a list of data brokers from public registries (California's broker registry and others), plus big companies like Google, Meta and Amazon.",
    "Writes the letters" to "Each broker gets a deletion and opt-out letter that quotes the privacy law where you live. It gives them only your name, email and city.",
    "Sends them from your email" to "Letters go out from your own mailbox, a few at a time, so replies come straight back to you.",
    "Reads the replies" to "Vanish reads only mail carrying its reference codes, works out what each broker said, and writes the answer when one is needed.",
    "Chases late brokers" to "Brokers usually have 30 to 45 days to answer. Late ones get a reminder, then a final notice, and Vanish tells you where to complain about any that refuse.",
    "Runs on its own" to "Weekly or daily, as set in Settings. Everything it knows about you stays on this phone.",
)

private val FAQS = listOf(
    "What do I need to set it up?" to
        "Your name, email, city and state, plus an app password for your email. An app password is a separate password just for Vanish: it can send and read mail but can't change your account, and you can delete it any time.",
    "Google says app passwords are \"not available for your account\"" to
        "Turn on 2-Step Verification first: Google Account → Security & sign-in → 2-Step Verification. Then open myaccount.google.com/apppasswords again. If 2-Step Verification is already on, add a phone number as a method; app passwords don't work when security keys are the only method.",
    "It says the mail server hung up at sign-in" to
        "Gmail does that when the password is wrong. Make a new app password while signed in to the same Gmail account, paste it in Settings, tap Save, then Settings → Test email connection.",
    "Should I give Vanish my normal Gmail password?" to
        "No, never. Use an app password. It's stored encrypted on this phone and only ever sent to your own mail provider.",
    "I use an address like me+vanish@gmail.com" to
        "That's fine. Vanish signs in with the plain address and still sends from the +vanish one, so replies are easy to filter.",
    "Can I see what brokers have on me?" to
        "Yes. Vanish asks each broker for a copy of what it holds before deleting it (turn this off in Settings). Files they email back are saved under Brokers › Copies, on this phone only. Brokers in states without a privacy law don't have to answer this part, though many do. Some ask you to prove who you are first; never send an ID.",
    "Some brokers say \"use our web form\"" to
        "They show up under Brokers → Forms. Open the form, use the copy buttons for your details, submit it, then tap \"I submitted it\".",
    "A broker wants a photo ID" to
        "Don't send one. Tap \"Wants ID\" on that form and Vanish carries on by email, or tells you where to complain.",
    "Does a sent letter mean my data is gone?" to
        "No. \"Deleted\" only appears once a broker says so. Many re-collect data later, so Vanish asks again after a while.",
    "Automatic runs seem late" to
        "Android delays background work to save battery. Opening Vanish or tapping Run now always works. Battery settings → Vanish → Unrestricted makes scheduled runs more reliable.",
    "What leaves my phone?" to
        "Letters to brokers (your name, email and city), your mail sign-in to your own provider, your email addresses to XposedOrNot for breach checks, and the first 5 characters of a scrambled password when you check one. Nothing goes to me or any Vanish server; there isn't one.",
    "How do I get updates?" to
        "Download the newest APK from Releases on GitHub and install it over this one. Your data and settings stay.",
    "How do I remove everything?" to
        "Settings → Delete all Vanish data from this phone, or uninstall the app.",
)

@Composable
private fun AboutScreen(onClose: () -> Unit) {
    val uri = LocalUriHandler.current
    var open by rememberSaveable { mutableStateOf(-1) }
    Column(
        Modifier.fillMaxSize().background(Bg).systemBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("About Vanish", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
        }
        Text("F*CK DATA BROKERS", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Mint)
        Text(
            "Vanish gets your personal information out of the hands of data brokers: companies that collect your name, address, " +
                "phone, relatives and habits, and sell them. It asks each one, in writing and under the law, to delete what it holds and " +
                "stop selling it, then keeps after them until they answer.",
            fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            "It also covers big companies, free official steps like do-not-call lists and credit freezes, breach alerts, and a phone privacy checkup.",
            fontSize = 14.sp, color = Color.White.copy(alpha = .8f), modifier = Modifier.padding(top = 10.dp),
        )

        Text("HOW IT WORKS", fontSize = 12.sp, letterSpacing = 1.sp, color = Dim, modifier = Modifier.padding(top = 24.dp, bottom = 4.dp))
        HOW_IT_WORKS.forEachIndexed { i, (title, text) ->
            Row(Modifier.padding(vertical = 8.dp)) {
                Box(Modifier.size(28.dp).background(Mint.copy(alpha = .15f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", color = Mint, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, fontWeight = FontWeight.SemiBold)
                    Text(text, fontSize = 14.sp, color = Color.White.copy(alpha = .75f))
                }
            }
        }

        Text("FAQ", fontSize = 12.sp, letterSpacing = 1.sp, color = Dim, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
        FAQS.forEachIndexed { i, (q, a) ->
            Column(
                Modifier.fillMaxWidth().padding(vertical = 4.dp).background(CardBg, RoundedCornerShape(12.dp))
                    .clickable { open = if (open == i) -1 else i }.padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(q, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    Icon(if (open == i) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open == i) "Hide answer" else "Show answer", tint = Dim)
                }
                if (open == i) Text(a, fontSize = 14.sp, color = Color.White.copy(alpha = .8f), modifier = Modifier.padding(top = 8.dp))
            }
        }

        Text("MORE FROM THE MAKER", fontSize = 12.sp, letterSpacing = 1.sp, color = Dim, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
        Text("Vanish is made by Jay. See the other apps he's built on Harbor.", fontSize = 14.sp, color = Color.White.copy(alpha = .8f))
        Button(onClick = { runCatching { uri.openUri(HARBOR_URL) } }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
            Text("Visit Harbor")
        }
        OutlinedButton(onClick = { runCatching { uri.openUri(SOURCE_URL) } }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Text("Source code and updates on GitHub")
        }

        Text(
            "Built on fuck_data_brokers (MIT licence). Breach checks use XposedOrNot and Have I Been Pwned's Pwned Passwords. " +
                "Vanish is not legal advice.",
            fontSize = 12.sp, color = Dim, modifier = Modifier.padding(top = 24.dp),
        )
        Text("Version ${appVersion()}", fontSize = 12.sp, color = Dim, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    }
}


// ---------------------------------------------------------------- copies of your data

private fun copyFile(context: android.content.Context, f: CopyFile): java.io.File? =
    java.io.File(f.path).takeIf { it.exists() }

private fun openCopy(context: android.content.Context, f: CopyFile, share: Boolean) {
    val file = copyFile(context, f) ?: run { Toast.makeText(context, "That file is gone.", Toast.LENGTH_SHORT).show(); return }
    val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val type = f.type.ifBlank { "*/*" }
    val intent = if (share) android.content.Intent(android.content.Intent.ACTION_SEND).setType(type).putExtra(android.content.Intent.EXTRA_STREAM, uri)
                 else android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, type)
    intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(android.content.Intent.createChooser(intent, if (share) "Share" else "Open with")) }
        .onFailure { Toast.makeText(context, "No app here can open that file.", Toast.LENGTH_SHORT).show() }
}

private fun sizeWords(bytes: Long) = when {
    bytes >= 1_048_576 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes bytes"
}

/** In a letter's popup: whether a copy was asked for, and whatever came back. */
@Composable
private fun CopySection(r: Request) {
    if (r.copy.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    Text("Copy of your data", fontWeight = FontWeight.SemiBold)
    if (r.copies.isEmpty()) {
        Text("Asked for. Nothing back yet.", fontSize = 13.sp, color = Dim)
        return
    }
    CopyItems(r.copies)
}

@Composable
private fun CopyItems(items: List<CopyItem>) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var link by remember { mutableStateOf<String?>(null) }
    items.forEach { item ->
        item.files.forEach { f ->
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Description, null, tint = Mint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sizeWords(f.size), fontSize = 11.sp, color = Dim)
                }
                TextButton(onClick = { openCopy(context, f, share = false) }) { Text("Open") }
                IconButton(onClick = { openCopy(context, f, share = true) }) { Icon(Icons.Filled.Share, "Share ${f.name}") }
            }
        }
        item.links.forEach { url ->
            TextButton(onClick = { link = url }, contentPadding = PaddingValues(0.dp)) {
                Text(url, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    link?.let { url ->
        AlertDialog(
            onDismissRequest = { link = null },
            confirmButton = { TextButton(onClick = { runCatching { uri.openUri(url) }; link = null }) { Text("Open it") } },
            dismissButton = { TextButton(onClick = { link = null }) { Text("Cancel") } },
            title = { Text("Open this link?") },
            text = { Text("$url\n\nOnly open it if it goes to the broker's own website. Never enter a password or upload an ID there.") },
        )
    }
}

/** Brokers › Copies: every broker that sent your data back. */
@Composable
private fun CopiesList(vm: MainViewModel) {
    val snap = vm.snapshot ?: return
    val got = snap.copiesReceived
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Intro(
                if (got.isEmpty()) "Nothing back yet. ${snap.copiesAsked} broker(s) were asked for a copy of what they hold on you; " +
                    "what they send by email is saved here, on this phone only."
                else "What brokers sent back about you, saved on this phone only. Files are theirs as sent: open them with care."
            )
        }
        items(got, key = { it.ref }) { r ->
            Section(r.brokerName) { CopyItems(r.copies) }
        }
    }
}
