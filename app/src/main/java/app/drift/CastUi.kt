package app.drift

import android.view.ContextThemeWrapper
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory

/** The standard Cast button: lists Chromecasts on the Wi-Fi, and hides itself when there are none. */
@Composable
fun CastButton(modifier: Modifier = Modifier) {
    if (androidx.compose.ui.platform.LocalInspectionMode.current) return // previews and screenshots
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val themed = ContextThemeWrapper(ctx, androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
            MediaRouteButton(themed).also { b ->
                runCatching { CastButtonFactory.setUpMediaRouteButton(ctx.applicationContext, b) }
            }
        },
    )
}
