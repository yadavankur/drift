package app.drift

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.cert.X509Certificate
import java.text.DateFormat

private val Danger = androidx.compose.ui.graphics.Color(0xFFFF6B6B)

/**
 * Music servers (#56): add a Navidrome / Subsonic server, check it, trust a self-signed certificate
 * after you've seen its fingerprint, refresh or remove it. Shared by every listener; Guest never sees it.
 */
@Composable
fun ServersDialog(onChanged: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf(Remote.servers(context)) }
    var adding by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var askTrust by remember { mutableStateOf<Pair<Remote.Server, X509Certificate>?>(null) }
    var pendingSecret by remember { mutableStateOf("") }
    var getFrom by remember { mutableStateOf<Remote.Server?>(null) }

    fun counts(s: Remote.Server) = Remote.tracks(context).count { it.key.startsWith("srv:${s.id}:") }

    /** Check the login, then fetch the song list. On an unknown certificate, ask before trusting it. */
    fun connect(s: Remote.Server, secret: String, isNew: Boolean) {
        busy = "Connecting to ${s.name}…"
        message = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val signed = Remote.signIn(context, s, secret)
                    Remote.test(context, signed)
                    Remote.refresh(context, signed)
                }
            }
            busy = null
            result.onSuccess { n ->
                list = Remote.servers(context)
                message = "${s.name}: $n songs"
                adding = false
                onChanged()
                launch(Dispatchers.IO) { runCatching { Offline.sync(context) } }
            }.onFailure { e ->
                if (Trust.isUntrustedCert(e)) {
                    val port = Uri.parse(s.url).port.takeIf { it > 0 } ?: 443
                    val cert = withContext(Dispatchers.IO) { Trust.peekCertificate(s.host, port) }
                    if (cert != null) {
                        pendingSecret = secret
                        askTrust = s to cert
                        return@onFailure
                    }
                }
                // Don't keep a server that doesn't work (unless it was already there).
                if (isNew) withContext(Dispatchers.IO) { Remote.remove(context, s.id) }
                list = Remote.servers(context)
                message = if (Trust.isUntrustedCert(e)) "Couldn't check ${s.name}'s certificate" else e.message ?: "Couldn't connect"
            }
        }
    }

    askTrust?.let { (s, cert) ->
        val fp = Trust.fingerprint(cert)
        AlertDialog(
            onDismissRequest = { askTrust = null },
            containerColor = Deep,
            title = { Text("Trust this server?", color = TextHi) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "${s.host} uses a certificate Android doesn't know (normal for a home server). " +
                            "Only trust it if this is your server. Drift will then accept this exact certificate " +
                            "for this server and refuse any other.",
                        color = Mist,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("Issued to: ${Subsonic.clean(cert.subjectX500Principal.name, 120)}", color = TextHi,
                        style = MaterialTheme.typography.bodySmall)
                    Text("Valid until: ${DateFormat.getDateInstance().format(cert.notAfter)}", color = TextHi,
                        style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Text("SHA-256 fingerprint", color = Mist, style = MaterialTheme.typography.labelMedium)
                    Text(fp, color = Amber, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    askTrust = null
                    connect(s.copy(pins = (s.pins + fp).distinct()), pendingSecret, isNew = true)
                }) { Text("Trust", color = Coral) }
            },
            dismissButton = {
                TextButton(onClick = {
                    askTrust = null
                    scope.launch { withContext(Dispatchers.IO) { Remote.remove(context, s.id) }; list = Remote.servers(context) }
                    message = "Not trusted. Nothing was sent to the server."
                }) { Text("Cancel", color = Mist) }
            },
        )
        return
    }

    getFrom?.let { s ->
        GetSongsDialog(s, onChanged = onChanged, onDismiss = { getFrom = null })
        return
    }

    if (adding) {
        AddServerDialog(
            busy = busy,
            error = message,
            onAdd = { s, secret -> connect(s, secret, isNew = true) },
            onDismiss = { adding = false; message = null },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Music servers", color = TextHi) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (list.isEmpty()) {
                    Text(
                        "Play music stored on your PC or NAS through Navidrome (or another Subsonic server). " +
                            "Everyone on this phone shares the servers. HTTPS only.",
                        color = Mist,
                    )
                }
                list.forEach { s ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(s.name, color = TextHi, fontWeight = FontWeight.SemiBold)
                        Text("${when (s.type) { Remote.JELLYFIN -> "Jellyfin"; Remote.DRIFT -> "Drift phone"; else -> "Navidrome / Subsonic" }} · ${s.user.ifEmpty { if (s.type == Remote.DRIFT) "paired" else "API key" }}",
                            color = Mist, style = MaterialTheme.typography.bodySmall)
                        Text(s.url, color = Mist, style = MaterialTheme.typography.bodySmall)
                        Text("${counts(s)} songs" + if (s.pins.isNotEmpty()) " · trusted certificate" else "",
                            color = Mist, style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(enabled = busy == null, onClick = {
                                busy = "Refreshing ${s.name}…"
                                scope.launch {
                                    val r = withContext(Dispatchers.IO) { runCatching { Remote.refresh(context, s) } }
                                    busy = null
                                    message = r.fold({ "${s.name}: $it songs" }, { it.message ?: "Couldn't refresh" })
                                    if (r.isSuccess) {
                                        onChanged()
                                        launch(Dispatchers.IO) { runCatching { Offline.sync(context) } }
                                    }
                                }
                            }) { Text("Refresh", color = Foam) }
                            // Copy the other phone's songs that aren't here (#66).
                            if (s.type == Remote.DRIFT) TextButton(enabled = busy == null, onClick = { getFrom = s }) {
                                Text("Get songs", color = Coral)
                            }
                            TextButton(enabled = busy == null, onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { Remote.remove(context, s.id) }
                                    list = Remote.servers(context)
                                    message = "Removed ${s.name}, its login and its cached songs"
                                    onChanged()
                                }
                            }) { Text("Remove", color = Danger) }
                        }
                    }
                }
                if (list.isNotEmpty()) {
                    var mobile by remember { mutableStateOf(Offline.mobileAllowed(context)) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Stream on mobile data", color = TextHi)
                            Text("Off: only songs already on the phone play away from Wi-Fi", color = Mist,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        androidx.compose.material3.Switch(
                            checked = mobile,
                            onCheckedChange = { on -> mobile = on; Offline.setMobileAllowed(context, on) },
                            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                        )
                    }
                    // Hearted server songs downloaded on Wi-Fi, so they play with no signal.
                    var keep by remember { mutableStateOf(Offline.enabled(context)) }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Keep ♥ songs offline", color = TextHi)
                            Text("Downloads on Wi-Fi only, up to 4 GB", color = Mist, style = MaterialTheme.typography.bodySmall)
                        }
                        androidx.compose.material3.Switch(
                            checked = keep,
                            onCheckedChange = { on ->
                                keep = on
                                Offline.setEnabled(context, on)
                                scope.launch(Dispatchers.IO) { runCatching { Offline.sync(context) } }
                            },
                            colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = Coral, checkedThumbColor = Ink),
                        )
                    }
                }
                busy?.let { Text(it, color = Amber) }
                message?.let { Text(it, color = Foam) }
            }
        },
        confirmButton = { TextButton(onClick = { adding = true; message = null }) { Text("Add server", color = Coral) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = Mist) } },
    )
}

