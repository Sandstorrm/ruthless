package me.sandstorm.ruthless.guard

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/** Placeholder until the offline PIN panel (plan step 11). Shows only the version. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            text = "Guard ${BuildConfig.REPO_VERSION}"
            textSize = 20f
            setPadding(48, 96, 48, 48)
        })
    }
}
