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
        private const val PAGE =
            "https://in.bookmyshow.com/explore/movies-hyderabad"
    }

    override fun doWork(): Result {
        return try {
            val connection = URL(PAGE).openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 15000
            connection.requestMethod = "GET"
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0"
            )

            val page = connection.inputStream.bufferedReader().use {
                it.readText()
            }
            connection.disconnect()

            if (page.isBlank()) return Result.retry()

            val hash = MessageDigest.getInstance("SHA-256")
                .digest(page.toByteArray())
                .joinToString("") { "%02x".format(it) }

            val prefs = applicationContext.getSharedPreferences(
                "movie_alerts",
                Context.MODE_PRIVATE
            )

            val oldHash = prefs.getString("bms_page_hash", null)

            if (oldHash == null) {
                prefs.edit().putString("bms_page_hash", hash).apply()
                return Result.success()
            }

            if (oldHash != hash) {
                val alerts = prefs.getStringSet("alerts", emptySet()) ?: emptySet()

                alerts.forEach { alert ->
                    val movieName = alert.substringBefore("|").trim()

                    if (movieName.isNotEmpty() &&
                        page.contains(movieName, ignoreCase = true)
                    ) {
                        sendNotification(
                            "Movie listing changed",
                            "$movieName: BookMyShow Hyderabad page changed. Please check availability."
                        )
                    }
                }

                prefs.edit().putString("bms_page_hash", hash).apply()
            }

            Result.success()

        } catch (e: Exception) {
            Result.retry()
        }
    }

    private fun sendNotification(title: String, message: String) {
        val manager = applicationContext.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager

        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                "movie_alerts",
                "Movie Ticket Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            manager.createNotificationChannel(channel)
        }

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(applicationContext, "movie_alerts")
        } else {
            Notification.Builder(applicationContext)
        }

        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .build()

        manager.notify(
            System.currentTimeMillis().toInt(),
            notification
        )
    }
}
