package com.example.campusmart

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.campusmart.data.Session

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (Session(context).isLoggedIn) {
            CloudPollJobService.schedulePeriodic(context)
        }
    }
}
