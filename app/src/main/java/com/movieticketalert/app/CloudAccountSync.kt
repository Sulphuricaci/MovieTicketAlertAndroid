package com.movieticketalert.app

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

object CloudAccountSync {
    private const val TAG = "MovieTicketCloud"

    fun syncAlerts(context: Context, alerts: Set<String>) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        val payload = hashMapOf<String, Any>(
            "alerts" to alerts.toList(),
            "updatedAt" to System.currentTimeMillis()
        )
        FirebaseFirestore.getInstance().collection("users").document(user.uid)
            .set(payload, com.google.firebase.firestore.SetOptions.merge())
            .addOnFailureListener { Log.e(TAG, "Cloud alert sync failed", it) }
    }

    fun restoreAlerts(context: Context, callback: (Set<String>) -> Unit) {
        val user = FirebaseAuth.getInstance().currentUser ?: return
        FirebaseFirestore.getInstance().collection("users").document(user.uid)
            .get()
            .addOnSuccessListener { snapshot ->
                val values = snapshot.get("alerts") as? List<*>
                callback(values?.mapNotNull { it as? String }?.toSet() ?: emptySet())
            }
            .addOnFailureListener { Log.e(TAG, "Cloud alert restore failed", it) }
    }
}
