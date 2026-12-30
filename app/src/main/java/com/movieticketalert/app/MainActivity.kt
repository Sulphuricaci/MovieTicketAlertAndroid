
package com.movieticketalert.app

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*
import android.Manifest

class MainActivity : Activity() {

    private val gold = Color.rgb(232, 180, 65)
    private val dark = Color.rgb(15, 15, 18)

    private val theatres = listOf(
        "Prasads",
        "Allu Cinemas Dolby",
        "Sudarshan 35MM",
        "All Hyderabad Theatres"
    )

    private lateinit var movie: EditText
    private lateinit var alertsList: LinearLayout

    private val selectedAlerts = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        createNotificationChannel()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                100
            )
        }

        buildScreen()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                "movie_alerts",
                "Movie Ticket Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )

            channel.description =
                "Movie ticket availability notifications"

            val manager =
                getSystemService(NotificationManager::class.java)

            manager.createNotificationChannel(channel)
        }
    }

    private fun sendNotification(
        title: String,
        message: String
    ) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(
                this,
                "Please allow notification permission",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, "movie_alerts")
        } else {
            Notification.Builder(this)
        }

        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setAutoCancel(true)
            .build()

        val manager =
            getSystemService(NotificationManager::class.java)

        manager.notify(
            System.currentTimeMillis().toInt(),
            notification
        )
    }

    private fun buildScreen() {

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(dark)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 30, 22, 30)
        }

        val heading = TextView(this).apply {
            text = "🎬 MOVIE TICKET ALERT"
            textSize = 24f
            setTextColor(gold)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        root.addView(heading)

        val subtitle = TextView(this).apply {
            text = "Never miss a ticket release again"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        root.addView(subtitle)

        addSpace(root, 28)
        addLabel(root, "MOVIE NAME")

        movie = EditText(this).apply {
            hint = "Enter movie name"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine(true)
            background = boxDrawable(
                Color.rgb(35, 35, 40), 12
            )
            setPadding(16, 12, 16, 12)
        }
        root.addView(movie, matchWrap())

        addSpace(root, 24)
        addLabel(root, "SELECT THEATRES")

        val selected = mutableListOf<CheckBox>()

        theatres.forEach { name ->
            val check = CheckBox(this).apply {
                text = name
                textSize = 15f
                setTextColor(Color.WHITE)
                buttonTintList =
                    android.content.res.ColorStateList.valueOf(gold)
                setPadding(4, 5, 4, 5)
            }

            selected.add(check)
            root.addView(check)
        }

        addSpace(root, 24)
        addLabel(root, "ALERT SETTINGS")

        val phoneAlert = CheckBox(this).apply {
            text = "Direct phone notifications"
            setTextColor(Color.WHITE)
            isChecked = true
            buttonTintList =
                android.content.res.ColorStateList.valueOf(gold)
        }
        root.addView(phoneAlert)

        addSpace(root, 20)

        val start = Button(this).apply {
            text = "START MOVIE ALERT"
            textSize = 16f
            setTextColor(Color.BLACK)
            setBackgroundColor(gold)
            typeface = Typeface.DEFAULT_BOLD

            setOnClickListener {

                val name = movie.text.toString().trim()

                val places = selected
                    .filter { it.isChecked }
                    .map { it.text.toString() }

                when {
                    name.isEmpty() -> {
                        movie.error = "Enter movie name"
                    }

                    places.isEmpty() -> {
                        Toast.makeText(
                            this@MainActivity,
                            "Select at least one theatre",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    else -> {
                        val alert =
                            "$name|${places.joinToString(", ")}"

                        if (alert !in selectedAlerts) {
                            selectedAlerts.add(alert)
                        }

                        refreshAlerts()

                        Toast.makeText(
                            this@MainActivity,
                            "Alert saved successfully!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        }

        root.addView(start, matchWrap())

        addSpace(root, 12)

        val testButton = Button(this).apply {
            text = "TEST PHONE NOTIFICATION"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(55, 55, 60))

            setOnClickListener {
                sendNotification(
                    "Movie Ticket Alert",
                    "Phone notifications are working!"
                )
            }
        }

        root.addView(testButton, matchWrap())

        addSpace(root, 30)
        addLabel(root, "YOUR ACTIVE ALERTS")

        alertsList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        root.addView(alertsList)

        addSpace(root, 30)

        val footer = TextView(this).apply {
            text = "MOVIE TICKET ALERT APP • HYDERABAD"
            setTextColor(Color.GRAY)
            textSize = 11f
            gravity = Gravity.CENTER
        }

        root.addView(footer)

        scroll.addView(root)
        setContentView(scroll)

        refreshAlerts()
    }

    private fun refreshAlerts() {
        alertsList.removeAllViews()

        selectedAlerts.forEach { alert ->
            val parts = alert.split("|")

            val item = TextView(this).apply {
                text = "🎬 ${parts[0]}\n" +
                    "📍 ${parts.getOrElse(1) { "" }}\n" +
                    "Status: Alert saved"

                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(14, 14, 14, 14)
                background = boxDrawable(
                    Color.rgb(38, 35, 28), 12
                )
            }

            alertsList.addView(item)

            addSpace(alertsList, 10)
        }
    }

    private fun addLabel(
        root: LinearLayout,
        value: String
    ) {
        val label = TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(gold)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 5, 0, 10)
        }

        root.addView(label)
    }

    private fun addSpace(
        root: LinearLayout,
        height: Int
    ) {
        root.addView(
            android.view.View(this),
            LinearLayout.LayoutParams(1, height)
        )
    }

    private fun matchWrap() =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

    private fun boxDrawable(
        color: Int,
        radius: Int
    ) = GradientDrawable().apply {
        setColor(color)
        cornerRadius =
            radius * resources.displayMetrics.density
    }
}
