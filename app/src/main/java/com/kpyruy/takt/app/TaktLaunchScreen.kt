package com.kpyruy.takt.app

import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.viewinterop.AndroidView
import com.kpyruy.takt.R
import com.kpyruy.takt.core.model.UiKey
import com.kpyruy.takt.core.ui.i18n.t

@Composable
internal fun TaktLaunchScreen() {
    val loading = t(UiKey.TEXT_LOADING_SCHEDULE)
    Box(Modifier.fillMaxSize().background(colorResource(R.color.takt_launch_background)), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context -> ImageView(context).apply { setImageResource(R.mipmap.ic_launcher) } },
            modifier = Modifier.size(dimensionResource(R.dimen.takt_launch_icon_size)),
            update = { it.contentDescription = loading },
        )
    }
}
