package com.me.usageloggerpro

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

class UsageWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        try {
            Collector.sample(applicationContext)
        } catch (e: Exception) {
        }
        return Result.success()
    }
}
