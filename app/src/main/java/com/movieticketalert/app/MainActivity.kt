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
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.work.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {

    private val bg = Color.rgb(248, 248, 251)
private val panel = Color.rgb(255, 255, 255)
private val accent = Color.rgb(239, 55, 99)
private val white = Color.rgb(34, 35, 42)
private val muted = Color.rgb(119, 122, 132)
private val tfiRed = Color.rgb(239, 55, 99)
private val gold = Color.rgb(239, 55, 99)

    private val telanganaCities = listOf(
        "Hyderabad", "Warangal", "Hanamkonda", "Karimnagar",
        "Khammam", "Nizamabad", "Nalgonda", "Mahabubnagar",
        "Siddipet", "Ramagundam", "Mancherial", "Adilabad",
        "Suryapet", "Jagtial", "Kothagudem", "Sangareddy",
        "Medak", "Vikarabad", "Kamareddy", "Bhongir",
        "Jangaon", "Mahabubabad", "Wanaparthy", "Nagarkurnool",
        "Gadwal", "Narayanpet", "Peddapalli", "Asifabad",
        "Nirmal", "Mulugu", "Jayashankar Bhupalpally"
    )

    private val sourceNames = listOf("BookMyShow", "District")

    private val prefs by lazy {
        getSharedPreferences("movie_alerts", MODE_PRIVATE)
    }

    private val savedAlerts = linkedSetOf<String>()
    private val selectedTheatres = linkedSetOf<String>()
    private val selectedSources = linkedSetOf<String>()

    private lateinit var page: LinearLayout
    private lateinit var movieInput: EditText
    private lateinit var theatreInput: EditText
    private lateinit var movieSuggestions: LinearLayout

    private val searchHandler = Handler(Looper.getMainLooper())
    private var searchRunnable: Runnable? = null
    private var isSelectingMovie = false

    private lateinit var theatreSuggestions: LinearLayout

private val theatreSearchHandler = Handler(Looper.getMainLooper())
private var theatreSearchRunnable: Runnable? = null
private var isSelectingTheatre = false
    private var city = "Hyderabad"
    private var currentTab = "Home"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser == null) {
            startActivity(android.content.Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        city = prefs.getString("city", "Hyderabad") ?: "Hyderabad"
        val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser!!.uid
        val owner = prefs.getString("owner_uid", null)
        if (owner != null && owner != uid) clearLocalAccountData()
        prefs.edit().putString("owner_uid", uid).apply()

        savedAlerts.addAll(
            prefs.getStringSet("alerts", emptySet()) ?: emptySet()
        )
        val before = savedAlerts.toSet()
        CloudAccountSync.restoreAlerts(this) { cloudAlerts ->
            if (com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid != uid) return@restoreAlerts
            // First run imports local alerts once; afterwards the cloud list wins.
            val imported = prefs.getBoolean("cloud_imported", false)
            val added = savedAlerts - before
            val removed = before - savedAlerts
            val merged = (if (imported) cloudAlerts else cloudAlerts + before) + added - removed
            (before - merged).forEach { deactivateBackendAlert(it) }
            savedAlerts.clear()
            savedAlerts.addAll(merged)
            persistAlerts()
            prefs.edit().putBoolean("cloud_imported", true).apply()
            if (merged != cloudAlerts) CloudAccountSync.syncAlerts(this, savedAlerts.toSet())
            // Re-register restored alerts under this device's ID (server upserts).
            savedAlerts.forEach { alert ->
                val p = alert.split("|", limit = 4)
                if (p.size == 4) {
                    syncAlertToBackend(p[0], p[1].split(",").map { it.trim() },
                        p[2].split(",").map { it.trim() }, p[3])
                }
            }
            renderTab(currentTab)
            if (savedAlerts.isNotEmpty()) startMonitoring()
            else WorkManager.getInstance(this).cancelAllWork()
        }

        createNotificationChannel()
        registerForRemotePush()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100
            )
        }

        buildApp()
        checkForAppUpdate(silent = true)

        if (savedAlerts.isNotEmpty()) startMonitoring()
    }


    private fun registerForRemotePush() {
        val deviceId = prefs.getString("device_id", null)
            ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("device_id", it).apply()
            }

        prefs.edit().putString("push_registration_status", "Getting Firebase token…").apply()
        com.google.firebase.messaging.FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token ->
                prefs.edit()
                    .putString("push_token_suffix", token.takeLast(8))
                    .putString("push_registration_status", "Token received; registering with server…")
                    .apply()
                Thread {
                    var connection: HttpURLConnection? = null
                    try {
                        connection = (URL("https://movieticketalertandroid.vercel.app/api/register-device")
                            .openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 15000
                            readTimeout = 15000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json")
                            setRequestProperty("Authorization", AuthToken.header())
                        }
                        val body = JSONObject().put("device_id", deviceId)
                            .put("fcm_token", token).toString()
                        connection.outputStream.use {
                            it.write(body.toByteArray(Charsets.UTF_8))
                        }
                        val status = connection.responseCode
                        val response = (if (status in 200..299) connection.inputStream else connection.errorStream)
                            ?.bufferedReader()?.use { it.readText() } ?: ""
                        val successful = status in 200..299
                        prefs.edit()
                            .putString("push_registration_status",
                                if (successful) "Registered with server (HTTP $status)"
                                else "Server registration failed (HTTP $status)")
                            .putLong("push_registration_time", System.currentTimeMillis())
                            .putString("push_registration_response", response.take(300))
                            .apply()
                        android.util.Log.i("MovieTicketPush", "Token registration HTTP $status: $response")
                        runOnUiThread {
                            if (currentTab == "Profile") renderTab("Profile")
                            Toast.makeText(this, if (successful) "Remote push registration successful"
                                else "Remote push registration failed: HTTP $status", Toast.LENGTH_LONG).show()
                        }
                    } catch (error: Exception) {
                        prefs.edit()
                            .putString("push_registration_status", "Registration error: ${error.javaClass.simpleName}")
                            .putLong("push_registration_time", System.currentTimeMillis())
                            .apply()
                        android.util.Log.e("MovieTicketPush", "Token registration error", error)
                        runOnUiThread {
                            if (currentTab == "Profile") renderTab("Profile")
                        }
                    } finally {
                        connection?.disconnect()
                    }
                }.start()
            }
            .addOnFailureListener { error ->
                prefs.edit()
                    .putString("push_registration_status", "Firebase token error: ${error.message ?: "unknown"}")
                    .putLong("push_registration_time", System.currentTimeMillis())
                    .apply()
                android.util.Log.e("MovieTicketPush", "FCM token unavailable", error)
                if (currentTab == "Profile") renderTab("Profile")
            }
    }

    private fun checkForAppUpdate(silent: Boolean = false) {
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://api.github.com/repos/Sulphuricaci/MovieTicketAlertAndroid/releases/latest")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "MovieTicketAlertAndroid")
                }
                if (connection.responseCode !in 200..299) throw IllegalStateException("Update check HTTP ${connection.responseCode}")
                val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val tag = release.optString("tag_name")
                val latestCode = tag.substringAfterLast(".").toIntOrNull() ?: 0
                val apkUrl = release.optJSONArray("assets")?.let { assets ->
                    (0 until assets.length()).map { assets.getJSONObject(it) }
                        .firstOrNull { it.optString("name").endsWith(".apk", true) }
                        ?.optString("browser_download_url")
                }.orEmpty()
                val currentVersionCode = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(
                    packageManager.getPackageInfo(packageName, 0)
                )
                if (latestCode > currentVersionCode && apkUrl.startsWith("https://github.com/")) {
                    runOnUiThread {
                        AlertDialog.Builder(this)
                            .setTitle("Update available")
                            .setMessage("A newer Movie Ticket Alert version is available. Download and install it now?")
                            .setPositiveButton("UPDATE") { _, _ -> downloadAndInstallUpdate(apkUrl) }
                            .setNegativeButton("LATER", null)
                            .show()
                    }
                } else if (!silent) {
                    runOnUiThread {
                        Toast.makeText(this, "You are using the latest version.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (error: Exception) {
                android.util.Log.w("MovieTicketUpdate", "Update check failed", error)
                if (!silent) runOnUiThread {
                    Toast.makeText(this, "Could not check updates. Please try again.", Toast.LENGTH_LONG).show()
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun downloadAndInstallUpdate(apkUrl: String) {
        Toast.makeText(this, "Downloading update…", Toast.LENGTH_LONG).show()
        Thread {
            try {
                val updatesDir = java.io.File(cacheDir, "updates").apply { mkdirs() }
                val apkFile = java.io.File(updatesDir, "movie-ticket-alert-update.apk")
                val connection = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 60000
                    instanceFollowRedirects = true
                }
                try {
                    if (connection.responseCode !in 200..299) throw IllegalStateException("Download HTTP ${connection.responseCode}")
                    connection.inputStream.use { input ->
                        apkFile.outputStream().use { output -> input.copyTo(output) }
                    }
                } finally {
                    connection.disconnect()
                }
                if (apkFile.length() < 100_000L) throw IllegalStateException("Downloaded APK is incomplete")
                runOnUiThread {
                    if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
                        AlertDialog.Builder(this)
                            .setTitle("Allow app updates")
                            .setMessage("Android needs permission to install updates downloaded by this app. Enable “Allow from this source”, return here, then tap Check for Updates again.")
                            .setPositiveButton("OPEN SETTINGS") { _, _ ->
                                startActivity(android.content.Intent(
                                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    android.net.Uri.parse("package:$packageName")
                                ))
                            }
                            .setNegativeButton("CANCEL", null)
                            .show()
                    } else {
                        try {
                            val uri = androidx.core.content.FileProvider.getUriForFile(
                                this, "$packageName.fileprovider", apkFile
                            )
                            val install = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(install)
                        } catch (error: Exception) {
                            Toast.makeText(this, "Could not open Android installer: ${error.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            } catch (error: Exception) {
                android.util.Log.e("MovieTicketUpdate", "Update download failed", error)
                runOnUiThread {
                    Toast.makeText(this, "Update download failed. Please try again.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                "movie_alerts",
                "Movie Ticket Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            channel.description = "Movie ticket listing update alerts"
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildApp() {
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
        }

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
        setBackgroundColor(Color.rgb(255, 255, 255))
        setPadding(dp(5), dp(9), dp(5), dp(8))
        elevation = dp(12).toFloat()
    }

    val tabs = listOf(
        Triple("Home", "⌂", "HOME"),
        Triple("Movies", "🎬", "MOVIES"),
        Triple("Live Events", "♫", "EVENTS"),
        Triple("Profile", "●", "PROFILE")
    )

    tabs.forEach { (tab, symbol, label) ->
        val selected = currentTab == tab

        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(5), dp(4), dp(5))
            background = if (selected) {
                rounded(Color.rgb(255, 235, 241), 14)
            } else {
                null
            }
        }

        item.addView(TextView(this).apply {
            text = symbol
            textSize = 21f
            gravity = Gravity.CENTER
            setTextColor(if (selected) gold else muted)
        })

        item.addView(TextView(this).apply {
            text = label
            textSize = 9f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setTextColor(if (selected) gold else muted)
        })

        item.setOnClickListener {
            renderTab(tab)
        }

        nav.addView(
            item,
            LinearLayout.LayoutParams(0, -1, 1f)
        )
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
            root.addView(
                buildBottomNav(),
                LinearLayout.LayoutParams(-1, dp(66))
            )
        }
    }

    private fun showHeader() {
    val header = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(4), dp(8), dp(4), dp(12))
    }

    header.addView(TextView(this).apply {
        text = "It All Starts Here!"
        textSize = 23f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(gold)
    })

    header.addView(TextView(this).apply {
        text = "Discover movies, events and more"
        textSize = 10f
        letterSpacing = 0.25f
        setTextColor(muted)
    })

    addSpace(header, 10)

    header.addView(TextView(this).apply {
        text = "📍  $city  ▾"
        textSize = 14f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(white)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = rounded(panel, 12)
        setOnClickListener { chooseCity() }
    })

    page.addView(header)
}

    private fun showHome() {
    showHeader()

    val hero = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(24), dp(20), dp(22))
        background = rounded(
            Color.rgb(35, 12, 20), 22
        )
    }

    hero.addView(TextView(this).apply {
        text = "MOVIES • THEATRES • TICKET ALERTS"
        textSize = 10f
        letterSpacing = 0.2f
        setTextColor(gold)
    })

    addSpace(hero, 12)

    hero.addView(TextView(this).apply {
        text = "Find your next\nfavourite movie."
        textSize = 27f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(white)
        setLineSpacing(dp(3).toFloat(), 1f)
    })

    addSpace(hero, 10)

    hero.addView(TextView(this).apply {
        text = "Track BookMyShow and District availability in one place."
        textSize = 13f
        setTextColor(muted)
    })

    addSpace(hero, 18)

    hero.addView(makeButton("🎬  CHOOSE YOUR CITY", tfiRed) {
        chooseCity()
    })

    page.addView(hero)

    addSpace(page, 20)

    addText(
        page, "Explore & get alerts", 20f, white, true
    )

    addSpace(page, 10)

    val banner = card()

    banner.addView(TextView(this).apply {
        text = "🎟  Never miss ticket availability"
        textSize = 18f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setTextColor(white)
    })

    addSpace(banner, 7)

    banner.addView(TextView(this).apply {
        text = "Search for any movie, choose your city and theatre, then create an alert when tickets become available."
        textSize = 13f
        setTextColor(muted)
    })

    page.addView(banner)

    addSpace(page, 18)

    showAlertForm()

    addSpace(page, 18)

    showActiveAlerts()

    addSpace(page, 12)

    addText(
        page,
        "Powered by your love for Telugu cinema ❤️",
        11f, muted, false
    )
    }

    
    private fun showMovies() {
        showHeader()

        addSpace(page, 12)

        val hero = card()
        hero.setBackground(rounded(tfiRed, 18))

        hero.addView(
            addText(
                LinearLayout(this),
                "🎞  TFI MOVIE DISCOVERY",
                11f,
                gold,
                true
            )
        )

        addSpace(hero, 8)

        hero.addView(
            addText(
                LinearLayout(this),
                "Find your next\nblockbuster",
                25f,
                white,
                true
            )
        )

        addSpace(hero, 8)

        hero.addView(
            addText(
                LinearLayout(this),
                "Search movies, choose theatres and create ticket alerts.",
                13f,
                white,
                false
            )
        )

        page.addView(hero)

        addSpace(page, 18)

        addText(
            page,
            "Discover & track",
            18f,
            white,
            true
        )

        addSpace(page, 5)

        addText(
            page,
            "Your cinema plans, all in one place.",
            12f,
            muted,
            false
        )

        addSpace(page, 12)

        showAlertForm()

        addSpace(page, 18)

        showActiveAlerts()
    }

    private fun showAlertForm() {
        addText(page, "Create a ticket alert", 18f, white, true)
        addSpace(page, 8)

        movieInput = EditText(this).apply {
            hint = "Search movie (type 2 letters)"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 15f
            setSingleLine(true)
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = rounded(panel, 12)
        }

        page.addView(
            movieInput,
            LinearLayout.LayoutParams(-1, dp(50))
        )

        movieSuggestions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = rounded(panel, 10)
        }

        page.addView(
            movieSuggestions,
            LinearLayout.LayoutParams(-1, -2).apply {
                topMargin = dp(4)
            }
        )

        setupMovieAutocomplete()

        addSpace(page, 14)
        addText(page, "SELECT BOOKING SOURCE", 12f, muted, true)
        addSpace(page, 6)

        sourceNames.forEach { source ->
            val row = optionRow()

            val check = CheckBox(this).apply {
                text = source
                textSize = 14f
                setTextColor(white)
                buttonTintList =
                    android.content.res.ColorStateList.valueOf(accent)
                isChecked = selectedSources.contains(source)

                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedSources.add(source)
                    else selectedSources.remove(source)
                }
            }

            row.addView(check, LinearLayout.LayoutParams(-1, dp(44)))
            page.addView(
                row,
                LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(6)
                }
            )
        }

        addSpace(page, 10)
        addText(page, "SEARCH / ADD THEATRE", 12f, muted, true)
        addSpace(page, 6)

        theatreInput = EditText(this).apply {
            hint = "Type theatre name"
            setHintTextColor(muted)
            setTextColor(white)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(panel, 12)
        }

        page.addView(
            theatreInput,
            LinearLayout.LayoutParams(-1, dp(48))
        )

        theatreSuggestions = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    visibility = View.GONE
    background = rounded(panel, 10)
}