@Composable
private fun AddServerDialog(
    busy: String?,
    error: String?,
    onAdd: (Remote.Server, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("Home") }
    var kind by remember { mutableStateOf(Remote.SUBSONIC) }
    val jellyfin = kind == Remote.JELLYFIN
    val phone = kind == Remote.DRIFT
    // Drift phones sharing on this Wi-Fi (#60), found automatically.
    val found = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, String>>() }
    val ctx = LocalContext.current
    androidx.compose.runtime.DisposableEffect(phone) {
        if (!phone) return@DisposableEffect onDispose { }
        val stop = PhoneFinder.start(ctx) { name, url -> if (found.none { it.second == url }) found.add(name to url) }
        onDispose { stop() }
    }
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var useKey by remember { mutableStateOf(false) }
    var secret by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    val colors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TextHi, unfocusedTextColor = TextHi,
        focusedBorderColor = Coral, focusedLabelColor = Coral, cursorColor = Coral,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Add a music server", color = TextHi) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton(onClick = { kind = Remote.SUBSONIC }) { Text("Navidrome", color = if (kind == Remote.SUBSONIC) Coral else Mist) }
                    TextButton(onClick = { kind = Remote.JELLYFIN; useKey = false }) { Text("Jellyfin", color = if (jellyfin) Coral else Mist) }
                    TextButton(onClick = { kind = Remote.DRIFT; name = "Drift phone" }) { Text("Drift phone", color = if (phone) Coral else Mist) }
                }
                if (phone) {
                    Text(
                        if (found.isEmpty()) "Looking for phones sharing on this Wi-Fi… (start Share on Wi-Fi on the other phone)"
                        else "Found on this Wi-Fi:",
                        color = Mist, style = MaterialTheme.typography.bodySmall,
                    )
                    found.forEach { (n, u) ->
                        TextButton(onClick = { name = n.take(40); url = u }) { Text("📱 $n", color = Foam) }
                    }
                }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true, colors = colors,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it.take(300) }, label = { Text("Address (https://…)") }, singleLine = true,
                    colors = colors, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                if (!jellyfin && !phone) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    TextButton(onClick = { useKey = false }) { Text("Password", color = if (!useKey) Coral else Mist) }
                    Spacer(Modifier.width(4.dp))
                    TextButton(onClick = { useKey = true }) { Text("API key", color = if (useKey) Coral else Mist) }
                }
                if (!useKey && !phone) {
                    OutlinedTextField(user, { user = it.take(100) }, label = { Text("Username") }, singleLine = true,
                        colors = colors, modifier = Modifier.fillMaxWidth())
                }
                OutlinedTextField(secret, { secret = it.take(500) }, label = { Text(if (phone) "Code shown on the other phone" else if (useKey) "API key" else "Password") },
                    singleLine = true, colors = colors, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                Spacer(Modifier.height(6.dp))
                Text(
                    if (phone) "The code is used once to pair; Drift keeps only the key the other phone gives back, encrypted."
                    else if (jellyfin) "Your password is used once to sign in; Drift keeps only the sign-in token, encrypted, never in backups."
                    else "Your password or key is encrypted on this phone, never shown again, and never included in backups.",
                    color = Mist, style = MaterialTheme.typography.bodySmall,
                )
                (problem ?: error)?.let { Text(it, color = Danger, modifier = Modifier.padding(top = 6.dp)) }
                busy?.let { Text(it, color = Amber, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            TextButton(enabled = busy == null, onClick = {
                problem = null
                val base = runCatching { Subsonic.normaliseUrl(url) }.getOrElse { problem = it.message; null } ?: return@TextButton
                if (secret.isBlank()) { problem = if (phone) "Enter the code" else if (useKey) "Enter the API key" else "Enter the password"; return@TextButton }
                if (!useKey && !phone && user.isBlank()) { problem = "Enter the username"; return@TextButton }
                onAdd(Remote.Server(Remote.newId(), name.trim().ifEmpty { "Server" }, base, if (useKey || phone) "" else user.trim(),
                    useKey || phone, type = kind), secret)
            }) { Text("Connect", color = Coral) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mist) } },
    )
}

