package com.movieticketalert.app

import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit

object AuthToken {
    /** Blocking: call only from a background thread. */
    fun header(): String {
        val user = FirebaseAuth.getInstance().currentUser ?: error("Not signed in")
        return "Bearer " + Tasks.await(user.getIdToken(false), 15, TimeUnit.SECONDS).token
    }
}