page.addView(
    theatreSuggestions,
    LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(4)
    }
)

setupTheatreAutocomplete()
        addSpace(page, 7)

        page.addView(makeButton("ADD THEATRE", Color.rgb(55, 63, 80)) {
            addTheatre()
        })

        addSpace(page, 10)
        addText(page, "SELECTED THEATRES", 12f, muted, true)
        addSpace(page, 6)

        showSelectedTheatres()

        addSpace(page, 12)

        page.addView(
            makeButton("SAVE ALERT & START MONITORING", accent) {
                saveAlert()
            }
        )

        addSpace(page, 8)

        page.addView(
            makeButton("TEST PHONE NOTIFICATION", Color.rgb(55, 63, 80)) {
                testNotification()
            }
        )
    }
            private fun setupMovieAutocomplete() {
        movieInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?, start: Int, count: Int, after: Int
            ) {}

            override fun onTextChanged(
                s: CharSequence?, start: Int, before: Int, count: Int
            ) {
                if (isSelectingMovie) return

                val query = s?.toString()?.trim() ?: ""

                searchRunnable?.let { searchHandler.removeCallbacks(it) }

                if (query.length < 2) {
                    movieSuggestions.removeAllViews()
                    movieSuggestions.visibility = View.GONE
                    return
                }

                searchRunnable = Runnable {
                    searchMovies(query)
                }

                searchHandler.postDelayed(searchRunnable!!, 400)
            }

            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun searchMovies(query: String) {
        Thread {
            var connection: HttpURLConnection? = null

            try {
                val encoded = java.net.URLEncoder.encode(
                    query, "UTF-8"
                )

                val url = URL(
                    "https://movieticketalertandroid.vercel.app/api/movies?q=$encoded"
                )

                connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000

                val response = connection.inputStream.bufferedReader().use {
                    it.readText()
                }

                val json = JSONObject(response)
                val results = json.optJSONArray("results") ?: JSONArray()

                val movies = mutableListOf<Pair<String, String>>()

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val title = item.optString("title").trim()
                    val releaseDate = item.optString("release_date")

                    if (title.isNotBlank()) {
                        val year = if (releaseDate.length >= 4) {
                            releaseDate.substring(0, 4)
                        } else {
                            ""
                        }

                        movies.add(Pair(title, year))
                    }
                }

                runOnUiThread {
                    if (movieInput.text.toString().trim() == query) {
                        showMovieSuggestions(movies)
                    }
                }

            } catch (e: Exception) {
                runOnUiThread {
                    if (movieInput.text.toString().trim() == query) {
                        movieSuggestions.removeAllViews()
                        movieSuggestions.visibility = View.GONE
                    }
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun showMovieSuggestions(
        movies: List<Pair<String, String>>
    ) {
        movieSuggestions.removeAllViews()

        if (movies.isEmpty()) {
            movieSuggestions.visibility = View.GONE
            return
        }

        movies.forEach { movie ->
            val title = movie.first
            val year = movie.second

            val item = TextView(this).apply {
                text = if (year.isNotBlank()) {
                    "$title  ($year)"
                } else {
                    title
                }

                textSize = 14f
                setTextColor(white)
                setPadding(dp(14), dp(13), dp(14), dp(13))
                setOnClickListener {
                    isSelectingMovie = true
                    movieInput.setText(title)
                    movieInput.setSelection(movieInput.text.length)
                    isSelectingMovie = false

                    movieSuggestions.removeAllViews()
                    movieSuggestions.visibility = View.GONE

                    val keyboard = getSystemService(
                        INPUT_METHOD_SERVICE
                    ) as android.view.inputmethod.InputMethodManager

                    keyboard.hideSoftInputFromWindow(
                        movieInput.windowToken, 0
                    )
                }
            }

            movieSuggestions.addView(item)

            val divider = View(this).apply {
                setBackgroundColor(Color.rgb(52, 58, 72))
            }

            movieSuggestions.addView(
                divider,
                LinearLayout.LayoutParams(-1, dp(1))
            )
        }

        movieSuggestions.visibility = View.VISIBLE
    }

    
private fun setupTheatreAutocomplete() {
    theatreInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(
            s: CharSequence?, start: Int, count: Int, after: Int
        ) {}

        override fun onTextChanged(
            s: CharSequence?, start: Int, before: Int, count: Int
        ) {
            if (isSelectingTheatre) return

            val query = s?.toString()?.trim() ?: ""

            theatreSearchRunnable?.let {
                theatreSearchHandler.removeCallbacks(it)
            }

            if (query.length < 2) {
                theatreSuggestions.removeAllViews()
                theatreSuggestions.visibility = View.GONE
                return
            }

            theatreSearchRunnable = Runnable {
                searchTheatres(query)
            }

            theatreSearchHandler.postDelayed(
                theatreSearchRunnable!!, 400
            )
        }

        override fun afterTextChanged(s: Editable?) {}
    })
}

private fun searchTheatres(query: String) {
    Thread {
        var connection: HttpURLConnection? = null

        try {
            val encoded = java.net.URLEncoder.encode(query, "UTF-8")
            val encodedCity = java.net.URLEncoder.encode(city, "UTF-8")

            val url = URL(
                "https://movieticketalertandroid.vercel.app/api/theatres?q=$encoded&city=$encodedCity"
            )

            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 15000
            connection.readTimeout = 15000

            val response = connection.inputStream.bufferedReader().use {
                it.readText()
            }

            val json = JSONObject(response)
            val results = json.optJSONArray("results") ?: JSONArray()

            val theatres = mutableListOf<Pair<String, String>>()

            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                val area = item.optString("area").trim()

                if (name.isNotBlank()) {
                    theatres.add(Pair(name, area))
                }
            }

            runOnUiThread {
                if (theatreInput.text.toString().trim() == query) {
                    showTheatreSuggestions(theatres)
                }
            }

        } catch (e: Exception) {
            runOnUiThread {
                if (theatreInput.text.toString().trim() == query) {
                    theatreSuggestions.removeAllViews()
                    theatreSuggestions.visibility = View.GONE
                }
            }
        } finally {
            connection?.disconnect()
        }
    }.start()
}

