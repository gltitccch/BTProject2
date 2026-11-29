package com.example.btproject2

import android.app.Application
import com.example.btproject2.services.MilestoneNotificationManager
import com.example.btproject2.services.SecurityAlertNotificationManager
import com.example.btproject2.utils.ThemePreferences

/**
 * Custom Application class for KinTrace.
 * Initializes the global theme engine from ThemePreferences on process launch
 * and configures native Android Lock Screen channels.
 */
class KinTraceApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        val savedTheme = ThemePreferences.getThemeMode(this)
        ThemePreferences.applyTheme(savedTheme)

        // Initialize Android notification channels and daily 8:00 AM alarm
        MilestoneNotificationManager.createNotificationChannel(this)
        SecurityAlertNotificationManager.createNotificationChannel(this)
        MilestoneNotificationManager.scheduleDailyMorningAlarm(this)
    }
}

