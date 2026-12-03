package com.dawgit.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
fun LeaderboardScreen(vm: GameVM) {
    LaunchedEffect(Unit) { vm.loadLb() }
    Page("Leaderboard", { vm.back() }, scroll = false) {
        if (vm.lb.isEmpty()) Text("No scores yet - finish a game to get on the board!", color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(vm.lb, key = { it.userId }) { row ->
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(medal(row.rank), fontSize = 20.sp, modifier = Modifier.width(44.dp))
                        Avatar(row.avatar, row.name, 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(row.name + if (row.userId == Api.uid) " (you)" else "", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            Text("${row.games} games - ${row.wins} wins - best ${row.best}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${row.points}", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }
        }
    }
}

val AVATAR_SEEDS = listOf("dawg1", "dawg2", "dawg3", "dawg4", "dawg5", "dawg6", "dawg7", "dawg8")

@Composable
fun ProfileScreen(vm: GameVM) {
    val p = vm.prof
    val st = vm.stats
    var name by remember(p?.username) { mutableStateOf(p?.username ?: "") }
    var mail by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) vm.uploadAvatar(uri) }
    LaunchedEffect(Unit) { vm.loadProfile() }
    Page("Profile", { vm.back() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p?.avatar, p?.username ?: "?", 72.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text(p?.username ?: "", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onBackground)
                Text("Player ID: ${Api.uid.take(8)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        Panel {
            Text("Username", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer8()
            Field(name, { name = it.lowercase().filter { c -> c.isLetterOrDigit() || c == '_' }.take(20) }, "Username")
            Spacer8()
            GhostButton("Save username") { vm.updateUsername(name) }
        }
        Spacer16()
        Panel {
            Text("Profile picture", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer8()
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AVATAR_SEEDS.forEach { s ->
                    val url = "https://api.dicebear.com/9.x/fun-emoji/png?seed=$s&size=128"
                    Column(Modifier.clip(CircleShape).clickable { vm.setAvatar(url) }) { Avatar(url, s, 52.dp) }
                }
            }
            Spacer8()
            GhostButton("Upload from gallery") { picker.launch("image/*") }
        }
        Spacer16()
        if (Api.anon) {
            Panel {
                Text("Link an account", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("You're a guest. Add an email so you never lose your stats.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer8()
                Field(mail, { mail = it }, "Email")
                Spacer8()
                Field(pw, { pw = it }, "Password (6+ characters)")
                Spacer8()
                GhostButton("Link account") { vm.link(mail, pw) }
            }
            Spacer16()
        }
        Panel {
            Text("Recent games", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            val h = st?.history ?: emptyList()
            if (h.isEmpty()) Text("No finished games yet.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            h.forEach {
                Row(Modifier.padding(vertical = 4.dp)) {
                    Text("Room ${it.code}", modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                    Text("${medal(it.placement)} of ${it.players}  -  ${it.points} pts", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun FriendsScreen(vm: GameVM) {
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { vm.loadFriends(); delay(8000) } }
    Page("Friends", { vm.back() }) {
        Panel {
            Field(q, { q = it }, "Add by username")
            Spacer8()
            GhostButton("Send friend request") { vm.addFriend(q); q = "" }
        }
        Spacer16()
        val incoming = vm.friends.filter { it.relation == "incoming" }
        val outgoing = vm.friends.filter { it.relation == "outgoing" }
        val mine = vm.friends.filter { it.relation == "friend" }
        if (incoming.isNotEmpty()) {
            Text("Requests", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            incoming.forEach { f ->
                Panel(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(f.avatar, f.name, 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(f.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                        Pill("Accept", selected = true) { vm.acceptFriend(f.fid) }
                        Spacer(Modifier.width(6.dp))
                        Pill("Decline") { vm.removeFriend(f.fid) }
                    }
                }
            }
            Spacer16()
        }
        Text("Your friends (${mine.size})", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        if (mine.isEmpty()) Text("No friends yet - add someone above.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        mine.forEach { f ->
            Panel(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(f.avatar, f.name, 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Dot(f.online)
                            Spacer(Modifier.width(6.dp))
                            Text(if (f.room != null) "in a lobby" else if (f.online) "online" else "offline", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (f.room != null) Pill("Join", selected = true) { vm.joinRoom(f.room) }
                    Spacer(Modifier.width(6.dp))
                    Pill("Remove") { vm.removeFriend(f.fid) }
                }
            }
        }
        if (outgoing.isNotEmpty()) {
            Spacer16()
            Text("Pending", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
            outgoing.forEach { f ->
                Panel(Modifier.padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(f.avatar, f.name, 40.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(f.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                        Pill("Cancel") { vm.removeFriend(f.fid) }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: GameVM) {
    Page("Settings", { vm.back() }) {
        Panel {
            Text("Theme", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer8()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Dark", selected = vm.themeMode == 0) { vm.setTheme(0) }
                Pill("Light", selected = vm.themeMode == 1) { vm.setTheme(1) }
                Pill("System", selected = vm.themeMode == 2) { vm.setTheme(2) }
            }
        }
        Spacer16()
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Game notifications", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text("Round start, voting and results while the app is in the background.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = vm.notif, onCheckedChange = { vm.setNotif(it) })
            }
            Spacer8()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Data saver", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Text("Check for game updates less often.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = vm.saver, onCheckedChange = { vm.setSaver(it) })
            }
        }
        Spacer16()
        GhostButton("Sign out") { vm.signOut() }
        Spacer16()
        Text("DAWG IT v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun AdminScreen(vm: GameVM) {
    var url by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("funny") }
    var desc by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.loadImages() }
    Page("Image collection", { vm.back() }) {
        Panel {
            Text("Add inspiration image", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer8()
            Field(url, { url = it }, "Image URL (https://...)")
            Spacer8()
            Field(cat, { cat = it }, "Category")
            Spacer8()
            Field(desc, { desc = it }, "Description (optional)")
            Spacer8()
            GhostButton("Add image") { vm.addImage(url, cat, desc); url = ""; desc = "" }
        }
        Spacer16()
        Text("${vm.images.size} images", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
        vm.images.forEach { img ->
            Panel(Modifier.padding(vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    coil.compose.AsyncImage(
                        model = img.url, contentDescription = null, imageLoader = LocalLoader.current,
                        modifier = Modifier.width(64.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(img.category, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(img.desc ?: img.url.take(40), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Pill(if (img.active) "On" else "Off", selected = img.active) { vm.toggleImage(img) }
                    Spacer(Modifier.width(6.dp))
                    Pill("Delete") { vm.deleteImage(img) }
                }
            }
        }
    }
}
