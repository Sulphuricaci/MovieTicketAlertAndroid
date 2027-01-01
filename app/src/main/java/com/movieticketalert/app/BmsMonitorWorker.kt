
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
    }

    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(
            "movie_alerts",
            Context.MODE_PRIVATE
        )

        val alerts = prefs.getStringSet("alerts", emptySet()) ?: emptySet()
        if (alerts.isEmpty()) return Result.success()

        // Build unique source + city checks from saved alerts.
        val targets = linkedMapOf<String, Triple<String, String, String>>()

        for (alert in alerts) {
            val parts = alert.split("|", limit = 4)
            val city = parts.getOrElse(3) { "Hyderabad" }.trim()

            val citySlug = when (city.lowercase(Locale.ROOT)) {
                "hyderabad" -> "hyderabad"
                "warangal", "hanamkonda", "hanumakonda" -> "warangal"
                else -> null
            } ?: continue

            val selectedSources = parts.getOrElse(2) {
                "BookMyShow, District"
            }.split(",").map { it.trim() }

            for (source in selectedSources) {
                val pageUrl = when (source) {
                    "BookMyShow" -> when (citySlug) {
                        "hyderabad" ->
                            "https://in.bookmyshow.com/explore/movies-hyderabad"
                        "warangal" ->
                            "https://in.bookmyshow.com/explore/movies-warangal"
                        else -> null
                    }

                    "District" -> when (citySlug) {
                        "hyderabad" ->
                            "https://www.district.in/movies/Hyderabad-movie-tickets"
                        "warangal" ->
                            "https://www.district.in/movies/warangal-movie-tickets"
                        else -> null
                    }

                    else -> null
                } ?: continue

                val key = "${source}_$citySlug"
                targets[key] = Triple(source, citySlug, pageUrl)
            }
        }

        var successfulChecks = 0

        for ((key, target) in targets) {
            val source = target.first
            val citySlug = target.second
            val pageUrl = target.third
            if (source == "District") {
                for (alert in alerts) {
                    val parts = alert.split("|", limit = 4)
                    val movieName = parts.getOrElse(0) { "" }.trim()
                    val selectedTheatres = parts.getOrElse(1) { "" }
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }

                    val selectedSources = parts.getOrElse(2) { "" }
                        .split(",").map { it.trim() }

                    val alertCity = parts.getOrElse(3) { "" }.trim()

                    val alertCitySlug = when (alertCity.lowercase(Locale.ROOT)) {
                        "hyderabad" -> "hyderabad"
                        "warangal", "hanamkonda", "hanumakonda" -> "warangal"
                        else -> null
                    }

                    if (
                        alertCitySlug != citySlug ||
                        !selectedSources.contains("District") ||
                        movieName.isBlank()
                    ) continue

                    try {
                        val shows = DistrictAvailabilityChecker.check(
                            movieName,
                            alertCity
                        )

                        if (shows.isNotEmpty()) successfulChecks++

                        for (show in shows) {
                            val showTheatre = show.theatre
                                .lowercase(Locale.ROOT)
                                .replace(Regex("\\s+"), " ")
                                .trim()

                            val theatreMatches = selectedTheatres.any { selected ->
                                val name = selected.lowercase(Locale.ROOT)
                                    .replace(Regex("\\s+"), " ")
                                    .trim()

                                name.isNotBlank() &&
                                    name != "not specified" &&
                                    (name == showTheatre ||
                                     name.contains(showTheatre) ||
                                     showTheatre.contains(name))
                            }

                            if (!theatreMatches) continue

                            val available = show.seats
                                ?: show.areas.sumOf { it.available }

                            val stateKey = (
                                "district_" + movieName + "_" +
                                show.theatre + "_" + show.date + "_" +
                                show.time + "_" + show.language + "_" +
                                show.format
                            ).hashCode().toString()

                            val previous = prefs.getInt(stateKey, -1)

                            if (show.bookable && available > 0 &&
                                (previous <= 0 || available > previous)
                            ) {
                                sendDistrictAvailabilityNotification(
                                    movieName,
                                    show
                                )
                            }

                            prefs.edit().putInt(stateKey, available).apply()
                        }
                    } catch (e: Exception) {
                        // Continue with other saved alerts.
                    }
                }

                continue
            }
            try {
                val connection =
                    URL(pageUrl).openConnection() as HttpURLConnection

                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")

                val page = try {
                    if (connection.responseCode !in 200..299) {
                        continue
                    }
                    connection.inputStream.bufferedReader().use {
                        it.readText()
                    }
                } finally {
                    connection.disconnect()
                }

                if (page.isBlank()) continue
                successfulChecks++

                val hash = MessageDigest.getInstance("SHA-256")
                    .digest(page.toByteArray())
                    .joinToString("") { "%02x".format(it) }

                val hashKey = "${key}_page_hash"
                val oldHash = prefs.getString(hashKey, null)

                // First successful check stores a baseline.
                // Later page changes trigger a verification notification.
                if (oldHash != null && oldHash != hash) {
                    for (alert in alerts) {
                        val parts = alert.split("|", limit = 4)

                        val movieName =
                            parts.getOrElse(0) { "" }.trim()

                        val selectedTheatres =
                            parts.getOrElse(1) { "Not specified" }.trim()

                        val selectedSources = parts.getOrElse(2) {
                            "BookMyShow, District"
                        }.split(",").map { it.trim() }

                        val alertCity = parts.getOrElse(3) {
                            "Hyderabad"
                        }.trim()

                        val alertCitySlug =
                            when (alertCity.lowercase(Locale.ROOT)) {
                                "hyderabad" -> "hyderabad"
                                "warangal", "hanamkonda", "hanumakonda" ->
                                    "warangal"
                                else -> null
                            }

                        if (
                            alertCitySlug == citySlug &&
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

                prefs.edit().putString(hashKey, hash).apply()

            } catch (e: Exception) {
                // Continue checking other city/source pages.
            }
        }

        return if (successfulChecks > 0) {
            Result.success()
        } else {
            Result.retry()
        }
    }

private fun sendDistrictAvailabilityNotification(
    movieName: String,
    show: DistrictShow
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

    val availableSeats = show.seats
        ?: show.areas.sumOf { it.available }

    val bookingIntent = Intent(
        Intent.ACTION_VIEW,
        Uri.parse(show.bookingUrl)
    ).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    val pendingIntent = PendingIntent.getActivity(
        applicationContext,
        (movieName + show.theatre + show.date + show.time).hashCode(),
        bookingIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 23) {
                PendingIntent.FLAG_IMMUTABLE
            } else {
                0
            }
    )

    val message = """
Movie: $movieName
Theatre: ${show.theatre}
Date: ${show.date}
Time: ${show.time}
Available seats: $availableSeats
Language: ${show.language}
Format: ${show.format}
Source: District
    """.trimIndent()

    val builder = if (Build.VERSION.SDK_INT >= 26) {
        Notification.Builder(applicationContext, "movie_alerts")
    } else {
        Notification.Builder(applicationContext)
    }

    val notification = builder
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("🎬 Tickets Available • District")
        .setContentText("$movieName — ${show.theatre}")
        .setStyle(Notification.BigTextStyle().bigText(message))
        .setContentIntent(pendingIntent)
        .setAutoCancel(true)
        .build()

    manager.notify(
        (movieName + show.theatre + show.date + show.time).hashCode(),
        notification
    )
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
