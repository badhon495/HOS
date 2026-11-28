package com.hos.app.core.shortcuts

import com.hos.app.core.i18n.tr

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.TileService
import com.hos.app.MainActivity

/** Quick Settings tile: opens the expense editor, like the tr("Add expense") launcher shortcut. */
class QuickSpendTile : TileService() {
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val intent = Intent(this, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_SPEND)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // Runs after the user unlocks the phone, so a locked device never shows the editor.
        unlockAndRun {
            if (Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }
}
