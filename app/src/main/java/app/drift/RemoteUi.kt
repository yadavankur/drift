package app.drift

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Remote control (#67): full screen, always in Drift's own look. Home lists the phones this one can
 * control and how to let another phone control this one; then a phone's Now Playing, and its lists.
 */
@Composable
fun RemoteScreen(onClose: () -> Unit) {
    var controlling by remember { mutableStateOf<RemoteClient.Host?>(null) }
    var adding by remember { mutableStateOf(false) }
    // The lists being browsed on the controlled phone: (id, title), deepest last.
    val browsing = remember { mutableStateListOf<Pair<String, String>>() }

    fun back() {
        when {
            browsing.isNotEmpty() -> browsing.removeAt(browsing.lastIndex)
            adding -> adding = false
            controlling != null -> controlling = null
            else -> onClose()
        }
    }

    Dialog(
        onDismissRequest = { back() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        DriftTheme(Skin.Base) {
            Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
                val host = controlling
                val title = when {
                    browsing.isNotEmpty() -> browsing.last().second
                    adding -> "Add a phone"
                    host != null -> host.name
                    else -> "Remote control"
                }
                Row(
                    Modifier.fillMaxWidth().background(Deep).padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { back() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextHi)
                    }
                    Text(title, color = TextHi, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 16.dp))
                }
                when {
                    host != null && browsing.isNotEmpty() -> RemoteBrowse(host, browsing.last().first,
                        onOpen = { id, t -> browsing.add(id to t) },
                        onPlayed = { browsing.clear() })
                    adding -> RemoteAdd(onPaired = { adding = false; controlling = it })
                    host != null -> RemoteControlPanel(host, onLists = { browsing.add("root" to "Play on ${host.name}") },
                        onForgotten = { controlling = null })
                    else -> RemoteHome(onControl = { controlling = it }, onAdd = { adding = true })
                }
            }
        }
    }
}

@Composable
private fun RCard(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(24.dp)).background(Deep).padding(16.dp),
    ) { content() }
}

