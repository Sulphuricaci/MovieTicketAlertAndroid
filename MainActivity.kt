package com.movieticketalert.app
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.app.Activity
import android.os.Bundle
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.*
import android.graphics.Color

class MainActivity : Activity() {
    private val bg = Color.rgb(11,14,22)
    private val panel = Color.rgb(21,26,39)
    private val accent = Color.rgb(166,168,255)
    private val theatres = listOf("Prasads", "Allu Cinemas Dolby", "All Hyderabad theatres")
    private lateinit var movie: EditText
    private lateinit var opening: CheckBox
    private lateinit var seats: CheckBox
    private val theatreChecks = mutableListOf<CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val saved = getSharedPreferences("watchlist", Context.MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(20), dp(18), dp(20), dp(24))
        }
        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)

        val header = TextView(this).apply {
            text = "🎬  MOVIE TICKET ALERT"
            textSize = 19f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(22))
        }
        root.addView(header)
        val headline = TextView(this).apply {
            text = "Never miss\\nthe tickets."
            textSize = 38f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(8))
        }
        root.addView(headline)
        root.addView(label("Track booking openings and seat releases for any movie in Hyderabad."))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(18))
            setBackgroundColor(panel)
        }
        val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(22) }
        root.addView(card, lp)

        card.addView(section("1. Choose a movie"))
        card.addView(label("Movie name"))
        movie = EditText(this).apply {
            hint = "Enter any movie name"
            setSingleLine(true); textSize = 16f
            setTextColor(Color.WHITE); setHintTextColor(Color.LTGRAY)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(Color.rgb(13,17,27))
            setText(saved.getString("movie", ""))
        }
        card.addView(movie, LinearLayout.LayoutParams(-1, dp(52)))

        card.addView(section("2. Choose theatres"))
        theatres.forEachIndexed { index, name ->
            val check = CheckBox(this).apply {
                text = name; textSize = 15f; setTextColor(Color.WHITE)
                buttonTintList = android.content.res.ColorStateList.valueOf(accent)
                isChecked = saved.getBoolean("theatre_$index", index < 2)
                setPadding(dp(2), dp(6), 0, dp(6))
            }
            theatreChecks.add(check); card.addView(check)
        }

        card.addView(section("3. Alert me when"))
        opening = checkbox("Bookings open", saved.getBoolean("opening", true))
        seats = checkbox("Seats become available / blocked seats are released", saved.getBoolean("seats", true))
        card.addView(opening); card.addView(seats)

        val save = Button(this).apply {
            text = "SAVE MY ALERT"
            setTextColor(Color.rgb(16,19,29)); setBackgroundColor(accent)
            textSize = 15f; setTypeface(null, Typeface.BOLD)
        }
        card.addView(save, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(18) })

        val status = TextView(this).apply {
            text = "No movie selected yet"
            textSize = 13f; setTextColor(Color.LTGRAY)
            setPadding(0, dp(16), 0, dp(8))
        }
        card.addView(status)
        val note = TextView(this).apply {
            text = "Setup preview: preferences are saved on this phone. Live BookMyShow monitoring and Telegram/push alerts still need a connected monitoring backend and a supported ticket-data source."
            textSize = 12f; setTextColor(Color.rgb(202,191,210))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(36,33,49))
        }
        card.addView(note)

        save.setOnClickListener {
            val title = movie.text.toString().trim()
            val chosen = theatreChecks.mapIndexedNotNull { i, c -> if (c.isChecked) theatres[i] else null }
            if (title.isBlank()) { movie.error = "Enter a movie name"; return@setOnClickListener }
            if (chosen.isEmpty()) { Toast.makeText(this, "Select at least one theatre", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            saved.edit().putString("movie", title)
                .putBoolean("opening", opening.isChecked).putBoolean("seats", seats.isChecked)
                .apply {
                    theatreChecks.forEachIndexed { i, c -> putBoolean("theatre_$i", c.isChecked) }
                }.apply()
            status.text = "Watching: $title\\n${chosen.joinToString(" • ")}"
            Toast.makeText(this, "Alert preferences saved", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun section(s: String) = TextView(this).apply {
        text = s; textSize = 17f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(22), 0, dp(10))
    }
    private fun label(s: String) = TextView(this).apply {
        text = s; textSize = 13f; setTextColor(Color.LTGRAY); setPadding(0, dp(4), 0, dp(10))
    }
    private fun checkbox(s: String, checked: Boolean) = CheckBox(this).apply {
        text = s; isChecked = checked; textSize = 14f; setTextColor(Color.WHITE)
        buttonTintList = android.content.res.ColorStateList.valueOf(accent)
        setPadding(0, dp(5), 0, dp(5))
    }
}
