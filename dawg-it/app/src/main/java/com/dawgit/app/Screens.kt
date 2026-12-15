package com.dawgit.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

@Composable
fun Root(vm: GameVM) {
    val r = vm.room
    BackHandler(enabled = r != null || vm.nav.size > 1) {
        if (r != null) vm.confirmLeave = true else vm.back()
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (r != null) {
            RoomRouter(vm, r)
        } else {
            when (vm.route) {
                Route.Splash -> SplashScreen()
                Route.Login -> LoginScreen(vm)
                Route.Home -> HomeScreen(vm)
                Route.Create -> CreateScreen(vm)
                Route.Join -> JoinScreen(vm)
                Route.Leaderboard -> LeaderboardScreen(vm)
                Route.Profile -> ProfileScreen(vm)
                Route.Friends -> FriendsScreen(vm)
                Route.Settings -> SettingsScreen(vm)
                Route.Admin -> AdminScreen(vm)
            }
        }
        if (vm.busy) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = {}), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
    if (vm.confirmLeave) {
        AlertDialog(
            onDismissRequest = { vm.confirmLeave = false },
            confirmButton = { TextButton(onClick = { vm.confirmLeave = false; vm.leave() }) { Text("Leave") } },
            dismissButton = { TextButton(onClick = { vm.confirmLeave = false }) { Text("Stay") } },
            title = { Text("Leave room?") },
            text = { Text("You will leave the current game.") }
        )
    }
}

@Composable
fun RoomRouter(vm: GameVM, r: GState) {
    when (r.status) {
        "lobby" -> LobbyScreen(vm, r)
        "drawing" -> if (r.meSubmitted) WaitScreen(vm, r, "Waiting for artists...", true) else DrawScreen(vm, r)
        "voting" -> if (r.meVoted || r.gallery.none { !it.mine }) WaitScreen(vm, r, "Waiting for votes...", false) else VoteScreen(vm, r)
        else -> ResultsScreen(vm, r)
    }
}

@Composable
fun SplashScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("\uD83C\uDFA8", fontSize = 64.sp)
            Text("DAWG IT", fontSize = 44.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            Text("draw. vote. flex.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun LoginScreen(vm: GameVM) {
    var mail by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    Page("Welcome to DAWG IT", null) {
        Text("Draw the same picture as your friends, then vote on who nailed it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer16()
        BigButton("Play as guest", color = MaterialTheme.colorScheme.secondary) { vm.guest() }
        Text("Guests can link an email later and keep their stats.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        Spacer16()
        Panel {
            Field(mail, { mail = it }, "Email")
            Spacer8()
            Field(pw, { pw = it }, "Password")
            Spacer8()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Sign in", selected = true, modifier = Modifier.weight(1f).clickable(enabled = false, onClick = {}), onClick = { vm.signIn(mail, pw) })
                Pill("Create account", modifier = Modifier.weight(1f), onClick = { vm.signUp(mail, pw) })
            }
        }
    }
}

@Composable
fun HomeScreen(vm: GameVM) {
    val p = vm.prof
    val st = vm.stats
    LaunchedEffect(Unit) {
        vm.loadProfile()
        while (true) { vm.ping(); delay(60_000) }
    }
    Page("Home", null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p?.avatar, p?.username ?: "?", 52.dp)
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Hey, ${p?.username ?: "player"}!", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                Text(if (Api.anon) "Guest account" else "Signed in", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer16()
        Panel {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatBox("Games", st?.games ?: 0)
                StatBox("Wins", st?.wins ?: 0)
                StatBox("Points", st?.points ?: 0)
                StatBox("Best", st?.best ?: 0)
            }
        }
        Spacer16()
        BigButton("\u25B6  Play", color = MaterialTheme.colorScheme.primary) { vm.createRoom(RoomCfg()) }
        Spacer8()
        BigButton("Create Room", color = MaterialTheme.colorScheme.secondary) { vm.go(Route.Create) }
        Spacer8()
        BigButton("Join Room", color = Pink) { vm.go(Route.Join) }
        Spacer16()
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Leaderboard") { vm.go(Route.Leaderboard) }
            Pill("Profile") { vm.go(Route.Profile) }
            Pill("Friends") { vm.go(Route.Friends) }
            Pill("Settings") { vm.go(Route.Settings) }
            if (p?.isAdmin == true) Pill("Admin") { vm.go(Route.Admin) }
        }
    }
}

