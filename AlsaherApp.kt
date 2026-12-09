package com.alsaher.tv

import android.app.Application
import com.alsaher.tv.sync.SyncWorker

class AlsaherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // تحديث المحتوى تلقائياً في الخلفية كل بضع ساعات
        SyncWorker.schedule(this)
    }
}
