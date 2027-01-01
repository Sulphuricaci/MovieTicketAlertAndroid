
package com.movieticketalert.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.work.*
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val bg = Color.rgb(12, 15, 24)
    private val panel = Color.rgb(25, 30, 43)
    private val accent = Color.rgb(245, 65, 91)
    private val white = Color.WHITE
    private val muted = Color.rgb(164, 173, 190)
    private val theatreNames = listOf("Prasads", "Allu Cinemas Dolby", "Sudarshan 35MM", "All Hyderabad Theatres")
    private val prefs by lazy { getSharedPreferences("movie_alerts", MODE_PRIVATE) }
    private val savedAlerts = linkedSetOf<String>()
    private val selectedTheatres = linkedSetOf<String>()
    private lateinit var page: LinearLayout
    private lateinit var movieInput: EditText
    private var city = "Hyderabad"
    private var currentTab = "Home"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        city = prefs.getString("city", "Hyderabad") ?: "Hyderabad"
        savedAlerts.addAll(prefs.getStringSet("alerts", emptySet()) ?: emptySet())
        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
        }
        buildApp()
        if (savedAlerts.isNotEmpty()) startMonitoring()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel("movie_alerts", "Movie Ticket Alerts", NotificationManager.IMPORTANCE_HIGH)
            channel.description = "Movie listing update alerts"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildApp() {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(20))
        }
        scroll.addView(page)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        outer.addView(buildBottomNav(), LinearLayout.LayoutParams(-1, dp(66)))
        setContentView(outer)
        renderTab("Home")
    }

    private fun buildBottomNav(): View {
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(20, 24, 35))
            setPadding(dp(4), dp(7), dp(4), dp(5))
        }
        listOf("Home", "Movies", "Live Events", "Profile").forEach { tab ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(5), dp(3), dp(5), dp(3))
            }
            val symbol = when (tab) {
                "Home" -> "⌂"
                "Movies" -> "▣"
                "Live Events" -> "♫"
                else -> "●"
            }
            item.addView(TextView(this).apply {
                text = symbol
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(if (currentTab == tab) accent else muted)
            })
            item.addView(TextView(this).apply {
                text = tab
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(if (currentTab == tab) white else muted)
            })
            item.setOnClickListener { renderTab(tab) }
            nav.addView(item, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return nav
    }

    private fun renderTab(tab: String) {
        currentTab = tab
        page.removeAllViews()
        when (tab) {
            "Home" -> showHome()
            "Movies" -> showMovies()
            "Live Events" -> showEvents()
            else -> showProfile()
        }
        val root = page.parent?.parent as? LinearLayout
        if (root != null && root.childCount > 1) {
            root.removeViewAt(1)
            root.addView(buildBottomNav(), LinearLayout.LayoutParams(-1, dp(66)))
        }
    }

    private fun showHeader() {
        addText(page, "🎬  MOVIE TICKET ALERT", 21f, accent, true)
        addSpace(page, 4)
        page.addView(TextView(this).apply {
            text = "📍  $city  ▾"
            textSize = 14f
            setTextColor(white)
            setPadding(0, dp(5), 0, dp(5))
            setOnClickListener { chooseCity() }
        })
        addSpace(page, 13)
    }

    private fun showHome() {
        showHeader()

        val hero = card()
        hero.addView(addText(LinearLayout(this), "It All Starts Here!", 23f, white, true))
        hero.addView(addText(LinearLayout(this), "Movies, shows and ticket alerts in one place.", 13f, muted, false))
        hero.addView(spaceView(10))
        hero.addView(makeButton("CHOOSE CITY", accent) { chooseCity() })
        page.addView(hero)
        addSpace(page, 14)

        val banner = card()
        banner.addView(addText(LinearLayout(this), "Discover movies around you", 16f, white, true))
        banner.addView(addText(LinearLayout(this), "Current monitoring region: Hyderabad. Location-based discovery can be added later.", 12f, muted, false))
        page.addView(banner)
        addSpace(page, 18)

        addText(page, "EXPLORE", 13f, muted, true)
        addSpace(page, 8)
        val categories = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Movies", "Events", "Stream", "Music", "Cricket").forEach { label ->
            val chip = TextView(this).apply {
                text = label
                textSize = 12f
                setTextColor(white)
                gravity = Gravity.CENTER
                setPadding(dp(13), dp(10), dp(13), dp(10))
                background = rounded(panel, 24)
                setOnClickListener {
                    renderTab(if (label == "Movies") "Movies" else "Live Events")
                }
            }
            categories.addView(chip, LinearLayout.LayoutParams(-2, -2).apply {
                rightMargin = dp(7)
            })
        }
        page.addView(ScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(categories)
        }, LinearLayout.LayoutParams(-1, dp(48)))
        addSpace(page, 17)

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(addText(LinearLayout(this), "Recommended Movies", 18f, white, true), LinearLayout.LayoutParams(0, -2, 1f))
        titleRow.addView(TextView(this).apply {
            text = "SEE ALL  ›"
            textSize = 11f
            setTextColor(accent)
            setOnClickListener { renderTab("Movies") }
        })
        page.addView(titleRow)
        addSpace(page, 9)

        val movieCard = card()
        movieCard.addView(addText(LinearLayout(this), "YOUR NEXT MOVIE", 10f, accent, true))
        movieCard.addView(addText(LinearLayout(this), "Search a movie to create your ticket alert", 16f, white, true))
        movieCard.addView(addText(LinearLayout(this), "Live movie catalogue is not connected yet. Enter the exact movie name below.", 12f, muted, false))
        page.addView(movieCard)
        addSpace(page, 18)

        showAlertForm()
        addSpace(page, 16)
        showActiveAlerts()
        addSpace(page, 12)
        addText(page, "Public listing page changes are only signals, not proof of ticket availability. Exact seat numbers and live seat counts are not currently available.", 11f, muted, false)
    }

    private fun showMovies() {
        showHeader()
        addText(page, "Find your movie", 23f, white, true)
        addSpace(page, 6)
        addText(page, "Enter the movie title and select the theatres you want to monitor.", 13f, muted, false)
        addSpace(page, 18)
        showAlertForm()
        addSpace(page, 20)
        showActiveAlerts()
    }

    private fun showAlertForm() {
        addText(page, "CREATE TICKET ALERT", 13f, accent, true)
        addSpace(page, 8)

        movieInput = EditText(this).apply {
            hint = "Enter movie name"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 15f
            setSingleLine(true)
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = rounded(panel, 12)
        }
        page.addView(movieInput, LinearLayout.LayoutParams(-1, dp(50)))
        addSpace(page, 14)
        addText(page, "SELECT THEATRES", 12f, muted, true)
        addSpace(page, 5)

        theatreNames.forEach { name ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), dp(3), dp(10), dp(3))
                background = rounded(panel, 10)
            }
            val check = CheckBox(this).apply {
                text = name
                textSize = 14f
                setTextColor(white)
                buttonTintList = android.content.res.ColorStateList.valueOf(accent)
                isChecked = selectedTheatres.contains(name)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedTheatres.add(name) else selectedTheatres.remove(name)
                }
            }
            row.addView(check, LinearLayout.LayoutParams(-1, dp(44)))
            page.addView(row, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(6)
            })
        }

        addSpace(page, 8)
        page.addView(makeButton("SAVE ALERT & START MONITORING", accent) { saveAlert() })
        addSpace(page, 8)
        page.addView(makeButton("TEST PHONE NOTIFICATION", Color.rgb(55, 63, 80)) { testNotification() })
    }

    private fun showActiveAlerts() {
        addText(page, "YOUR ACTIVE ALERTS", 16f, white, true)
        addSpace(page, 8)
        if (savedAlerts.isEmpty()) {
            addText(page, "No alerts yet. Add a movie above to get started.", 13f, muted, false)
        } else {
            savedAlerts.toList().forEach { alert ->
                val parts = alert.split("|", limit = 2)
                val box = card()
                box.addView(addText(LinearLayout(this), "🎬  ${parts[0]}", 15f, white, true))
                box.addView(addText(LinearLayout(this), "📍  ${parts.getOrElse(1) { "Theatres not specified" }}", 12f, muted, false))
                box.addView(TextView(this).apply {
                    text = "REMOVE ALERT"
                    textSize = 11f
                    setTextColor(accent)
                    setPadding(0, dp(8), 0, dp(2))
                    setOnClickListener {
                        savedAlerts.remove(alert)
                        persistAlerts()
                        renderTab(currentTab)
                        if (savedAlerts.isEmpty()) {
                            WorkManager.getInstance(this@MainActivity).cancelUniqueWork(BmsMonitorWorker.UNIQUE_WORK)
                        }
                    }
                })
                page.addView(box)
                addSpace(page, 7)
            }
        }
        addSpace(page, 8)
        page.addView(makeButton("STOP BACKGROUND MONITORING", Color.rgb(90, 48, 57)) {
            WorkManager.getInstance(this).cancelUniqueWork(BmsMonitorWorker.UNIQUE_WORK)
            Toast.makeText(this, "Background monitoring stopped", Toast.LENGTH_SHORT).show()
        })
    }

    private fun showEvents() {
        showHeader()
        addText(page, "Live Events", 24f, white, true)
        addSpace(page, 8)
        val box = card()
        box.addView(addText(LinearLayout(this), "Concerts • Sports • Live shows", 16f, white, true))
        box.addView(addText(LinearLayout(this), "Event discovery is a UI section for now. Ticket alerts currently monitor supported Hyderabad movie listing pages only.", 13f, muted, false))
        page.addView(box)
    }

    private fun showProfile() {
        showHeader()
        addText(page, "Profile & Settings", 23f, white, true)
        addSpace(page, 14)
        val box = card()
        box.addView(addText(LinearLayout(this), "Monitoring city", 13f, muted, false))
        box.addView(addText(LinearLayout(this), city, 18f, white, true))
        box.addView(makeButton("CHANGE CITY", accent) { chooseCity() })
        page.addView(box)
        addSpace(page, 12)
        val info = card()
        info.addView(addText(LinearLayout(this), "About alerts", 16f, white, true))
        info.addView(addText(LinearLayout(this), "Checks run approximately every 15 minutes, but Android may delay them. Alerts report public listing page changes only. Exact seat availability is not currently provided.", 12f, muted, false))
        page.addView(info)
    }

    private fun saveAlert() {
        val name = movieInput.text.toString().trim()
        val places = selectedTheatres.toList()
        if (name.isBlank()) {
            movieInput.error = "Enter movie name"
            return
        }
        if (places.isEmpty()) {
            Toast.makeText(this, "Select at least one theatre", Toast.LENGTH_SHORT).show()
            return
        }
        savedAlerts.add("${name.replace('|', ' ')}|${places.joinToString(", ")}")
        persistAlerts()
        startMonitoring()
        Toast.makeText(this, "Alert saved. Background checks scheduled.", Toast.LENGTH_LONG).show()
        renderTab("Home")
    }

    private fun persistAlerts() {
        prefs.edit().putStringSet("alerts", savedAlerts.toSet()).apply()
    }

    private fun startMonitoring() {
        val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        val periodic = PeriodicWorkRequestBuilder<BmsMonitorWorker>(15, TimeUnit.MINUTES)
            .setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            BmsMonitorWorker.UNIQUE_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic
        )
        val once = OneTimeWorkRequestBuilder<BmsMonitorWorker>()
            .setConstraints(constraints).build()
        WorkManager.getInstance(this).enqueue(once)
    }

    private fun testNotification() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            Toast.makeText(this, "Allow notification permission, then tap test again.", Toast.LENGTH_LONG).show()
            return
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "movie_alerts") else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("🎬 Movie Ticket Alert")
            .setContentText("Test notification is working.")
            .setAutoCancel(true).build()
        getSystemService(NotificationManager::class.java).notify(1001, notification)
    }

    private fun chooseCity() {
        val cities = arrayOf("Hyderabad", "Warangal", "Vijayawada", "Visakhapatnam")
        AlertDialog.Builder(this).setTitle("Choose city")
            .setItems(cities) { _, which ->
                city = cities[which]
                prefs.edit().putString("city", city).apply()
                if (city != "Hyderabad") {
                    Toast.makeText(this, "UI city changed. Background monitoring is currently Hyderabad-only.", Toast.LENGTH_LONG).show()
                }
                renderTab(currentTab)
            }.show()
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(13), dp(14), dp(13))
        background = rounded(panel, 15)
    }

    private fun addText(parent: LinearLayout, value: String, size: Float, color: Int, bold: Boolean): TextView {
        val view = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        if (parent === page) parent.addView(view)
        return view
    }

    private fun makeButton(label: String, color: Int, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(white)
            background = rounded(color, 12)
            setOnClickListener { action() }
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun addSpace(parent: LinearLayout, height: Int) {
        parent.addView(spaceView(height))
    }

    private fun spaceView(height: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(height))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
