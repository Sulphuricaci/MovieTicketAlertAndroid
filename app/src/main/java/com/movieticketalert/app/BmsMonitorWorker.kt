
package com.movieticketalert.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BmsMonitorWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    companion object {
        const val UNIQUE_WORK = "movie_ticket_monitor"

        private val PAGES = mapOf(
            "BookMyShow" to "https://in.bookmyshow.com/explore/movies-hyderabad",
            "District" to "https://www.district.in/movies/Hyderabad-movie-tickets"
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
                        val parts = alert.split("|", limit = 3)

                        val movieName = parts.getOrElse(0) { "" }.trim()
                        val selectedTheatres =
                            parts.getOrElse(1) { "Not specified" }.trim()

                        // Old saved alerts without a source field
                        // continue monitoring both sources.
                        val selectedSources = parts.getOrElse(2) {
                            "BookMyShow, District"
                        }.split(",").map { it.trim() }

                        if (
                            selectedSources.contains(source) &&
                            movieName.isNotEmpty() &&
                            page.contains(movieName, ignoreCase = true)
                        ) {
                            sendDetailedNotification(
                                source,
                                movieName,
                                selectedTheatres,
                                pageUrl
                            )
                        }
                    }
                }

                prefs.edit().putString(key, hash).apply()

            } catch (e: Exception) {
                // Continue checking the other source.
            }
        }

        return if (successfulChecks > 0) {
            Result.success()
        } else {
            Result.retry()
        }
    }

    private fun sendDetailedNotification(
        source: String,
        movieName: String,
        selectedTheatres: String,
        pageUrl: String
    ) {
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

        val openBookingPage = Intent(
            Intent.ACTION_VIEW,
            Uri.parse(pageUrl)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 23) {
                PendingIntent.FLAG_IMMUTABLE
            } else {
                0
            }

        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            (source + movieName).hashCode(),
            openBookingPage,
            flags
        )

        val updatedAt = SimpleDateFormat(
            "dd MMM yyyy, hh:mm a",
            Locale.getDefault()
        ).format(Date())

        val fullMessage = """
Movie: $movieName
Source: $source
Theatres selected: $selectedTheatres
Status: Public listing page changed — please verify.
Seats: Not verified
Available count: Not available
Updated: $updatedAt
Booking: $pageUrl

Note: A page change does not confirm ticket availability.
        """.trimIndent()

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(applicationContext, "movie_alerts")
        } else {
            Notification.Builder(applicationContext)
        }

        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("🎬 Movie Ticket Alert • $source")
            .setContentText("$movieName: Listing changed — please verify")
            .setStyle(Notification.BigTextStyle().bigText(fullMessage))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        manager.notify(
            (source + movieName).hashCode(),
            notification
        )
    }
}
