
package com.movieticketalert.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class DistrictShow(
    val theatre: String,
    val date: String,
    val time: String,
    val seats: Int?,
    val bookable: Boolean,
    val language: String,
    val format: String,
    val areas: List<SeatArea>,
    val bookingUrl: String
)

data class SeatArea(
    val name: String,
    val available: Int,
    val total: Int
)

object DistrictAvailabilityChecker {

    private const val BASE_URL = "https://www.district.in"

    private val movieLinkRegex = Regex(
        """/movies/([a-z0-9-]+?)-movie-tickets(?:-in-[a-z0-9-]+?)?-(MV\d+)""",
        RegexOption.IGNORE_CASE
    )

    private val nextDataRegex = Regex(
        """<script id="__NEXT_DATA__"[^>]*>(.*?)</script>""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    fun check(
        movie: String,
        city: String
    ): List<DistrictShow> {

        require(movie.isNotBlank()) { "Movie name is empty" }
        require(city.isNotBlank()) { "City is empty" }

        val movieSlug = slugify(movie)
        val citySlug = slugify(city)

        val listingHtml = fetch("$BASE_URL/movies/")

        val match = movieLinkRegex.findAll(listingHtml)
            .firstOrNull {
                slugify(it.groupValues[1]).startsWith(movieSlug)
            } ?: return emptyList()

        val moviePageUrl =
            "$BASE_URL/movies/${match.groupValues[1]}" +
            "-movie-tickets-in-$citySlug-${match.groupValues[2]}"

        val movieHtml = fetch(moviePageUrl)
        val data = parseNextData(movieHtml)
            ?: throw IllegalStateException(
                "District movie page data not found"
            )

        return parseShows(data, moviePageUrl)
            .distinctBy {
                "${it.theatre}|${it.date}|${it.time}|" +
                "${it.language}|${it.format}"
            }
    }

    private fun fetch(url: String): String {
        val connection =
            URL(url).openConnection() as HttpURLConnection

        try {
            connection.connectTimeout = 15000
            connection.readTimeout = 20000
            connection.requestMethod = "GET"
            connection.setRequestProperty(
                "User-Agent",
                "Mozilla/5.0"
            )
            connection.setRequestProperty(
                "Accept",
                "text/html,application/xhtml+xml"
            )

            val status = connection.responseCode

            if (status !in 200..299) {
                throw IllegalStateException(
                    "District returned HTTP $status"
                )
            }

            return connection.inputStream
                .bufferedReader()
                .use { it.readText() }

        } finally {
            connection.disconnect()
        }
    }

    private fun parseNextData(html: String): JSONObject? {
        val match = nextDataRegex.find(html) ?: return null

        return try {
            JSONObject(match.groupValues[1])
        } catch (e: Exception) {
            null
        }
    }

    private fun parseShows(
        data: JSONObject,
        pageUrl: String
    ): List<DistrictShow> {

        val results = mutableListOf<DistrictShow>()

        walk(data) { item ->

            val cinema = item.optJSONObject("cinemaInfo")
                ?: return@walk

            val sessions = item.optJSONArray("sessions")
                ?: return@walk

            val theatreName = cinema.optString("name")
            if (theatreName.isBlank()) return@walk

            for (index in 0 until sessions.length()) {

                val session = sessions.optJSONObject(index)
                    ?: continue

                val date = session.optString("showDate")
                if (date.isBlank()) continue

                val availableSeats =
                    if (session.has("avail") &&
                        !session.isNull("avail")) {
                        session.optInt("avail")
                    } else {
                        null
                    }

                val areas = mutableListOf<SeatArea>()
                val areaArray =
                    session.optJSONArray("areas") ?: JSONArray()

                for (areaIndex in 0 until areaArray.length()) {
                    val area =
                        areaArray.optJSONObject(areaIndex)
                            ?: continue

                    if (!area.has("sAvail")) continue

                    areas.add(
                        SeatArea(
                            name = area.optString(
                                "label",
                                area.optString("code", "Unknown")
                            ),
                            available = area.optInt("sAvail"),
                            total = area.optInt("sTotal")
                        )
                    )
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
                results.add(
                    DistrictShow(
                        theatre = theatreName,
                        date = date,
                        time = session.optString("showTimeText"),
                        seats = availableSeats,
                        bookable = (availableSeats != null && availableSeats > 0) ||
    areas.any { it.available > 0 },
                        language = session.optString("lang"),
                        format = session.optString("scrnFmt"),
                        areas = areas,
                        bookingUrl = pageUrl
                    )
                )
            }
        }

        return results
    }

    private fun walk(
        value: Any?,
        action: (JSONObject) -> Unit
    ) {
        when (value) {
            is JSONObject -> {
                action(value)

                val keys = value.keys()
                while (keys.hasNext()) {
                    walk(value.opt(keys.next()), action)
                }
            }

            is JSONArray -> {
                for (index in 0 until value.length()) {
                    walk(value.opt(index), action)
                }
            }
        }
    }

    private fun slugify(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
    }
}