@Composable
private fun RHeading(text: String) {
    Text(text, color = TextHi, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun RemoteHome(onControl: (RemoteClient.Host) -> Unit, onAdd: () -> Unit) {
    val context = LocalContext.current
    var hosts by remember { mutableStateOf(RemoteClient.hosts(context)) }
    var controllers by remember { mutableStateOf(RemoteHost.controllers(context)) }
    var forgetHost by remember { mutableStateOf<RemoteClient.Host?>(null) }
    val pairing = RemoteHost.pairing.value
    // Count down the code, and refresh the list once someone has paired.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(pairing) {
        while (RemoteHost.pairing.value != null) {
            delay(1_000)
            now = System.currentTimeMillis()
            val p = RemoteHost.pairing.value
            if (p != null && now > p.until) RemoteHost.closePairing()
        }
        controllers = RemoteHost.controllers(context)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        RCard {
            RHeading("Control another phone")
            if (hosts.isEmpty()) {
                Text("Pair with a phone that's playing, then control it from here: on the same Wi-Fi, or anywhere with Tailscale.",
                    color = Mist, style = MaterialTheme.typography.bodyMedium)
            }
            hosts.forEach { h ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { onControl(h) }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(h.name, color = TextHi, style = MaterialTheme.typography.bodyLarge)
                        Text(h.addrs.joinToString(" · ").ifBlank { "No address yet" }, color = Mist,
                            style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { forgetHost = h }) { Icon(Icons.Rounded.Close, contentDescription = "Forget ${h.name}", tint = Mist) }
                }
            }
            TextButton(onClick = onAdd) { Text("+ Add a phone", color = Coral, fontWeight = FontWeight.Bold) }
        }

        RCard {
            RHeading("Let a phone control this one")
            if (!RemoteHost.running.value) {
                Text("Not ready yet: play something on this phone, then come back here.", color = Mist)
            } else {
                val where = RemoteHost.listening.value
                Text(
                    if (where.isEmpty()) "Not on Wi-Fi" + (if (RemoteHost.tailscale.value) " or Tailscale" else "") + " right now, so no phone can reach this one."
                    else "Listening on " + where.joinToString(", "),
                    color = Mist, style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(10.dp))
                if (pairing != null && now <= pairing.until) {
                    Text("Type this code on the other phone", color = Mist)
                    Text(pairing.code.chunked(3).joinToString(" "), color = Amber, fontSize = 40.sp, fontWeight = FontWeight.Black)
                    Text("It should show the check ${pairing.check}. Works once, for ${((pairing.until - now) / 1000).coerceAtLeast(0)} s.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { RemoteHost.closePairing() }) { Text("Cancel", color = Mist) }
                } else {
                    TextButton(onClick = { RemoteHost.openPairing() }) { Text("Show a pairing code", color = Coral, fontWeight = FontWeight.Bold) }
                }
            }
            if (controllers.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Phones that can control this one", color = TextHi)
                controllers.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, color = Mist, modifier = Modifier.weight(1f))
                        TextButton(onClick = { RemoteHost.forget(context, c.hash); controllers = RemoteHost.controllers(context) }) {
                            Text("Forget", color = Coral)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Also over Tailscale", color = TextHi)
                    Text("With the Tailscale app on both phones, a paired phone can control this one away from home too. Off: home Wi-Fi only.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                    if (RemoteHost.tailscale.value && RemoteHost.running.value && RemoteNet.tailscaleAddresses(context).isEmpty()) {
                        Text("Tailscale isn't connected on this phone right now.", color = Amber, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Switch(
                    checked = RemoteHost.tailscale.value,
                    onCheckedChange = { RemoteHost.setTailscale(context, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                )
            }
        }
    }

    forgetHost?.let { h ->
        AlertDialog(
            onDismissRequest = { forgetHost = null },
            containerColor = Deep,
            title = { Text("Forget ${h.name}?", color = TextHi) },
            text = { Text("You'd need a new code from that phone to control it again.", color = Mist) },
            confirmButton = {
                TextButton(onClick = { RemoteClient.forget(context, h.id); hosts = RemoteClient.hosts(context); forgetHost = null }) {
                    Text("Forget", color = Coral)
                }
            },
            dismissButton = { TextButton(onClick = { forgetHost = null }) { Text("Keep", color = Mist) } },
        )
    }
}

@Composable
private fun RemoteAdd(onPaired: (RemoteClient.Host) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val found = remember { mutableStateListOf<Pair<String, String>>() }
    var typed by remember { mutableStateOf("") }
    var address by remember { mutableStateOf<String?>(null) }
    var fp by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val mine = RemoteNet.wifiAddresses(context).mapNotNull { it.hostAddress }
        val stop = PhoneFinder.start(context, RemoteHost.SERVICE_TYPE) { name, url ->
            val a = url.removePrefix("https://")
            if (mine.none { a.startsWith("$it:") } && found.none { it.second == a }) found.add(name to a)
        }
        onDispose { stop() }
    }

    fun choose(a: String) {
        if (RemoteNet.parseAddress(a, RemoteHost.PORT) == null) { problem = "That address doesn't look right"; return }
        busy = true; problem = null
        scope.launch {
            val cert = withContext(Dispatchers.IO) { RemoteClient.peek(a) }
            busy = false
            if (cert == null) problem = "Can't reach that phone. Is Remote control on there, with Drift open?"
            else { address = a; fp = Trust.fingerprint(cert) }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
        val a = address
        val f = fp
        if (a == null || f == null) {
            RCard {
                RHeading("Phones on this Wi-Fi")
                if (found.isEmpty()) Text("Looking… The other phone needs Remote control switched on, with Drift open.", color = Mist)
                found.forEach { (name, addr) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = !busy) { choose(addr) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name, color = TextHi)
                            Text(addr, color = Mist, style = MaterialTheme.typography.bodySmall)
                        }
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Mist)
                    }
                }
            }
            RCard {
                RHeading("Or type its address")
                Text("Its Wi-Fi address, or its Tailscale address or name (like 100.101.102.103 or pixel.tail1234.ts.net). " +
                    "You'll find it on that phone under Remote control.", color = Mist, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = typed, onValueChange = { typed = it.take(120) }, singleLine = true,
                    label = { Text("Address") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                TextButton(onClick = { choose(typed) }, enabled = !busy && typed.isNotBlank()) {
                    Text(if (busy) "Connecting…" else "Next", color = Coral, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            RCard {
                RHeading("Type the code from the other phone")
                Text("On that phone: tap the listener circle → Remote control → Show a pairing code.", color = Mist)
                Spacer(Modifier.height(8.dp))
                Text("Check that it shows: ${RemoteHost.check(f)}", color = Amber, fontWeight = FontWeight.Bold)
                Text("If it doesn't match, stop: you may not be talking to your phone.", color = Mist, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = code, onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) }, singleLine = true,
                    label = { Text("6-digit code") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Row {
                    TextButton(onClick = { address = null; fp = null; code = "" }) { Text("Back", color = Mist) }
                    TextButton(
                        enabled = !busy && code.length == 6,
                        onClick = {
                            busy = true; problem = null
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { runCatching { RemoteClient.pair(context, a, f, code) } }
                                busy = false
                                r.onSuccess { onPaired(it) }.onFailure { problem = it.message ?: "Couldn't pair" }
                            }
                        },
                    ) { Text(if (busy) "Pairing…" else "Pair", color = Coral, fontWeight = FontWeight.Bold) }
                }
            }
        }
        problem?.let { Text(it, color = Amber, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) }
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun RemoteControlPanel(host: RemoteClient.Host, onLists: () -> Unit, onForgotten: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var st by remember { mutableStateOf<JSONObject?>(null) }
    var at by remember { mutableLongStateOf(0L) }
    var problem by remember { mutableStateOf<String?>(null) }
    var unpaired by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var volDrag by remember { mutableStateOf<Float?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }

    fun took(o: JSONObject) { st = o; at = System.currentTimeMillis(); problem = null }

    // Ask what's playing every second while this is open.
    LaunchedEffect(host.id) {
        while (true) {
            try {
                took(withContext(Dispatchers.IO) { RemoteClient.state(context, host) })
            } catch (e: RemoteClient.NotPaired) {
                unpaired = true; problem = e.message; break
            } catch (e: Exception) {
                problem = "Can't reach ${host.name}. Is it on, with Drift running" +
                    (if (host.addrs.any { RemoteNet.looksTailscale(it) }) ", with Tailscale on both or on the same Wi-Fi?" else " and on this Wi-Fi?")
            }
            delay(1_000)
        }
    }
    LaunchedEffect(Unit) { while (true) { delay(250); now = System.currentTimeMillis() } }

    fun send(action: String, value: Long = 0) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { RemoteClient.command(context, host, action, value) } }
                .onSuccess { took(it) }.onFailure { problem = it.message ?: "That didn't reach ${host.name}" }
        }
    }

    val s = st
    val artId = s?.optLong("art", -1L) ?: -1L
    val art by produceState<ImageBitmap?>(null, host.id, artId) {
        value = if (artId < 0) null else withContext(Dispatchers.IO) {
            RemoteClient.art(context, host, artId)?.let { b -> BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.widthIn(max = 320.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(Deep),
            contentAlignment = Alignment.Center,
        ) {
            val a = art
            if (a != null) Image(a, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Text("♪", color = Mist, fontSize = 64.sp)
        }
        Spacer(Modifier.height(16.dp))
        val idle = s == null || s.optBoolean("idle", true)
        Text(if (s == null) "Connecting…" else if (idle) "Nothing playing" else s.optString("title"), color = TextHi,
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        if (s != null && !idle) Text(s.optString("sub"), color = Mist, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (s != null) {
            val src = s.optString("source")
            Text(s.optString("listener") + if (src.isNotBlank() && !idle) " · $src" else "", color = Mist,
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        }

        // Seek: the position moves on between answers while it plays.
        val dur = s?.optLong("dur") ?: 0L
        val playing = s?.optBoolean("playing") == true
        val pos = ((s?.optLong("pos") ?: 0L) + if (playing) (now - at).coerceAtLeast(0L) else 0L).coerceAtMost(if (dur > 0) dur else Long.MAX_VALUE)
        Spacer(Modifier.height(8.dp))
        Slider(
            value = dragging ?: if (dur > 0) pos.toFloat() / dur else 0f,
            onValueChange = { dragging = it },
            onValueChangeFinished = { dragging?.let { f -> if (dur > 0) send("seek", (f * dur).toLong()) }; dragging = null },
            enabled = dur > 0,
            colors = SliderDefaults.colors(thumbColor = Coral, activeTrackColor = Coral, inactiveTrackColor = Ink),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(clock(dragging?.let { (it * dur).toLong() } ?: pos), color = Mist, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
            Text(clock(dur), color = Mist, style = MaterialTheme.typography.labelSmall)
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { send("shuffle") }) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (s?.optBoolean("shuffle") == true) Coral else Mist)
            }
            IconButton(onClick = { send("prev") }) { Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = TextHi, modifier = Modifier.size(36.dp)) }
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(Coral).clickable { send("toggle") },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (playing) "Pause" else "Play",
                    tint = Ink, modifier = Modifier.size(40.dp))
            }
            IconButton(onClick = { send("next") }) { Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = TextHi, modifier = Modifier.size(36.dp)) }
            IconButton(onClick = { send("fav") }, enabled = s != null && !idle) {
                val fav = s?.optBoolean("fav") == true
                Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, contentDescription = "Favourite", tint = if (fav) Coral else Mist)
            }
        }

        // The playing phone's media volume (over Bluetooth, the speaker's volume).
        val volMax = s?.optInt("volMax") ?: 0
        if (volMax > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.VolumeDown, contentDescription = null, tint = Mist)
                Slider(
                    value = volDrag ?: (s?.optInt("vol") ?: 0).toFloat(),
                    onValueChange = { volDrag = it },
                    onValueChangeFinished = { volDrag?.let { v -> send("vol", Math.round(v).toLong()) }; volDrag = null },
                    valueRange = 0f..volMax.toFloat(),
                    steps = (volMax - 1).coerceAtLeast(0),
                    colors = SliderDefaults.colors(thumbColor = Foam, activeTrackColor = Foam, inactiveTrackColor = Ink),
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, tint = Mist)
            }
        }

        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onLists) {
            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = null, tint = Coral)
            Spacer(Modifier.width(8.dp))
            Text("Play a list…", color = Coral, fontWeight = FontWeight.Bold)
        }
        problem?.let { Text(it, color = Amber, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp)) }
        if (unpaired) {
            TextButton(onClick = { RemoteClient.forget(context, host.id); onForgotten() }) { Text("Forget this phone", color = Coral) }
        }
    }
}

