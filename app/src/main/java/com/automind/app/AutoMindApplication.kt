package com.ruhxmind.app
import android.app.Application
import com.ruhxmind.app.automation.AutomationScheduler
import com.ruhxmind.app.security.FirebaseAppCheckSetup
class AutoMindApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebaseAppCheckSetup.install(this)
        AutomationScheduler.ensureScheduled(this)
    }
}
