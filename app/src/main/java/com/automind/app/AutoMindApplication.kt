package com.ruhxmind.app
import android.app.Application
import com.ruhxmind.app.automation.AutomationScheduler
class AutoMindApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AutomationScheduler.ensureScheduled(this)
    }
}
