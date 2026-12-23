package com.stillalv.antigravityremote

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Process

/**
 * Runs in a tiny isolated ":relaunch" process (ProcessPhoenix pattern) so we can
 * cleanly restart the main GeckoRuntime process with an updated displayDensityOverride
 * without triggering Android 12+ background activity launch restrictions.
 */
class RelaunchActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val oldMainPid = intent.getIntExtra(EXTRA_MAIN_PID, -1)
        if (oldMainPid > 0 && oldMainPid != Process.myPid()) {
            Process.killProcess(oldMainPid)
        }

        val nextIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        }
        startActivity(nextIntent)
        finish()
        Runtime.getRuntime().exit(0)
    }

    companion object {
        const val EXTRA_MAIN_PID = "extra_main_pid"
    }
}
