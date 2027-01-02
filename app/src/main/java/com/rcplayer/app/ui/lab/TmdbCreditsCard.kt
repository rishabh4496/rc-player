package com.rcplayer.app.ui.lab

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rcplayer.app.R
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.ui.components.rcSurface

/** "Credits" entry in Settings: the official TMDB logo, the required notice, and a link to TMDB. */
@Composable
internal fun TmdbCreditsCard() {
    val p = RcTheme.palette
    val uriHandler = LocalUriHandler.current

    Column(
        Modifier
            .fillMaxWidth()
            .rcSurface()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Credits", color = p.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        Text(
            "Optional movie and TV artwork and details come from The Movie Database (TMDB).",
            color = p.textMuted,
            fontSize = 12.sp,
        )
        // Logo keeps the official 273.42 : 35.52 proportion; Fit scales it uniformly, so it is never stretched.
        Image(
            painter = painterResource(R.drawable.tmdb_logo_blue_short),
            contentDescription = "The Movie Database (TMDB) logo",
            contentScale = ContentScale.Fit,
            modifier = Modifier.width(154.dp).height(20.dp),
        )
        Text(TmdbAttribution.NOTICE, color = p.textMuted, fontSize = 12.sp)
        TextButton(
            onClick = { uriHandler.openUri(TmdbAttribution.URL) },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text("Visit themoviedb.org")
        }
    }
}
