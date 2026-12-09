package com.alsaher.tv.data

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences("alsaher", Context.MODE_PRIVATE)

    fun favorites(ctx: Context): Set<String> =
        sp(ctx).getStringSet("favorites", null)?.toSet() ?: emptySet()

    fun isFavorite(ctx: Context, id: String): Boolean = id in favorites(ctx)

    /** يرجع true إذا تمت الإضافة، false إذا تمت الإزالة. */
    fun toggleFavorite(ctx: Context, id: String): Boolean {
        val set = favorites(ctx).toMutableSet()
        val added = if (id in set) {
            set.remove(id)
            false
        } else {
            set.add(id)
            true
        }
        sp(ctx).edit().putStringSet("favorites", set).apply()
        return added
    }

    private fun posKey(url: String) = "pos_" + Integer.toHexString(url.hashCode()) + "_" + url.length

    fun position(ctx: Context, url: String): Long = sp(ctx).getLong(posKey(url), 0L)

    fun savePosition(ctx: Context, url: String, positionMs: Long) {
        sp(ctx).edit().putLong(posKey(url), positionMs).apply()
    }

    fun clearPosition(ctx: Context, url: String) {
        sp(ctx).edit().remove(posKey(url)).apply()
    }

    var lastUpdateCheck: Long = 0L
}