@Composable
private fun RemoteBrowse(host: RemoteClient.Host, id: String, onOpen: (String, String) -> Unit, onPlayed: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    val items by produceState<List<RemoteClient.Item>?>(null, host.id, id) {
        value = withContext(Dispatchers.IO) {
            runCatching { RemoteClient.browse(context, host, id) }.onFailure { problem = it.message ?: "Can't reach ${host.name}" }.getOrNull()
        }
    }
    val list = items
    if (list == null) {
        Text(problem ?: "Loading…", color = Mist, modifier = Modifier.padding(24.dp))
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (list.isEmpty()) item { Text("Nothing here", color = Mist, modifier = Modifier.padding(24.dp)) }
        items(list) { row ->
            Row(
                Modifier.fillMaxWidth().clickable {
                    if (row.browsable) onOpen(row.id, row.title)
                    else if (row.playable) scope.launch {
                        runCatching { withContext(Dispatchers.IO) { RemoteClient.play(context, host, row.id) } }
                            .onSuccess { onPlayed() }.onFailure { e -> problem = e.message ?: "That didn't reach ${host.name}" }
                    }
                }.padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(row.title, color = TextHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (row.sub.isNotBlank()) Text(row.sub, color = Mist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(if (row.browsable) Icons.AutoMirrored.Rounded.KeyboardArrowRight else Icons.Rounded.PlayArrow,
                    contentDescription = null, tint = if (row.browsable) Mist else Coral)
            }
        }
        problem?.let { p -> item { Text(p, color = Amber, modifier = Modifier.padding(24.dp)) } }
    }
}
