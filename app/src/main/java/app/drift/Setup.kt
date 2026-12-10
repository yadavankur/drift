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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * First-launch setup (#46): "Just me" or "Family", with the listeners' names. Shown once, before
 * the tour. "Just me" hides the other listeners everywhere; it can be changed in the bold settings.
 */
@Composable
fun SetupScreen() {
    val context = LocalContext.current
    var family by remember { mutableStateOf(false) }
    val names = remember { mutableStateListOf<String>().apply { addAll(Profiles.names.take(Profiles.LISTENERS)) } }

    DriftTheme(Skin.Base) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Ink)
                .clickable(enabled = false) {} // nothing behind it reacts
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Spacer(Modifier.height(24.dp))
                Text("Who listens on this phone?", color = TextHi, style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold)
                Text("Each listener gets their own shuffle that learns, their own ♥ and lists. You can change this later.",
                    color = Mist, style = MaterialTheme.typography.bodyMedium)

                Choice("Just me", "One listener. Nothing else to switch.", selected = !family) { family = false }
                Choice("Family", "Up to three listeners, plus a Guest who listens without changing anything.",
                    selected = family) { family = true }

                val count = if (family) Profiles.LISTENERS else 1
                for (i in 0 until count) {
                    OutlinedTextField(
                        value = names[i],
                        onValueChange = { names[i] = it.take(24) },
                        singleLine = true,
                        label = { Text(if (i == 0) "Your name" else "Listener ${i + 1}") },
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextHi, unfocusedTextColor = TextHi,
                            focusedBorderColor = Coral, unfocusedBorderColor = Mist,
                            focusedLabelColor = Coral, unfocusedLabelColor = Mist, cursorColor = Coral,
                        ),
                    )
                }

                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { Profiles.finishSetup(context, family, names.toList()) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Coral, contentColor = Ink),
                ) { Text("Start", fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun Choice(title: String, text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Deep)
            .border(2.dp, if (selected) Coral else Deep, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = TextHi, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(text, color = Mist, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(12.dp))
        Text(if (selected) "●" else "○", color = if (selected) Coral else Mist)
    }
}
