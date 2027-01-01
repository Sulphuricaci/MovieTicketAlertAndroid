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

    private val bg = Color.rgb(12, 15, 24)
    private val panel = Color.rgb(25, 30, 43)
    private val accent = Color.rgb(245, 65, 91)
    private val white = Color.WHITE
    private val muted = Color.rgb(164, 173, 190)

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

    private var city = "Hyderabad"
    private var currentTab = "Home"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        city = prefs.getString("city", "Hyderabad") ?: "Hyderabad"
        savedAlerts.addAll(
            prefs.getStringSet("alerts", emptySet()) ?: emptySet()
        )

        createNotificationChannel()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100
            )
        }

        buildApp()

        if (savedAlerts.isNotEmpty()) startMonitoring()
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
            root.addView(
                buildBottomNav(),
                LinearLayout.LayoutParams(-1, dp(66))
            )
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
        hero.addView(addText(
            LinearLayout(this), "It All Starts Here!", 23f, white, true
        ))
        hero.addView(addText(
            LinearLayout(this),
            "Movies, shows and ticket alerts in one place.",
            13f, muted, false
        ))
        hero.addView(spaceView(10))
        hero.addView(makeButton("CHOOSE CITY", accent) { chooseCity() })
        page.addView(hero)

        addSpace(page, 14)

        val banner = card()
        banner.addView(addText(
            LinearLayout(this),
            "Discover movies around you", 16f, white, true
        ))
        banner.addView(addText(
            LinearLayout(this),
            "Search movies and theatres to create alerts.",
            12f, muted, false
        ))
        page.addView(banner)

        addSpace(page, 18)
        showAlertForm()
        addSpace(page, 16)
        showActiveAlerts()
        addSpace(page, 12)

        addText(
            page,
            "Note: Public listing changes are not proof of ticket availability. Exact seat counts require verified seat-map data.",
            11f, muted, false
        )
    }

    private fun showMovies() {
        showHeader()
        addText(page, "Find your movie", 23f, white, true)
        addSpace(page, 6)
        addText(
            page,
            "Search by movie name and add your preferred theatres.",
            13f, muted, false
        )
        addSpace(page, 18)
        showAlertForm()
        addSpace(page, 20)
        showActiveAlerts()
    }

    private fun showAlertForm() {
        addText(page, "CREATE TICKET ALERT", 13f, accent, true)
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

    private fun addTheatre() {
        val name = theatreInput.text.toString().trim()

        if (name.isBlank()) {
            theatreInput.error = "Enter theatre name"
            return
        }

        selectedTheatres.add(name)
        theatreInput.text.clear()

        renderTab(currentTab)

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
        addText(page, "YOUR ACTIVE ALERTS", 16f, white, true)
        addSpace(page, 8)

        if (savedAlerts.isEmpty()) {
            addText(
                page,
                "No alerts yet. Add a movie above to get started.",
                13f, muted, false
            )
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

                box.addView(addText(
                    LinearLayout(this),
                    "🎬  $movie", 15f, white, true
                ))

                box.addView(addText(
                    LinearLayout(this),
                    "📍  $city", 12f, muted, false
                ))

                box.addView(addText(
                    LinearLayout(this),
                    "🏢  $theatres", 12f, muted, false
                ))

                box.addView(addText(
                    LinearLayout(this),
                    "🔔  $sources", 12f, accent, true
                ))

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
                            WorkManager.getInstance(this@MainActivity)
                                .cancelUniqu
