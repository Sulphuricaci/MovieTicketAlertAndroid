package com.movieticketalert.app

import android.Manifest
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
import androidx.work.*
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val gold = Color.rgb(232, 180, 65)
    private val dark = Color.rgb(15, 15, 18)
    private val theatres = listOf("Prasads", "Allu Cinemas Dolby", "Sudarshan 35MM", "All Hyderabad Theatres")
    private lateinit var movie: EditText
    private lateinit var alertsList: LinearLayout
    private val prefs by lazy { getSharedPreferences("movie_alerts", MODE_PRIVATE) }
    private val selectedAlerts = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
        selectedAlerts.addAll(prefs.getStringSet("alerts", emptySet()) ?: emptySet())
        buildScreen()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("movie_alerts", "Movie Ticket Alerts", NotificationManager.IMPORTANCE_HIGH)
            channel.description = "Public movie listing page change alerts"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun notifyUser(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Please allow notification permission", Toast.LENGTH_SHORT).show()
            return
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "movie_alerts") else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(message).setAutoCancel(true).build()
        getSystemService(NotificationManager::class.java).notify(System.currentTimeMillis().toInt(), notification)
    }

    private fun saveAlerts() {
        prefs.edit().putStringSet("alerts", selectedAlerts.toSet()).apply()
    }

    private fun buildScreen() {
        val scroll = ScrollView(this).apply { setBackgroundColor(dark) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(22, 30, 22, 30) }
        root.addView(TextView(this).apply { text = "🎬 MOVIE TICKET ALERT"; textSize = 24f; setTextColor(gold); gravity = Gravity.CENTER; typeface = Typeface.DEFAULT_BOLD })
        root.addView(TextView(this).apply { text = "Hyderabad • BookMyShow + District public pages"; textSize = 13f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER })
        addSpace(root, 24)
        addLabel(root, "MOVIE NAME")
        movie = EditText(this).apply { hint = "Enter movie name"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); textSize = 16f; setSingleLine(true); background = boxDrawable(Color.rgb(35,35,40),12); setPadding(16,12,16,12) }
        root.addView(movie, matchWrap())
        addSpace(root, 20)
        addLabel(root, "SELECT THEATRES")
        val checks = theatres.map { name -> CheckBox(this).apply { text = name; textSize = 15f; setTextColor(Color.WHITE); buttonTintList = android.content.res.ColorStateList.valueOf(gold); setPadding(4,5,4,5) }.also { root.addView(it) } }
        addSpace(root, 18)
        addLabel(root, "ALERT SETTINGS")
        root.addView(TextView(this).apply { text = "Direct phone notifications are enabled"; setTextColor(Color.WHITE); textSize = 14f })
        addSpace(root, 18)
        root.addView(Button(this).apply {
            text = "SAVE ALERT & START MONITORING"
            setTextColor(Color.BLACK)
            setBackgroundColor(gold)
            typeface = Typeface.DEFAULT_BOLD
            setOnClickListener {
                val name = movie.text.toString().trim()
                val places = checks.filter { it.isChecked }.map { it.text.toString() }
                when {
                    name.isBlank() -> movie.error = "Enter movie name"
                    places.isEmpty() -> Toast.makeText(this@MainActivity,"Select at least one theatre",Toast.LENGTH_SHORT).show()
                    else -> {
                        selectedAlerts.add("${name.replace('|',' ')}|${places.joinToString(", ")}")
                        saveAlerts()
                        startMonitoring()
                        refreshAlerts()
                        Toast.makeText(this@MainActivity,"Saved. Background checks are scheduled.",Toast.LENGTH_LONG).show()
                    }
                }
            }
        }, matchWrap())
        addSpace(root, 10)
        root.addView(Button(this).apply {
            text = "TEST PHONE NOTIFICATION"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(55,55,60))
            setOnClickListener { notifyUser("Movie Ticket Alert", "Phone notifications are working!") }
        }, matchWrap())
        addSpace(root, 10)
        root.addView(Button(this).apply {
            text = "STOP MONITORING"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(75,45,45))
            setOnClickListener {
                WorkManager.getInstance(this@MainActivity).cancelUniqueWork(BmsMonitorWorker.UNIQUE_WORK)
                Toast.makeText(this@MainActivity,"Background monitoring stopped",Toast.LENGTH_SHORT).show()
            }
        }, matchWrap())
        addSpace(root, 24)
        addLabel(root, "YOUR ACTIVE ALERTS")
        alertsList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(alertsList)
        addSpace(root, 20)
        root.addView(TextView(this).apply {
            text = "Checks public listing pages about every 15 minutes (Android may delay them). A page change is only a signal—not confirmation that tickets or seats are available. Seat-release detection is not supported by these public pages."
            setTextColor(Color.LTGRAY)
            textSize = 12f
        })
        scroll.addView(root)
        setContentView(scroll)
        refreshAlerts()
        if (selectedAlerts.isNotEmpty()) startMonitoring()
    }

    private fun startMonitoring() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val periodic = PeriodicWorkRequestBuilder<BmsMonitorWorker>(15, TimeUnit.MINUTES).setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(BmsMonitorWorker.UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        val once = OneTimeWorkRequestBuilder<BmsMonitorWorker>().setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueue(once)
    }

    private fun refreshAlerts() {
        if (!::alertsList.isInitialized) return
        alertsList.removeAllViews()
        selectedAlerts.forEach { alert ->
            val parts = alert.split("|", limit = 2)
            val item = TextView(this).apply {
                text = "🎬 ${parts[0]}\n📍 ${parts.getOrElse(1){""}}\nStatus: Monitoring scheduled"
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(14,14,14,14)
                background = boxDrawable(Color.rgb(38,35,28),12)
            }
            alertsList.addView(item)
            addSpace(alertsList, 8)
        }
    }

    private fun addLabel(root: LinearLayout, value: String) {
        root.addView(TextView(this).apply { text=value; textSize=13f; setTextColor(gold); typeface=Typeface.DEFAULT_BOLD; setPadding(0,5,0,10) })
    }

    private fun addSpace(root: LinearLayout, height: Int) {
        root.addView(android.view.View(this), LinearLayout.LayoutParams(1,height))
    }

    private fun matchWrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT)

    private fun boxDrawable(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius * resources.displayMetrics.density
    }
}
