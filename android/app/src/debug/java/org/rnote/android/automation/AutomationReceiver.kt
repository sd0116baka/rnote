package org.rnote.android.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import org.rnote.android.MainActivity

/**
 * Debug-only entry point. Sends one JSON editor command and runs it in
 * [MainActivity] through the same automation path the UI uses.
 */
class AutomationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_AUTOMATION) return
        val raw = intent.getStringExtra(EXTRA_COMMAND) ?: return
        val command = runCatching { JSONObject(raw) }.getOrNull() ?: return
        Handler(Looper.getMainLooper()).post {
            MainActivity.enqueueAutomation(command)
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
        }
    }

    companion object {
        const val ACTION_AUTOMATION = "org.rnote.android.AUTOMATION"
        const val EXTRA_COMMAND = "command"
    }
}
