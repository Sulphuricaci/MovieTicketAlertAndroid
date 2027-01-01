package com.movieticketalert.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class BmsMonitorWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    companion object {
        const val UNIQUE_WORK = "movie_ticket_monitor"

        private val PAGES = mapOf(
            "bms" to "https://in.bookmyshow.com/explore/movies-hyderabad",
            "district" to "https://www.district.in/movies/Hyderabad-movie-tickets"
        )
    }

    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(
            "movie_alerts",
            Context.MODE_PRIVATE
        )

        val alerts = prefs.getStringSet("alerts", emptySet()) ?: emptySet()
        if (alerts.isEmpty()) return Result.success()

        var successfulChecks = 0

        for ((source, pageUrl) in PAGES) {
            try {
                val connection = URL(pageUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")

                val page = connection.inputStream.bufferedReader().use {
                    it.readText()
                }
                connection.disconnect()

                if (page.isBlank()) continue
                successfulChecks++

                val hash = MessageDigest.getInstance("SHA-256")
                    .digest(page.toByteArray())
                    .joinToString("") { "%02x".format(it) }

                val key = "${source}_page_hash"
                val oldHash = prefs.getString(key, null)

                if (oldHash != null && oldHash != hash) {
                    for (alert in alerts) {
                        val movieName = alert.substringBefore("|").trim()

                        if (movieName.isNotEmpty() &&
                            page.contains(movieName, ignoreCase = true)
                        ) {
                            sendNotification(
                                "$source listing changed",
                                "$movieName: Check ticket availability."
                            )
                        }
                    }
                }

                prefs.edit().putString(key, hash).apply()

            } catch (e: Exception) {
                // Continue checking the other public page.
            }
        }

        return if (successfulChecks > 0) Result.success() else Result.retry()
    }

    private fun sendNotification(title: String, message: String) {
        val manager = applicationContext.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    "movie_alerts",
                    "Movie Ticket Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(applicationContext, "movie_alerts")
        } else {
            Notification.Builder(applicationContext)
        }

        manager.notify(
            System.currentTimeMillis().toInt(),
            builder
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(message)
                .setAutoCancel(true)
                .build()
        )
    }
}
