package app.drift

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Picks what a Shuffle widget plays (#68): everything, Favourites, or one of your lists. Opens when
 * the widget is placed (optional on Android 12+) and again from "Reconfigure" on a long-press.
 * Only acts for a widget that really is one of Drift's Shuffle widgets.
 */
class WidgetSetup : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Cancelled unless a choice is made.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val info = runCatching { AppWidgetManager.getInstance(this).getAppWidgetInfo(id) }.getOrNull()
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || info?.provider != ComponentName(this, ShuffleWidgetReceiver::class.java)) {
            finish()
            return
        }
        Profiles.init(this)
        val store = PlaylistStore.get(this)
        val choices = buildList {
            add("shuffle:all" to "Shuffle everything")
            add("shuffle:pl:${Profiles.favId()}" to "Favourites")
            add("shuffle:auto:recent" to "Recently added")
            add("shuffle:auto:top" to "Most played")
            store.playlists.filter { it.isMine && !it.isFavourites }.forEach { add("shuffle:pl:${it.id}" to it.name) }
        }
        setContent {
            DriftTheme(Skin.Base) {
                Column(Modifier.fillMaxSize().background(Ink).statusBarsPadding().navigationBarsPadding()) {
                    Text("What should this widget shuffle?", color = TextHi, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(20.dp))
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(choices) { (list, name) ->
                            Text(
                                name, color = TextHi, style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.fillMaxWidth().clickable { choose(id, list, name) }.padding(horizontal = 20.dp, vertical = 16.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun choose(id: Int, list: String, name: String) {
        Widgets.setList(this, id, list, name.removePrefix("Shuffle ").replaceFirstChar { it.uppercase() })
        MainScope().launch {
            runCatching {
                val glanceId = GlanceAppWidgetManager(this@WidgetSetup).getGlanceIdBy(id)
                ShuffleWidget().update(this@WidgetSetup, glanceId)
            }
            setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
            finish()
        }
    }
}