@Composable
fun StatBox(label: String, v: Int) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$v", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.tertiary)
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SettingsEditor(c: RoomCfg, minPlayers: Int, onChange: (RoomCfg) -> Unit) {
    Panel {
        Text("Mode", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Spacer8()
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("classic" to "Classic", "quick" to "Quick Draw", "normal" to "Normal", "custom" to "Custom").forEach { (m, label) ->
                Pill(label, selected = c.mode == m) { onChange(c.copy(mode = m, secs = defaultSecs(m))) }
            }
        }
        Spacer8()
        Text("Draw time: ${c.secs}s", color = MaterialTheme.colorScheme.onSurface)
        val range: ClosedFloatingPointRange<Float>? = when (c.mode) {
            "quick" -> 30f..60f
            "normal" -> 120f..180f
            "custom" -> 20f..600f
            else -> null
        }
        if (range != null) Slider(value = c.secs.toFloat(), onValueChange = { onChange(c.copy(secs = it.toInt())) }, valueRange = range)
        Text("Max players: ${c.maxP}", color = MaterialTheme.colorScheme.onSurface)
        Slider(
            value = c.maxP.toFloat().coerceAtLeast(minPlayers.toFloat()),
            onValueChange = { onChange(c.copy(maxP = it.toInt().coerceAtLeast(minPlayers))) },
            valueRange = 2f..10f, steps = 7
        )
        Text("Rounds: ${c.rounds}", color = MaterialTheme.colorScheme.onSurface)
        Slider(value = c.rounds.toFloat(), onValueChange = { onChange(c.copy(rounds = it.toInt())) }, valueRange = 1f..10f, steps = 8)
    }
}

@Composable
fun CreateScreen(vm: GameVM) {
    var cfg by remember { mutableStateOf(RoomCfg()) }
    Page("Create room", { vm.back() }) {
        SettingsEditor(cfg, 2) { cfg = it }
        Spacer16()
        BigButton("Create room") { vm.createRoom(cfg) }
    }
}