/** Share this phone's music on Wi-Fi (bold setting): start, see the address and code, stop. */
@Composable
fun ShareDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val st = ShareServer.state.value
    var minutes by remember { mutableStateOf(120) }
    var problem by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Deep,
        title = { Text("Share on Wi-Fi", color = TextHi) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (st == null) {
                    Text(
                        "Anyone on this Wi-Fi can listen to this phone's songs in a browser, after typing a code " +
                            "shown here. Read-only, Wi-Fi only, stops by itself. Their browser will warn about the " +
                            "certificate once: that's expected for a phone.",
                        color = Mist,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        listOf(30, 60, 120, 240).forEach { m ->
                            TextButton(onClick = { minutes = m }) {
                                Text(if (m < 60) "$m min" else "${m / 60} h", color = if (m == minutes) Coral else Mist)
                            }
                        }
                    }
                } else {
                    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                    val qr = remember(st.url) { qrBitmap(st.url) }
                    Text("Scan with a camera, or open in a browser on the same Wi-Fi. Another Drift finds this phone under Music servers → Drift phone.",
                        color = Mist, style = MaterialTheme.typography.bodySmall)
                    qr?.let {
                        androidx.compose.foundation.Image(it, contentDescription = "QR code of the address",
                            modifier = Modifier.padding(vertical = 8.dp).size(200.dp).align(Alignment.CenterHorizontally))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(st.url, color = Amber, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f))
                        TextButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(st.url)) }) { Text("Copy", color = Foam) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Code", color = Mist)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(st.code.chunked(3).joinToString(" "), color = TextHi, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.displaySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { clip.setText(androidx.compose.ui.text.AnnotatedString(st.code)) }) { Text("Copy", color = Foam) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Stops at ${DateFormat.getTimeInstance(DateFormat.SHORT).format(java.util.Date(st.until))}",
                        color = Mist)
                    Spacer(Modifier.height(6.dp))
                    Text("Certificate fingerprint (to check in the browser if you like)", color = Mist,
                        style = MaterialTheme.typography.labelSmall)
                    Text(st.fingerprint, color = Mist, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
                val paired = remember { mutableStateOf(ShareServer.pairedCount(context)) }
                if (paired.value > 0) TextButton(onClick = { ShareServer.forgetPaired(context); paired.value = 0 }) {
                    Text("Forget paired Drift phones (${paired.value})", color = Mist)
                }
                problem?.let { Text(it, color = Danger, modifier = Modifier.padding(top = 6.dp)) }
            }
        },
        confirmButton = {
            if (st == null) TextButton(onClick = {
                problem = ShareService.start(context, minutes)
            }) { Text("Start sharing", color = Coral) }
            else TextButton(onClick = { ShareService.stop(context) }) { Text("Stop sharing", color = Danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close", color = Mist) } },
    )
}


/** A QR code for [text], as an image (black on white, so any camera reads it). */
private fun qrBitmap(text: String): androidx.compose.ui.graphics.ImageBitmap? = runCatching {
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, 400, 400,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 2))
    val bmp = android.graphics.Bitmap.createBitmap(m.width, m.height, android.graphics.Bitmap.Config.ARGB_8888)
    for (y in 0 until m.height) for (x in 0 until m.width) bmp.setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    bmp.asImageBitmap()
}.getOrNull()
