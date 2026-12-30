package com.rcplayer.app.platform

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.rcplayer.app.MainActivity
import com.rcplayer.app.R
import com.rcplayer.app.core.model.NetworkHostProfile

object RcShortcutsManager {
    const val EXTRA_NAV_TARGET = "rc_nav_target"
    const val TARGET_FAVORITES = "favorites"
    const val TARGET_NETWORK_SCAN = "network_scan"
    const val TARGET_RECENT = "recent"
    const val EXTRA_HOST_ID = "rc_host_id"

    fun syncDynamicShortcuts(context: Context, favoriteHosts: List<NetworkHostProfile>) {
        runCatching {
            val maxCount = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context).coerceAtMost(4)
            if (maxCount <= 0) return

            val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            val shortcuts = buildList {
                add(
                    ShortcutInfoCompat.Builder(context, "rc_favorites")
                        .setShortLabel("Favorites")
                        .setLongLabel("Favorites")
                        .setIcon(icon)
                        .setIntent(launchIntent(context, TARGET_FAVORITES))
                        .build(),
                )
                add(
                    ShortcutInfoCompat.Builder(context, "rc_network_scan")
                        .setShortLabel("Scan Wi-Fi")
                        .setLongLabel("Scan Wi-Fi")
                        .setIcon(icon)
                        .setIntent(launchIntent(context, TARGET_NETWORK_SCAN))
                        .build(),
                )

                val topFavorites = favoriteHosts
                    .distinctBy { it.id }
                    .let { hosts ->
                        val starred = hosts.filter { it.isFavorite }
                        if (starred.isNotEmpty()) starred else hosts
                    }
                    .take(2)

                if (topFavorites.isNotEmpty()) {
                    topFavorites.forEachIndexed { index, host ->
                        val label = host.displayName.trim().ifEmpty { host.host.ifBlank { "Saved Host" } }
                        val shortcutId = host.id.trim().ifEmpty { "host_$index" }
                        add(
                            ShortcutInfoCompat.Builder(context, "rc_host_$shortcutId")
                                .setShortLabel(label.take(25))
                                .setLongLabel(label)
                                .setIcon(icon)
                                .setIntent(launchIntent(context, TARGET_FAVORITES, host.id))
                                .build(),
                        )
                    }
                } else {
                    add(
                        ShortcutInfoCompat.Builder(context, "rc_recent")
                            .setShortLabel("Recent")
                            .setLongLabel("Recent")
                            .setIcon(icon)
                            .setIntent(launchIntent(context, TARGET_RECENT))
                            .build(),
                    )
                }
            }.take(maxCount)

            ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
        }
    }

    private fun launchIntent(context: Context, target: String, hostId: String? = null): Intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_NAV_TARGET, target)
            if (!hostId.isNullOrBlank()) {
                putExtra(EXTRA_HOST_ID, hostId)
            }
        }
}
