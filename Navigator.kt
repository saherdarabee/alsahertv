package com.alsaher.tv.ui

import android.app.Activity
import android.content.Intent
import com.alsaher.tv.data.Kind
import com.alsaher.tv.data.MediaItem
import com.alsaher.tv.data.Playable
import com.alsaher.tv.data.PlayerQueue

object Navigator {

    /** القناة تشتغل فوراً (مع باقي قنوات نفس الصف)، والفيلم/المسلسل يفتح صفحة التفاصيل. */
    fun open(activity: Activity, item: MediaItem, siblings: List<MediaItem>) {
        when (item.kind) {
            Kind.CHANNEL -> {
                val channels = siblings.filter { it.kind == Kind.CHANNEL && !it.streamUrl.isNullOrBlank() }
                    .ifEmpty { listOf(item) }
                val index = channels.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                playChannels(activity, channels, index)
            }
            Kind.MOVIE, Kind.SERIES -> DetailsActivity.start(activity, item.id)
            Kind.ACTION -> Unit
        }
    }

    fun playChannels(activity: Activity, channels: List<MediaItem>, index: Int) {
        val queue = channels.mapNotNull { ch ->
            val url = ch.streamUrl ?: return@mapNotNull null
            Playable(ch.title, url, ch.headers)
        }
        if (queue.isEmpty()) return
        PlayerQueue.set(queue, index, live = true)
        activity.startActivity(Intent(activity, PlayerActivity::class.java))
    }
}
