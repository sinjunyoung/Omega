package com.sinjunyoung.omega.backup

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.sinjunyoung.omega.MainActivity

class GoogleAuthRedirectActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.data?.let(GoogleAuth::onRedirect)
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
