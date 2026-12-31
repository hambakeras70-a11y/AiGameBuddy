package com.example.aigamebuddy

import android.app.Application
import android.util.Log
import java.io.PrintWriter
import java.io.StringWriter

class AiGameBuddyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppDiagnosticLog.record(this, "app_process_started")
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val trace = StringWriter().also { writer ->
                    throwable.printStackTrace(PrintWriter(writer))
                }.toString().take(12000)
                val prefs = getSharedPreferences("app_diagnostic_events", MODE_PRIVATE)
                val crashText = buildString {
                    append("UNCAUGHT_CRASH thread=")
                    append(thread.name)
                    append("; type=")
                    append(throwable.javaClass.name)
                    append("; message=")
                    append(throwable.message ?: "(tanpa pesan)")
                    append("\n")
                    append(trace)
                }
                // commit() is intentional here: the process is about to terminate.
                prefs.edit()
                    .putString("last_uncaught_crash", crashText)
                    .putLong("last_uncaught_crash_at", System.currentTimeMillis())
                    .commit()
                Log.e("AiGameBuddy", "Uncaught application crash recorded", throwable)
            } catch (loggingError: Exception) {
                Log.e("AiGameBuddy", "Failed to persist crash diagnostics", loggingError)
            } finally {
                previousHandler?.uncaughtException(thread, throwable)
            }
        }
    }
}
