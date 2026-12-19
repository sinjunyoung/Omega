package com.sinjunyoung.omega

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process

// Restarts the app from a process of its own (":restart" in the manifest): it kills the app's
// process, starts MainActivity in a new one, optionally straight into a game, and ends itself.
// Used when a core does not finish closing: the next game cannot load in the same process while
// the previous one is still being torn down, and waiting for it ended in the system killing the app.
class RestartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pid = intent.getIntExtra(EXTRA_PID, -1)
        if (pid > 0) {
            Process.killProcess(pid)
        }
        val next = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        intent.getStringExtra(MainActivity.EXTRA_LAUNCH_PATH)?.let { next.putExtra(MainActivity.EXTRA_LAUNCH_PATH, it) }
        startActivity(next)
        finish()
        Runtime.getRuntime().exit(0)
    }

    companion object {
        private const val EXTRA_PID = "omega.restartPid"

        fun restart(context: Context, launchPath: String?) {
            val intent = Intent(context, RestartActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_PID, Process.myPid())
            launchPath?.let { intent.putExtra(MainActivity.EXTRA_LAUNCH_PATH, it) }
            context.startActivity(intent)
        }
    }
}
