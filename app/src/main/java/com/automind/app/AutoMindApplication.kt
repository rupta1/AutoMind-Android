package com.automind.app
import android.app.Application
import com.automind.app.automation.AutomationScheduler
class AutoMindApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AutomationScheduler.ensureScheduled(this)
    }
}
