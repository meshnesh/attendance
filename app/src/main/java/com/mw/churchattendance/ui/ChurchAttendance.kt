package com.mw.churchattendance.ui

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.google.firebase.firestore.FirebaseFirestore
import com.mw.churchattendance.BuildConfig
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class ChurchAttendance : Application() {

    override fun onCreate() {
        super.onCreate()

        // The palette in values/colors.xml is light-only — there are no values-night variants,
        // so on a device set to dark mode DayNight flips the text to white while the surfaces
        // stay white, and the UI disappears. Pin the app to light until a dark palette exists.
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)

        if (BuildConfig.DEBUG && BuildConfig.HAS_FIREBASE) {
            // Firestore reports almost every backend problem as "client is offline". Verbose
            // logging surfaces the real gRPC status instead.
            FirebaseFirestore.setLoggingEnabled(true)
        }

        if (BuildConfig.HAS_FIREBASE) {
            // Reports from release builds only. A crash on a developer's handset is one they are
            // standing in front of and can reproduce; the reports worth having are the ones from
            // a volunteer's phone at 09:55 on a Sunday, which nobody will ever reproduce and
            // which will have been handed back by Monday.
            runCatching {
                FirebaseCrashlytics.getInstance()
                    .isCrashlyticsCollectionEnabled = !BuildConfig.DEBUG
            }
        }

        // Seeding writes to Firestore, which the rules only allow for signed-in staff, so it
        // cannot run at startup any more. HomeViewModel triggers it once a session exists.
    }
}
