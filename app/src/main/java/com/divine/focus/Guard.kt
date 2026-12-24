@file:Suppress("DEPRECATION")
package com.divine.focus

import android.accessibilityservice.AccessibilityService
import android.content.*
import android.content.pm.*
import android.media.AudioManager
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityEvent
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

const val IG = "com.instagram.android"
const val FB = "com.facebook.katana"

fun Context.safeApps(): List<ApplicationInfo> {
    val pm = packageManager
    val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val reserved = pm.queryIntentActivities(home,PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo.packageName }.toMutableSet()
    reserved.add(packageName)
    getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let(reserved::add)
    Telephony.Sms.getDefaultSmsPackage(this)?.let(reserved::add)
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(launcher,0).map { it.activityInfo.applicationInfo }
        .distinctBy { it.packageName }.filter {
            eligible(it.packageName,reserved,it.flags and ApplicationInfo.FLAG_SYSTEM != 0,it.category)
        }.sortedBy { it.loadLabel(pm).toString().lowercase() }
}

class Guard : AccessibilityService() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var active: Session? = null
    private var options: Preferences? = null
    private var selected = emptySet<String>()
    private var last = -5000L
    private var profileApps: List<String>? = null

    override fun onServiceConnected() {
        scope.launch {
            combine(Journal.db(this@Guard).records().active(),prefs.data) { a,p -> a?.session to p }
                .collectLatest { (s,p) ->
                    active = s
                    options = p
                    val names = if (s?.restrict(tick()) == true) p.list("block" + s.profile) else emptyList()
                    if (names == profileApps) return@collectLatest
                    selected = if (s == null || names.isEmpty()) emptySet() else withContext(Dispatchers.IO) {
                        safeApps().map { it.packageName }.intersect(names.toSet())
                    }
                    serviceInfo?.let { info ->
                        info.packageNames = selected.ifEmpty { setOf(packageName) }.toTypedArray()
                        serviceInfo = info
                    }
                    profileApps = names
                }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val s = active ?: return
        val now = tick()
        if (!s.restrict(now) || now - last < 1200 || s.boot != boot()) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in selected || getSystemService(AudioManager::class.java)?.mode != AudioManager.MODE_NORMAL) return
        val reels = (pkg == IG || pkg == FB) && options?.yes("reels$pkg") == true
        if (reels) {
            // Never read event text, descriptions or the view tree.
            val id = event.source?.viewIdResourceName?.substringAfterLast('/') ?: ""
            val screen = event.className?.toString().orEmpty()
            if (!Regex("(?i)(reels_tab|clips_tab|tab_clips|reels_viewer|clips_viewer|reels_pivot)").containsMatchIn(id)
                && !Regex("(?i)(reelsviewer|clipsviewer|reelsactivity)").containsMatchIn(screen)) return
        } else if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (pkg == getSystemService(TelecomManager::class.java)?.defaultDialerPackage) return
        last = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        runCatching {
            startActivity(Intent(this,MainActivity::class.java).setAction("guard")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            command(this,"attempt")
        }
    }
    override fun onInterrupt() {}
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
