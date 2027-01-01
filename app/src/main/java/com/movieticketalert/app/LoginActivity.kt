package com.movieticketalert.app

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class LoginActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private var creating = false
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var action: Button
    private lateinit var toggle: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (auth.currentUser != null) { openApp(); return }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 32, 48, 32)
            setBackgroundColor(0xFFF8F8FB.toInt())
        }
        root.addView(TextView(this).apply {
            text = "MOVIE TICKET ALERT"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(0xFFEF3763.toInt())
        })
        root.addView(TextView(this).apply {
            text = "Sign in to sync your movie alerts across devices"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 24)
        })
        email = EditText(this).apply { hint = "Email address"; inputType = 33 }
        password = EditText(this).apply { hint = "Password (6+ characters)"; inputType = 129 }
        root.addView(email)
        root.addView(password)
        action = Button(this).apply {
            text = "SIGN IN"
            setOnClickListener { submit() }
        }
        root.addView(action)
        toggle = TextView(this).apply {
            text = "New user? Create account"
            gravity = Gravity.CENTER
            setPadding(0, 20, 0, 20)
            setOnClickListener {
                creating = !creating
                action.text = if (creating) "CREATE ACCOUNT" else "SIGN IN"
                toggle.text = if (creating) "Already registered? Sign in" else "New user? Create account"
            }
        }
        root.addView(toggle)
        root.addView(TextView(this).apply {
            text = "BookMyShow account linking will be supported only through official authorization. Never enter your BookMyShow password or OTP here."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xFF777A84.toInt())
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun submit() {
        val mail = email.text.toString().trim()
        val pass = password.text.toString()
        if (mail.isBlank() || pass.length < 6) {
            Toast.makeText(this, "Enter a valid email and password (minimum 6 characters).", Toast.LENGTH_LONG).show()
            return
        }
        action.isEnabled = false
        val task = if (creating) auth.createUserWithEmailAndPassword(mail, pass)
                   else auth.signInWithEmailAndPassword(mail, pass)
        task.addOnCompleteListener { result ->
            action.isEnabled = true
            if (!result.isSuccessful) {
                AlertDialog.Builder(this)
                    .setMessage(result.exception?.localizedMessage ?: "Authentication failed")
                    .setPositiveButton("OK", null).show()
                return@addOnCompleteListener
            }
            val user = auth.currentUser
            if (user == null) { openApp(); return@addOnCompleteListener }
            val profile = hashMapOf<String, Any>(
                "email" to (user.email ?: mail),
                "updatedAt" to System.currentTimeMillis()
            )
            FirebaseFirestore.getInstance().collection("users").document(user.uid)
                .set(profile, com.google.firebase.firestore.SetOptions.merge())
                .addOnCompleteListener { openApp() }
        }
    }

    private fun openApp() {
        startActivity(android.content.Intent(this, MainActivity::class.java))
        finish()
    }
}
