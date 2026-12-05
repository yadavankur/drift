package app.drift

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Build a rule playlist: rows of [Field] [operator] [values], matched all/any,
 * with one level of groups, a live count and preview, and an optional "Type it" text mode.
 */
@Composable
fun RuleBuilderDialog(
    title: String,
    initialName: String,
    initial: Smart.Group,
    preview: (Smart.Group) -> Pair<Int, List<String>>,
    onSave: (String, Smart.Group) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var group by remember { mutableStateOf(initial) }
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(Smart.format(initial)) }
    var error by remember { mutableStateOf<String?>(null) }
    val (count, first) = remember(group) { preview(group) }
    val canSave = error == null && hasValue(group)

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Ink)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = TextHi) }
                Text(title, color = TextHi, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { onSave(name, group) }, enabled = canSave) {
                    Text("Save", color = if (canSave) Coral else Mist, fontWeight = FontWeight.Bold)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                Field(name, { name = it }, "Playlist name")
                Spacer(Modifier.height(14.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (typing) "Typing the rules" else "Rules", color = Mist, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        if (!typing) {
                            text = Smart.format(group)
                            error = null
                        }
                        typing = !typing
                    }) { Text(if (typing) "Use the builder" else "Type it", color = Foam) }
                }

                if (typing) {
                    Field(
                        text,
                        { t ->
                            text = t
                            try {
                                group = Smart.parse(t)
                                error = null
                            } catch (e: Smart.ParseError) {
                                error = e.message
                            }
                        },
                        "title contains (Zelda, Kirby)",
                        mono = true,
                        single = false,
                    )
                    Text(
                        error ?: "e.g. title has word OST and title doesn't contain ghost",
                        color = if (error != null) Danger else Mist,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    GroupEditor(group, top = true, onChange = { group = it }, onRemove = null)
                }

                Spacer(Modifier.height(18.dp))
                Text(
                    when (count) {
                        0 -> "No songs match yet"
                        1 -> "1 song matches"
                        else -> "$count songs match"
                    },
                    color = Foam,
                    fontWeight = FontWeight.Bold,
                )
                first.forEach {
                    Text(it, color = TextHi, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp))
                }
                if (count > first.size) Text("…and ${count - first.size} more", color = Mist, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private val Danger = androidx.compose.ui.graphics.Color(0xFFFF6B6B)

private fun hasValue(n: Smart.Node): Boolean = when (n) {
    is Smart.Rule -> n.values.any { it.isNotBlank() }
    is Smart.Group -> n.items.any { hasValue(it) }
}

@Composable
private fun GroupEditor(g: Smart.Group, top: Boolean, onChange: (Smart.Group) -> Unit, onRemove: (() -> Unit)?) {
    val box = if (top) Modifier else Modifier
        .padding(top = 8.dp)
        .border(1.dp, Mist.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
        .padding(10.dp)
    Column(box) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Match", color = TextHi)
            Spacer(Modifier.width(6.dp))
            Pick(
                if (g.matchAll) "all" else "any",
                listOf("all", "any"),
            ) { onChange(g.copy(matchAll = it == "all")) }
            Text(if (top) "of these" else "of these (group)", color = TextHi, modifier = Modifier.weight(1f))
            if (onRemove != null) IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove group", tint = Mist) }
        }
        g.items.forEachIndexed { i, n ->
            fun put(x: Smart.Node) = onChange(g.copy(items = g.items.toMutableList().also { it[i] = x }))
            fun drop() = onChange(g.copy(items = g.items.toMutableList().also { it.removeAt(i) }))
            when (n) {
                is Smart.Rule -> RuleRow(n, onChange = { put(it) }, onRemove = { drop() })
                is Smart.Group -> GroupEditor(n, top = false, onChange = { put(it) }, onRemove = { drop() })
            }
        }
        Row {
            TextButton(onClick = { onChange(g.copy(items = g.items + Smart.Rule())) }) { Text("+ Add rule", color = Coral) }
            if (top) TextButton(onClick = {
                onChange(g.copy(items = g.items + Smart.Group(matchAll = !g.matchAll, items = listOf(Smart.Rule()))))
            }) { Text("+ Add group", color = Coral) }
        }
    }
}

@Composable
private fun RuleRow(r: Smart.Rule, onChange: (Smart.Rule) -> Unit, onRemove: () -> Unit) {
    // Values are typed as one line, separated by commas ("Zelda, Kirby" = either of them).
    fun split(t: String) = t.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    var raw by remember { mutableStateOf(r.values.joinToString(", ")) }
    if (split(raw) != r.values) raw = r.values.joinToString(", ") // changed from outside (e.g. a row removed above)
    Column(
        Modifier
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Deep)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pick(r.field.label, Smart.Field.entries.map { it.label }) { l -> onChange(r.copy(field = Smart.Field.entries.first { it.label == l })) }
            Spacer(Modifier.width(6.dp))
            Pick(r.op.label, Smart.Op.entries.map { it.label }) { l -> onChange(r.copy(op = Smart.Op.entries.first { it.label == l })) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) { Icon(Icons.Rounded.Close, "Remove rule", tint = Mist) }
        }
        Field(raw, { t ->
            raw = t
            onChange(r.copy(values = split(t)))
        }, "e.g. Zelda, Kirby (commas = any of them)")
        if (r.op == Smart.Op.CONTAINS || r.op == Smart.Op.NOT_CONTAINS) {
            Row(
                Modifier
                    .clickable { onChange(r.copy(wholeWord = !r.wholeWord)) }
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(if (r.wholeWord) "☑" else "☐", color = if (r.wholeWord) Coral else Mist)
                Spacer(Modifier.width(6.dp))
                Text("Whole word only (so OST doesn't match Ghost)", color = Mist, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Pick(current: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            "$current ▾",
            color = Amber,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { open = true }
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Deep) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(o, color = if (o == current) Coral else TextHi) }, onClick = {
                    open = false
                    onPick(o)
                })
            }
        }
    }
}

@Composable
private fun Field(
    value: String,
    onValue: (String) -> Unit,
    hint: String,
    mono: Boolean = false,
    single: Boolean = true,
    onDone: (() -> Unit)? = null,
) {
    TextField(
        value = value,
        onValueChange = onValue,
        singleLine = single,
        minLines = if (single) 1 else 3,
        placeholder = { Text(hint, color = Mist) },
        textStyle = if (mono) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
        keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        modifier = Modifier.fillMaxWidth(),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Deep,
            unfocusedContainerColor = Deep,
            cursorColor = Coral,
            focusedIndicatorColor = Coral,
            focusedTextColor = TextHi,
            unfocusedTextColor = TextHi,
        ),
    )
}
