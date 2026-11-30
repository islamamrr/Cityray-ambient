package dev.carapps.rules

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the service after boot, after an app update, and on the 15-minute keep-alive alarm. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!RuleStore(context).serviceOn) return
        if (intent.action != RulesService.ACTION_KEEPALIVE) RulesLog.add("Start on ${intent.action?.substringAfterLast('.')}")
        RulesService.start(context)
    }
}