private fun showTheatreSuggestions(
    theatres: List<Pair<String, String>>
) {
    theatreSuggestions.removeAllViews()

    if (theatres.isEmpty()) {
        theatreSuggestions.visibility = View.GONE
        return
    }

    theatres.forEach { theatre ->
        val name = theatre.first
        val area = theatre.second

        val item = TextView(this).apply {
            text = if (area.isNotBlank()) {
                "$name  •  $area"
            } else {
                name
            }

            textSize = 14f
            setTextColor(white)
            setPadding(dp(14), dp(13), dp(14), dp(13))

            setOnClickListener {
                isSelectingTheatre = true
                theatreInput.setText(name)
                theatreInput.setSelection(theatreInput.text.length)
                isSelectingTheatre = false

                theatreSuggestions.removeAllViews()
                theatreSuggestions.visibility = View.GONE

                val keyboard = getSystemService(
                    INPUT_METHOD_SERVICE
                ) as android.view.inputmethod.InputMethodManager

                keyboard.hideSoftInputFromWindow(
                    theatreInput.windowToken, 0
                )
            }
        }

        theatreSuggestions.addView(item)

        val divider = View(this).apply {
            setBackgroundColor(Color.rgb(52, 58, 72))
        }

        theatreSuggestions.addView(
            divider,
            LinearLayout.LayoutParams(-1, dp(1))
        )
    }

    theatreSuggestions.visibility = View.VISIBLE
}

    private fun loadAllTheatres() {
        val movieName = movieInput.text.toString()
        Toast.makeText(this, "Loading theatres for $city...", Toast.LENGTH_SHORT).show()

        Thread {
            var connection: HttpURLConnection? = null
            try {
                val encodedCity = java.net.URLEncoder.encode(city, "UTF-8")
                val url = URL("https://movieticketalertandroid.vercel.app/api/theatres?all=1&city=$encodedCity")
                connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000

                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val results = JSONObject(response).optJSONArray("results") ?: JSONArray()
                val names = mutableListOf<String>()
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    if (name.isNotBlank()) names.add(name)
                }

                runOnUiThread {
                    if (names.isEmpty()) {
                        Toast.makeText(this, "No theatres listed for $city yet.", Toast.LENGTH_LONG).show()
                    } else {
                        selectedTheatres.addAll(names)
                        renderTab(currentTab)
                        movieInput.setText(movieName)
                        movieInput.setSelection(movieInput.text.length)
                        Toast.makeText(this, "${names.size} theatres loaded for $city.", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Could not load theatres. Please try again.", Toast.LENGTH_LONG).show()
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun addTheatre() {
        val movieName = movieInput.text.toString()
        val name = theatreInput.text.toString().trim()

        if (name.isBlank()) {
            theatreInput.error = "Enter theatre name"
            return
        }

        selectedTheatres.add(name)
        theatreInput.text.clear()

        renderTab(currentTab)
        movieInput.setText(movieName)
        movieInput.setSelection(movieInput.text.length)

        Toast.makeText(
            this,
            "Theatre added",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showSelectedTheatres() {
        if (selectedTheatres.isEmpty()) {
            addText(
                page,
                "No theatres selected yet.",
                12f, muted, false
            )
            return
        }

        selectedTheatres.toList().forEach { name ->
            val row = optionRow()

            row.addView(
                TextView(this).apply {
                    text = "🎬  $name"
                    textSize = 13f
                    setTextColor(white)
                },
                LinearLayout.LayoutParams(0, dp(42), 1f)
            )

            row.addView(
                TextView(this).apply {
                    text = "REMOVE"
                    textSize = 11f
                    setTextColor(accent)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener {
                        selectedTheatres.remove(name)
                        renderTab(currentTab)
                    }
                }
            )

            page.addView(
                row,
                LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(5)
                }
            )
        }
    }

    private fun optionRow(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = rounded(panel, 10)
        }
    }

    private fun showActiveAlerts() {
        addSpace(page, 12)

        val sectionHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }

        sectionHeader.addView(
            addText(
                LinearLayout(this),
                "🎟  YOUR ACTIVE ALERTS",
                17f,
                white,
                true
            ),
            LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        sectionHeader.addView(
            addText(
                LinearLayout(this),
                "${savedAlerts.size} SAVED",
                10f,
                gold,
                true
            )
        )

        page.addView(sectionHeader)
        addSpace(page, 12)

        if (savedAlerts.isEmpty()) {
            val emptyCard = card()

            emptyCard.addView(
                addText(
                    LinearLayout(this),
                    "🎬",
                    32f,
                    gold,
                    true
                )
            )

            emptyCard.addView(
                addText(
                    LinearLayout(this),
                    "YOUR NEXT MOVIE ALERT STARTS HERE",
                    14f,
                    white,
                    true
                )
            )

            emptyCard.addView(
                addText(
                    LinearLayout(this),
                    "Choose a movie and theatre above. We'll save your alert here.",
                    12f,
                    muted,
                    false
                )
            )

            page.addView(emptyCard)
        } else {
            savedAlerts.toList().forEach { alert ->
                val parts = alert.split("|", limit = 3)

                val movie = parts.getOrElse(0) { "Movie" }
                val theatres = parts.getOrElse(1) {
                    "Theatres not specified"
                }
                val sources = parts.getOrElse(2) {
                    "BookMyShow, District"
                }

                val box = card()

                box.setBackground(
                    rounded(panel, 18)
                )

                val topLine = View(this).apply {
                    setBackgroundColor(tfiRed)
                }

                box.addView(
                    topLine,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(4)
                    )
                )

                addSpace(box, 8)

                box.addView(
                    addText(
                        LinearLayout(this),
                        "NOW TRACKING",
                        10f,
                        gold,
                        true
                    )
                )

                addSpace(box, 5)

                box.addView(
                    addText(
                        LinearLayout(this),
                        "🎬  $movie",
                        18f,
                        white,
                        true
                    )
                )

                addSpace(box, 8)

                box.addView(
                    addText(
                        LinearLayout(this),
                        "📍  CITY",
                        10f,
                        gold,
                        true
                    )
                )

                box.addView(
                    addText(
                        LinearLayout(this),
                        city,
                        13f,
                        white,
                        false
                    )
                )

                addSpace(box, 7)

                box.addView(
                    addText(
                        LinearLayout(this),
                        "🏢  THEATRES",
                        10f,
                        gold,
                        true
                    )
                )

                box.addView(
                    addText(
                        LinearLayout(this),
                        theatres,
                        13f,
                        white,
                        false
                    )
                )

                addSpace(box, 7)

                box.addView(
                    addText(
                        LinearLayout(this),
                        "🔔  BOOKING SOURCES",
                        10f,
                        gold,
                        true
                    )
                )

                box.addView(
                    addText(
                        LinearLayout(this),
                        sources,
                        13f,
                        white,
                        true
                    )
                )

                addSpace(box, 10)

                val removeButton = TextView(this).apply {
                    text = "✕   REMOVE THIS ALERT"
                    textSize = 11f
                    setTextColor(Color.WHITE)
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    gravity = android.view.Gravity.CENTER
                    setPadding(
                        dp(12),
                        dp(12),
                        dp(12),
                        dp(12)
                    )
                    background = rounded(tfiRed, 10)

                    setOnClickListener {
                        deactivateBackendAlert(alert)
                        savedAlerts.remove(alert)
                        persistAlerts()
                        CloudAccountSync.syncAlerts(this@MainActivity, savedAlerts.toSet())
                        renderTab(currentTab)

                        if (savedAlerts.isEmpty()) {
                            WorkManager.getInstance(this@MainActivity)
                                .cancelUniqueWork(
                                    BmsMonitorWorker.UNIQUE_WORK
                                )
                        }
                    }
                }

                box.addView(
                    removeButton,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                )

                page.addView(box)
                addSpace(page, 10)
            }
        }

        addSpace(page, 12)

        val stopButton = makeButton(
            "STOP BACKGROUND MONITORING",
            Color.rgb(90, 48, 57)
        ) {
            WorkManager.getInstance(this)
                .cancelUniqueWork(BmsMonitorWorker.UNIQUE_WORK)

            Toast.makeText(
                this,
                "Background monitoring stopped",
                Toast.LENGTH_SHORT
            ).show()
        }

        page.addView(stopButton)
        addSpace(page, 12)
    }

        
    private fun showEvents() {
        showHeader()

        addSpace(page, 12)

        val hero = card()
        hero.setBackground(rounded(tfiRed, 18))

        hero.addView(
            addText(
                LinearLayout(this),
                "✨  BEYOND THE BIG SCREEN",
                11f,
                gold,
                true
            )
        )

        addSpace(hero, 10)

        hero.addView(
            addText(
                LinearLayout(this),
                "LIVE THE\nCINEMA MAGIC",
                26f,
                white,
                true
            )
        )

        addSpace(hero, 8)

        hero.addView(
            addText(
                LinearLayout(this),
                "Discover unforgettable entertainment experiences.",
                13f,
                white,
                false
            )
        )

        page.addView(hero)

        addSpace(page, 18)

        addText(
            page,
            "EXPLORE LIVE EXPERIENCES",
            16f,
            gold,
            true
        )

        addSpace(page, 10)

        val events = listOf(
            Pair("🎤", "LIVE CONCERTS"),
            Pair("🏆", "SPORTS EVENTS"),
            Pair("🎭", "STAGE SHOWS"),
            Pair("🌟", "SPECIAL EVENTS")
        )

        events.forEach { event ->
            val box = card()

            box.addView(
                addText(
                    LinearLayout(this),
                    event.first + "   " + event.second,
                    16f,
                    white,
                    true
                )
            )

            addSpace(box, 5)

            box.addView(
                addText(
                    LinearLayout(this),
                    "More experiences coming soon.",
                    12f,
                    muted,
                    false
                )
            )

            page.addView(box)
            addSpace(page, 9)
        }
    }


    
    private fun showProfile() {
        showHeader()

        addSpace(page, 12)

        val hero = card()
        hero.setBackground(rounded(tfiRed, 18))

        hero.addView(
            addText(
                LinearLayout(this),
                "🌟  YOUR CINEMA SPACE",
                11f,
                gold,
                true
            )
        )

        addSpace(hero, 8)

        hero.addView(
            addText(
                LinearLayout(this),
                "PROFILE &\nSETTINGS",
                25f,
                white,
                true
            )
        )

        addSpace(hero, 6)

        hero.addView(
            addText(
                LinearLayout(this),
                "Manage your movie alert experience.",
                13f,
                white,
                false
            )
        )

        page.addView(hero)

        addSpace(page, 18)

        addText(
            page,
            "YOUR PREFERENCES",
            16f,
            gold,
            true
        )

        addSpace(page, 10)

        val cityBox = card()

        cityBox.addView(
            addText(
                LinearLayout(this),
                "📍  MONITORING CITY",
                11f,
                gold,
                true
            )
        )

        addSpace(cityBox, 6)

        cityBox.addView(
            addText(
                LinearLayout(this),
                city,
                20f,
                white,
                true
            )
        )

        addSpace(cityBox, 8)

        cityBox.addView(
            makeButton("CHANGE CITY", tfiRed) {
                chooseCity()
            }
        )

        page.addView(cityBox)

        addSpace(page, 12)

        val pushCard = card()
        pushCard.addView(addText(LinearLayout(this), "📲  REMOTE PUSH DIAGNOSTICS", 14f, gold, true))
        addSpace(pushCard, 7)
        val pushStatus = prefs.getString("push_registration_status", "Not checked yet") ?: "Not checked yet"
        val tokenSuffix = prefs.getString("push_token_suffix", null)
        val checkedAt = prefs.getLong("push_registration_time", 0L)
        val checkedText = if (checkedAt > 0L) {
            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(checkedAt))
        } else {
            "No registration attempt recorded"
        }
        pushCard.addView(addText(LinearLayout(this), "Status: $pushStatus", 12f, white, true))
        addSpace(pushCard, 4)
        pushCard.addView(addText(LinearLayout(this),
            "Token: ${if (tokenSuffix.isNullOrBlank()) "not received" else "…$tokenSuffix"}",
            11f, muted, false))
        pushCard.addView(addText(LinearLayout(this), "Last attempt: $checkedText", 11f, muted, false))
        addSpace(pushCard, 8)
        pushCard.addView(makeButton("RETRY PUSH REGISTRATION", tfiRed) {
            registerForRemotePush()
            Toast.makeText(this, "Checking Firebase token and registering…", Toast.LENGTH_SHORT).show()
        })
        page.addView(pushCard)

        addSpace(page, 12)

        val updateCard = card()
        updateCard.addView(addText(LinearLayout(this), "⬆️  APP UPDATES", 14f, gold, true))
        addSpace(updateCard, 6)
        updateCard.addView(addText(LinearLayout(this),
            "Check for new versions and install updates directly from the app.",
            12f, muted, false))
        addSpace(updateCard, 8)
        updateCard.addView(makeButton("CHECK FOR UPDATES", tfiRed) {
            checkForAppUpdate(silent = false)
        })
        page.addView(updateCard)

        addSpace(page, 12)

        val info = card()

        info.addView(
            addText(
                LinearLayout(this),
                "🔔  ALERT MONITORING",
                14f,
                gold,
                true
            )
        )

        addSpace(info, 7)

        info.addView(
            addText(
                LinearLayout(this),
                "Background checks run approximately every 15 minutes. Android may delay background work.",
                12f,
                muted,
                false
            )
        )

        page.addView(info)

        addSpace(page, 12)

        val about = card()

        about.addView(
            addText(
                LinearLayout(this),
                "🎬  MOVIE TICKET ALERT APP",
                15f,
                white,
                true
            )
        )

        addSpace(about, 5)

        about.addView(
            addText(
                LinearLayout(this),
                "Made for movie lovers. Powered by the love of Telugu cinema.",
                12f,
                muted,
                false
            )
        )

        page.addView(about)

        addSpace(page, 12)
        val accountCard = card()
        accountCard.addView(addText(LinearLayout(this), "☁️  CLOUD ACCOUNT", 14f, gold, true))
        addSpace(accountCard, 6)
        val signedInEmail = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email ?: "Signed in"
        accountCard.addView(addText(LinearLayout(this), "Account: $signedInEmail", 12f, white, false))
        addSpace(accountCard, 8)
        accountCard.addView(makeButton("SIGN OUT", tfiRed) {
            AlertDialog.Builder(this)
                .setTitle("Sign out?")
                .setMessage("Your cloud-saved alerts remain linked to your account.")
                .setPositiveButton("SIGN OUT") { _, _ ->
                    Thread {
                        val auth = runCatching { AuthToken.header() }.getOrNull()
                        runOnUiThread {
                    WorkManager.getInstance(this).cancelAllWork()
                    savedAlerts.forEach { deactivateBackendAlert(it, auth) }
                    savedAlerts.clear()
                    clearLocalAccountData()
                    com.google.firebase.auth.FirebaseAuth.getInstance().signOut()
                    com.google.firebase.messaging.FirebaseMessaging.getInstance().deleteToken()
                        .addOnCompleteListener {
                            startActivity(android.content.Intent(this, LoginActivity::class.java))
                            finish()
                        }
                        }
                    }.start()
                }
                .setNegativeButton("CANCEL", null)
                .show()
        })
        page.addView(accountCard)
    }


    private fun saveAlert() {
        val name = movieInput.text.toString().trim()
        val places = selectedTheatres.toList()
        val sources = selectedSources.toList()

        if (name.isBlank()) {
            movieInput.error = "Select or enter a movie name"
            return
        }

        if (sources.isEmpty()) {
            Toast.makeText(
                this,
                "Select BookMyShow or District",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        if (places.isEmpty()) {
            Toast.makeText(
                this,
                "Add at least one theatre",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

         savedAlerts.add(
            "${name.replace('|', ' ')}|" +
            "${places.joinToString(", ").replace('|', ' ')}|" +
            "${sources.joinToString(", ")}|" +
            "${city.replace('|', ' ')}"
        )

        persistAlerts()
        CloudAccountSync.syncAlerts(this, savedAlerts.toSet())
        syncAlertToBackend(name, places, sources)
        startMonitoring()

        Toast.makeText(
            this,
            "Alert saved on phone. Backend sync started.",
            Toast.LENGTH_LONG
        ).show()

        renderTab("Home")
    }

    private fun clearLocalAccountData() {
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith("district_") }.forEach { edit.remove(it) }
        edit.remove("alerts").remove("device_id").remove("owner_uid")
            .remove("cloud_imported").apply()
    }

    private fun persistAlerts() {
        prefs.edit()
            .putStringSet("alerts", savedAlerts.toSet())
            .apply()
    }

    private fun syncAlertToBackend(
        movie: String,
        theatres: List<String>,
        sources: List<String>,
        alertCity: String = city
    ) {
        val deviceId = prefs.getString("device_id", null)
            ?: UUID.randomUUID().toString().also {
                prefs.edit().putString("device_id", it).apply()
            }

        Thread {
            var successful = true

            for (theatre in theatres) {
                var connection: HttpURLConnection? = null

                try {
                    val url = URL(
                        "https://movieticketalertandroid.vercel.app/api/alerts"
                    )

                    connection = url.openConnection() as HttpURLConnection
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 15000
                    connection.readTimeout = 15000
                    connection.doOutput = true
                    connection.setRequestProperty(
                        "Content-Type",
                        "application/json"
                    )

                    val body = JSONObject().apply {
                        put("device_id", deviceId)
                        put("movie_name", movie)
                        put("city", alertCity)
                        put("theatre", theatre)
                        put("sources", JSONArray(sources))
                    }

                    connection.outputStream.use { output ->
                        output.write(
                            body.toString().toByteArray(Charsets.UTF_8)
                        )
                    }

                    if (connection.responseCode !in 200..299) {
                        successful = false
                    }

                } catch (e: Exception) {
                    successful = false
                } finally {
                    connection?.disconnect()
                }
            }

            runOnUiThread {
                Toast.makeText(
                    this,
                    if (successful) "Backend sync successful"
                    else "Backend sync failed. Phone alert is saved.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }


    private fun deactivateBackendAlert(alert: String, auth: String? = null) {
        val parts = alert.split("|", limit = 4)
        if (parts.size < 4) return

        val movie = parts[0].trim()
        val theatres = parts[1].split(",").map { it.trim() }.filter { it.isNotBlank() }
        val sources = parts[2].split(",").map { it.trim() }.filter { it.isNotBlank() }
        val alertCity = parts[3].trim()
        val deviceId = prefs.getString("device_id", null) ?: return

        Thread {
            for (theatre in theatres) {
                for (source in sources) {
                    var connection: HttpURLConnection? = null
                    try {
                        connection = (URL(
                            "https://movieticketalertandroid.vercel.app/api/alerts"
                        ).openConnection() as HttpURLConnection).apply {
                            requestMethod = "DELETE"
                            connectTimeout = 12000
                            readTimeout = 12000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json")
                            setRequestProperty("Authorization", auth ?: AuthToken.header())
                        }

                        val body = JSONObject().apply {
                            put("device_id", deviceId)
                            put("movie_name", movie)
                            put("city", alertCity)
                            put("theatre", theatre)
                            put("source", source)
                        }

                        connection.outputStream.use { output ->
                            output.write(body.toString().toByteArray(Charsets.UTF_8))
                        }
                        connection.responseCode
                    } catch (e: Exception) {
                        // Local removal remains in place; backend can be reconciled later.
                    } finally {
                        connection?.disconnect()
                    }
                }
            }
        }.start()
    }

    private fun startMonitoring() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val periodic =
            PeriodicWorkRequestBuilder<BmsMonitorWorker>(
                15, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            BmsMonitorWorker.UNIQUE_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            periodic
        )

        val once = OneTimeWorkRequestBuilder<BmsMonitorWorker>()
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(this).enqueue(once)
    }

    private fun testNotification() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100
            )
            return
        }

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, "movie_alerts")
        } else {
            Notification.Builder(this)
        }

        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Movie Ticket Alert")
            .setContentText("Test notification is working.")
            .setAutoCancel(true)
            .build()

        getSystemService(NotificationManager::class.java)
            .notify(1001, notification)
    }

    private fun chooseCity() {
        AlertDialog.Builder(this)
            .setTitle("Choose Telangana city")
            .setItems(
                (telanganaCities + "Other / Enter city").toTypedArray()
            ) { _, which ->
                if (which < telanganaCities.size) {
                    saveCity(telanganaCities[which])
                } else {
                    showCustomCityDialog()
                }
            }
            .setNeutralButton("TYPE CITY") { _, _ ->
                showCustomCityDialog()
            }
            .show()
    }

    private fun showCustomCityDialog() {
        val input = EditText(this).apply {
            hint = "Enter city name"
            setText(city)
            setSingleLine(true)
        }

        AlertDialog.Builder(this)
            .setTitle("Enter city")
            .setView(input)
            .setPositiveButton("SAVE") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isNotBlank()) saveCity(value)
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun saveCity(value: String) {
        city = value
        prefs.edit().putString("city", city).apply()
        renderTab(currentTab)
    }

    private fun card(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = rounded(panel, 15)
        }

    private fun addText(
        parent: LinearLayout,
        value: String,
        size: Float,
        color: Int,
        bold: Boolean
    ): TextView {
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

    private fun makeButton(
        label: String,
        color: Int,
        action: () -> Unit
    ): Button =
        Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(white)
            background = rounded(color, 12)
            setOnClickListener { action() }
        }

    private fun rounded(
        color: Int,
        radius: Int
    ) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun addSpace(parent: LinearLayout, height: Int) {
        parent.addView(spaceView(height))
    }

    private fun spaceView(height: Int): View =
        View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, dp(height))
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
    
}
    