@Composable
fun JoinScreen(vm: GameVM) {
    var code by remember { mutableStateOf("") }
    Page("Join room", { vm.back() }) {
        Text("Enter the 6-character room code.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer16()
        Field(code, { code = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(6) }, "Room code")
        Spacer16()
        BigButton("Join", enabled = code.length == 6) { vm.joinRoom(code) }
    }
}

@Composable
fun LobbyScreen(vm: GameVM, r: GState) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var cfg by remember(r.mode, r.drawSeconds, r.maxPlayers, r.totalRounds) { mutableStateOf(RoomCfg(r.mode, r.drawSeconds, r.maxPlayers, r.totalRounds)) }
    Page("Lobby", null) {
        Panel {
            Text("ROOM CODE", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(r.code, fontSize = 40.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.tertiary, letterSpacing = 6.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Copy") { clip.setText(AnnotatedString(r.code)) }
                Pill("Share") {
                    val i = android.content.Intent(android.content.Intent.ACTION_SEND)
                    i.type = "text/plain"
                    i.putExtra(android.content.Intent.EXTRA_TEXT, "Join my DAWG IT room! Code: ${r.code}")
                    ctx.startActivity(android.content.Intent.createChooser(i, "Invite friends"))
                }
            }
        }
        Spacer16()
        Panel {
            Text("Players ${r.players.size}/${r.maxPlayers}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            r.players.forEach { p ->
                PlayerRow(p) {
                    if (r.isHost && p.id != Api.uid) Pill("Kick") { vm.kick(p.id) }
                }
            }
        }
        Spacer16()
        if (r.isHost) {
            SettingsEditor(cfg, r.players.size) { cfg = it }
            Spacer8()
            GhostButton("Save settings") { vm.saveSettings(cfg) }
            Spacer8()
            BigButton("Start game", enabled = r.players.size >= 2, color = Green) { vm.startGame() }
            if (r.players.size < 2) Text("Waiting for at least one more player...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        } else {
            Panel {
                Text("${modeLabel(r.mode)} - ${r.drawSeconds}s per round - ${r.totalRounds} rounds", color = MaterialTheme.colorScheme.onSurface)
                Text("Waiting for the host to start...", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer16()
        GhostButton("Leave room") { vm.leave() }
    }
}

fun modeLabel(m: String) = when (m) {
    "quick" -> "Quick Draw"
    "normal" -> "Normal"
    "custom" -> "Custom"
    else -> "Classic"
}

@Composable
fun WaitScreen(vm: GameVM, r: GState, title: String, drawing: Boolean) {
    val done = r.players.count { if (drawing) it.submitted else it.voted }
    val total = r.players.size.coerceAtLeast(1)
    Page(title, null) {
        Panel {
            Text(if (drawing) "$done / $total drawings in" else "$done / $total votes in", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
            Spacer8()
            LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            Spacer8()
            r.players.forEach { p ->
                PlayerRow(p) { Text(if (if (drawing) p.submitted else p.voted) "\u2705" else "\u23F3") }
            }
        }
        Spacer16()
        GhostButton("Leave room") { vm.confirmLeave = true }
    }
}

@Composable
fun DrawScreen(vm: GameVM, r: GState) {
    androidx.compose.runtime.key(r.code, r.roundNo) { DrawScreenInner(vm, r) }
}

@Composable
fun DrawScreenInner(vm: GameVM, r: GState) {
    val ctx = LocalContext.current
    val ds = remember { DrawState().also { loadDraft(ctx, it, r.code, r.roundNo) } }
    var showInspo by remember { mutableStateOf(true) }
    var peek by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(250) } }
    val remaining = ((r.phaseEndsAt ?: now) - (now + vm.offsetMs)) / 1000L

    LaunchedEffect(ds.ops.size) {
        delay(400)
        val s = ds.toJson()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { draftFile(ctx, r.code, r.roundNo).writeText(s) }
    }

    fun submit(auto: Boolean) {
        val bmp = exportBitmap(ds, 480)
        if (isBlank(bmp, ds.background())) {
            vm.toast = if (auto) "Time's up - empty drawings can't be submitted." else "Draw something first!"
            return
        }
        vm.submitDrawing(toWebp(bmp))
    }

    LaunchedEffect(remaining <= 0L) { if (remaining <= 0L) submit(true) }

    if (showInspo) {
        Column(Modifier.fillMaxSize().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Round ${r.roundNo} of ${r.totalRounds}", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Draw this!", fontSize = 28.sp, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            Text("\u23F1 ${fmtTime(remaining)}", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (remaining <= 10) Pink else MaterialTheme.colorScheme.onBackground)
            Spacer16()
            Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                AsyncImage(model = r.imageUrl, contentDescription = null, imageLoader = LocalLoader.current, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
            if (!r.imageDesc.isNullOrBlank()) Text(r.imageDesc, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            Spacer16()
            BigButton("Start drawing") { showInspo = false }
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("\u23F1 ${fmtTime(remaining)}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (remaining <= 10) Pink else MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            Pill("Reference") { peek = true }
            Pill("Save PNG") {
                val ok = savePng(ctx, exportBitmap(ds, 1024))
                vm.toast = if (ok) "Saved to Pictures/DawgIt" else "Couldn't save"
            }
            Pill("Submit", selected = true, enabled = !vm.submitting) { submit(false) }
        }
        Spacer8()
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val side = if (maxWidth < maxHeight) maxWidth else maxHeight
            DrawingBoard(ds, Modifier.androidxSize(side).clip(RoundedCornerShape(12.dp)))
        }
        Spacer8()
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill("Brush", selected = !ds.eraser) { ds.eraser = false }
            Pill("Eraser", selected = ds.eraser) { ds.eraser = true }
            Pill("Fill bg") { ds.fill(ds.color) }
            Pill("Undo", enabled = ds.ops.isNotEmpty()) { ds.undo() }
            Pill("Redo", enabled = ds.redoStack.isNotEmpty()) { ds.redo() }
            Pill("Clear", enabled = ds.ops.isNotEmpty()) { ds.clear() }
            Pill("Reset zoom") { ds.resetView() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Size", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Slider(value = ds.width, onValueChange = { ds.width = it }, valueRange = 2f..60f, modifier = Modifier.weight(1f))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            PALETTE.forEach { c ->
                Box(
                    Modifier.androidxSize(34.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(c))
                        .then(if (ds.color == c && !ds.eraser) Modifier.androidxBorder() else Modifier)
                        .clickable { ds.color = c; ds.eraser = false }
                )
            }
            Pill("Custom") { custom = true }
        }
    }

    if (peek) {
        AlertDialog(
            onDismissRequest = { peek = false },
            confirmButton = { TextButton(onClick = { peek = false }) { Text("Close") } },
            text = { AsyncImage(model = r.imageUrl, contentDescription = null, imageLoader = LocalLoader.current, modifier = Modifier.fillMaxWidth().aspectRatio(1f), contentScale = ContentScale.Fit) }
        )
    }
    if (custom) {
        var rr by remember { mutableFloatStateOf(((ds.color shr 16) and 0xFF) / 255f) }
        var gg by remember { mutableFloatStateOf(((ds.color shr 8) and 0xFF) / 255f) }
        var bb by remember { mutableFloatStateOf((ds.color and 0xFF) / 255f) }
        AlertDialog(
            onDismissRequest = { custom = false },
            confirmButton = {
                TextButton(onClick = {
                    ds.color = (0xFF shl 24) or ((rr * 255).toInt() shl 16) or ((gg * 255).toInt() shl 8) or (bb * 255).toInt()
                    ds.eraser = false; custom = false
                }) { Text("Use color") }
            },
            dismissButton = { TextButton(onClick = { custom = false }) { Text("Cancel") } },
            title = { Text("Custom color") },
            text = {
                Column {
                    Box(Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(rr, gg, bb)))
                    Slider(value = rr, onValueChange = { rr = it })
                    Slider(value = gg, onValueChange = { gg = it })
                    Slider(value = bb, onValueChange = { bb = it })
                }
            }
        )
    }
}

val PALETTE = listOf(
    0xFF000000, 0xFFFFFFFF, 0xFF6B7280, 0xFFEF4444, 0xFFF97316, 0xFFFACC15, 0xFF22C55E, 0xFF14B8A6,
    0xFF3B82F6, 0xFF6366F1, 0xFF8B5CF6, 0xFFEC4899, 0xFF92400E, 0xFFFDBA74
).map { it.toInt() }

@Composable
fun VoteScreen(vm: GameVM, r: GState) {
    var ratings by remember(r.code, r.roundNo) { mutableStateOf(mapOf<String, Int>()) }
    var zoom by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val remaining = ((r.phaseEndsAt ?: now) - (now + vm.offsetMs)) / 1000L
    val others = r.gallery.filter { !it.mine }
    Page("Vote  \u23F1 ${fmtTime(remaining)}", null, scroll = false) {
        Text("Rate every drawing 1-10. Names are hidden and votes stay private.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer8()
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(r.gallery, key = { it.drawingId }) { g ->
                Panel {
                    AsyncImage(
                        model = Api.drawingUrl(g.path), contentDescription = null, imageLoader = LocalLoader.current,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Color.White).clickable { zoom = g.path },
                        contentScale = ContentScale.Fit
                    )
                    Spacer8()
                    if (g.mine) {
                        Text("This is your drawing - you can't vote on it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        val cur = ratings[g.drawingId]
                        Text(if (cur == null) "Tap a score" else "Your score: $cur", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                        Spacer8()
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (1..10).forEach { n -> Pill("$n", selected = cur == n) { ratings = ratings + (g.drawingId to n) } }
                        }
                    }
                }
            }
        }
        Spacer8()
        BigButton("Submit votes (${ratings.size}/${others.size})", enabled = others.all { ratings.containsKey(it.drawingId) }, color = Green) { vm.submitVotes(ratings) }
    }
    zoom?.let { path ->
        AlertDialog(
            onDismissRequest = { zoom = null },
            confirmButton = { TextButton(onClick = { zoom = null }) { Text("Close") } },
            text = { AsyncImage(model = Api.drawingUrl(path), contentDescription = null, imageLoader = LocalLoader.current, modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(Color.White), contentScale = ContentScale.Fit) }
        )
    }
}

@Composable
fun ResultsScreen(vm: GameVM, r: GState) {
    val winner = r.results.firstOrNull()
    val ranked = r.players.sortedByDescending { it.points }
    Page(if (r.gameOver) "Final results" else "Round ${r.roundNo} results", null, scroll = false) {
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Panel {
                    if (winner != null) Text("\uD83C\uDFC6 ${winner.name} wins the round!", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.tertiary)
                    else Text("Nobody submitted a drawing this round.", color = MaterialTheme.colorScheme.onSurface)
                }
            }
            items(r.results, key = { it.drawingId }) { it2 ->
                Panel {
                    AsyncImage(
                        model = Api.drawingUrl(it2.path), contentDescription = null, imageLoader = LocalLoader.current,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(12.dp)).background(Color.White),
                        contentScale = ContentScale.Fit
                    )
                    Spacer8()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(medal(it2.rank), fontSize = 22.sp)
                        Spacer(Modifier.width(8.dp))
                        Avatar(it2.avatar, it2.name, 34.dp)
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(it2.name, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Text("avg ${it2.avg ?: 0.0} from ${it2.votes} votes", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("+${it2.points}", fontWeight = FontWeight.ExtraBold, color = Green, fontSize = 18.sp)
                    }
                }
            }
            item {
                Panel {
                    Text("Leaderboard", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    ranked.forEachIndexed { i, p ->
                        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}.", modifier = Modifier.width(28.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Avatar(p.avatar, p.name, 30.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(p.name, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                            Text("${p.points} pts", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }
        }
        Spacer8()
        if (r.gameOver) {
            Text("\uD83C\uDF89 ${ranked.firstOrNull()?.name ?: "Nobody"} wins the game!", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = MaterialTheme.colorScheme.tertiary, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer8()
            if (r.isHost) BigButton("Play again", color = Green) { vm.resetRoom() }
            else Text("Waiting for the host to start a new game...", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        } else {
            if (r.isHost) BigButton("Next round (${r.roundNo + 1}/${r.totalRounds})", color = Green) { vm.nextRound() }
            else Text("Waiting for the host to start the next round...", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
        Spacer8()
        GhostButton("Leave room") { vm.leave() }
    }
}

fun medal(rank: Int) = when (rank) {
    1 -> "\uD83E\uDD47"
    2 -> "\uD83E\uDD48"
    3 -> "\uD83E\uDD49"
    else -> "#$rank"
}
