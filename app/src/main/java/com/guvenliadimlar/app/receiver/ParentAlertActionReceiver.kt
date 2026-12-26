package com.guvenliadimlar.app.receiver

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.ExtensionRequest
import com.guvenliadimlar.app.model.ParentCommand
import com.guvenliadimlar.app.sync.CloudSyncHelper
import org.json.JSONObject
import java.util.UUID
import kotlin.concurrent.thread

class ParentAlertActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val code = intent.getStringExtra(EXTRA_FAMILY_CODE) ?: return
        val pkg = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: ""
        val minutes = intent.getIntExtra(EXTRA_MINUTES, 15)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, 0)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (notifId != 0) nm.cancel(notifId)

        val prefs = PrefsManager(context)
        prefs.savePendingExtension(ExtensionRequest(active = false), code)

        val cmdType: String
        val payload: String
        val msg: String

        when (action) {
            ACTION_APPROVE_EXTENSION -> {
                if (pkg.isBlank() || pkg == "__DAILY_QUOTA__") {
                    cmdType = ParentCommand.TYPE_GRANT_BONUS_QUOTA
                    payload = JSONObject().put("minutes", minutes).toString()
                } else {
                    cmdType = ParentCommand.TYPE_GRANT_BONUS_APP
                    payload = JSONObject().put("pkg", pkg).put("minutes", minutes).toString()
                }
                msg = "+$minutes dk ek süre onaylandı."
            }
            ACTION_DENY_EXTENSION -> {
                cmdType = ParentCommand.TYPE_DENY_EXTENSION
                payload = "{}"
                msg = "Ek süre isteği reddedildi."
            }
            else -> return
        }

        val pendingResult = goAsync()
        thread(isDaemon = true) {
            try {
                CloudSyncHelper.sendCommand(
                    code,
                    ParentCommand(UUID.randomUUID().toString(), cmdType, payload, System.currentTimeMillis())
                )
            } finally {
                pendingResult.finish()
            }
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val ACTION_APPROVE_EXTENSION = "com.guvenliadimlar.app.APPROVE_EXT"
        const val ACTION_DENY_EXTENSION = "com.guvenliadimlar.app.DENY_EXT"
        const val EXTRA_FAMILY_CODE = "family_code"
        const val EXTRA_PACKAGE_NAME = "pkg"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_NOTIF_ID = "notif_id"
    }
}
