package com.divine.focus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.*
import java.time.*

import android.Manifest
import android.content.*
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap

@Composable fun Welcome(begin: ()->Unit) {
    Title("Make room for focus.")
    Small("Made by Naitik Singh")
    Panel("Your study space") {
        Small("No account required. Sessions, schedules and preferences stay on your device. Android runs a foreground service during sessions and restores reminders after reboot.")
        Small("Notifications show the running timer and reminders. Exact alarms improve timing with the screen off. Both can be declined.")
        Small("Phone state pauses for mobile calls. No numbers are saved. Optional Do Not Disturb uses a separate rule allowing calls.")
        Small("App blocking needs Accessibility. It checks app names and Reels identifiers locally. No messages or screenshots are recorded. Turn it off in Android Settings anytime.")
        Small("Only video search and playback need internet. YouTube receives requests when used. Voice reminders use your installed speech engine.")
    }
    Primary("Continue offline") { begin() }
    Small("Enable any optional permissions later in Settings.")
}

fun Context.settings(action: String,data: Uri? = null) {
    runCatching { startActivity(Intent(action,data)) }.onFailure {
        Toast.makeText(this,"Open Android Settings manually.",Toast.LENGTH_SHORT).show()
    }
}

@Composable fun SettingsPage(m: StudyModel,p: Preferences,go: (Int)->Unit) {
    val c = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        m.put("calls",granted.toString())
    }
    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        Toast.makeText(c,if (it) "Notifications enabled" else "Use system settings to enable reminders",Toast.LENGTH_SHORT).show()
    }
    Title("Settings")
    Panel("Study preferences") {
        listOf("subjects" to "Subjects, comma separated","goal" to "Daily goal in minutes",
            "Boards" to "Boards · YYYY-MM-DD","MHT CET" to "MHT CET · YYYY-MM-DD",
            "api" to "Optional YouTube Data API key").forEach { (key,label) ->
            var input by rememberSaveable { mutableStateOf(p.value(key,when (key) {
                "subjects" -> p.subjects().joinToString(", ")
                "goal" -> "180"
                else -> ""
            })) }
            Field(label,input,key == "api") { input = it }
            val good = when (key) {
                "subjects" -> input.any(Char::isLetterOrDigit)
                "goal" -> input.toIntOrNull() in 1..1440
                "api" -> true
                else -> input.isBlank() || runCatching { LocalDate.parse(input) }.isSuccess
            }
            if (!good) Small("Check the format above.")
            else if (input != p.value(key) && input != "") TextButton({ m.put(key,input.trim()) }) { Text("Save $key") }
            else if (input.isEmpty() && p.value(key).isNotBlank()) TextButton({ m.put(key,"") }) { Text("Clear $key") }
        }
        Small("Use a restricted API key. It stays in local app storage. Manual approval works without one.")
        Toggle("Light theme",p.yes("light")) { m.put("light",it.toString()) }
    }
    Panel("Focus protection") {
        Primary("Choose blocked apps") { go(7) }
        Toggle("Confirm early exit",p.yes("strict")) { m.put("strict",it.toString()) }
        Toggle("Pause for phone calls",p.yes("calls")) {
            if (it && !c.allowed(Manifest.permission.READ_PHONE_STATE)) ask.launch(Manifest.permission.READ_PHONE_STATE)
            else m.put("calls",it.toString())
        }
        if (Build.VERSION.SDK_INT >= 31) {
            Toggle("Pause for VoIP • experimental",p.yes("voip")) { m.put("voip",it.toString()) }
            Small("Communication audio mode may also include voice chats.")
        }
        Toggle("Do Not Disturb • allow calls",p.yes("dnd")) {
            if (it && !c.alerts().isNotificationPolicyAccessGranted)
                c.settings(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            else m.put("dnd",it.toString())
        }
        Small("After granting DND access, switch it on here. Your own existing modes may still silence calls. Changes apply next session.")
    }
    Panel("Reminders") {
        Primary("Enable notifications") {
            if (Build.VERSION.SDK_INT >= 33 && !c.allowed(Manifest.permission.POST_NOTIFICATIONS))
                notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,c.packageName))
        }
        if (Build.VERSION.SDK_INT >= 31) TextButton({
            c.settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+c.packageName))
        }) { Text("Exact alarms & reminders") }
        Small("Without exact alarms, Android can delay alerts. Voice language")
        Choices(listOf("Off","English","Hindi"),p.value("voice","Off")) { m.put("voice",it) }
        Small("OxygenOS • If reminders arrive late, check App info → Battery usage → Allow background activity. Keep notifications enabled.")
    }
    Small("DIVINE FOCUS  1.0.0   •   Made by Naitik Singh")
}

@Composable fun BlockList(m: StudyModel,p: Preferences,back: ()->Unit) {
    val c = LocalContext.current
    val pm = c.packageManager
    var profile by rememberSaveable { mutableStateOf("Study") }
    val key = "block$profile"
    val chosen = p.list(key)
    val apps by produceState<List<android.content.pm.ApplicationInfo>?>(null) {
        value = withContext(Dispatchers.IO) { c.safeApps() }
    }
    TextButton(back) { Text("← Settings") }
    Title("Focus shield")
    Panel("Accessibility access") {
        Small("While studying, DIVINE FOCUS detects selected apps and returns you to focus. Android grants screen access for Reels view IDs. No messages, screenshots or usage history are collected or shared. Disable anytime in Accessibility.")
        Primary("Open Accessibility settings") { c.settings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
        Small("For Instagram and Facebook, Reels IDs may change or be unavailable. Turn Reels only off to block the entire selected app. This choice applies to both profiles.")
        listOf(IG to "Instagram",FB to "Facebook").forEach { (pkg,label) ->
            Toggle("$label • Reels only",p.yes("reels$pkg")) { m.put("reels$pkg",it.toString()) }
        }
    }
    Choices(profiles.take(2),profile) { profile = it }
    var query by remember { mutableStateOf("") }
    Field("Find an app",query) { query = it }
    Small("${chosen.size} selected • System and calling apps are protected.")
    if (apps == null) CircularProgressIndicator()
    apps?.forEach { app ->
        val name = remember(app) { app.loadLabel(pm).toString() }
        if (name.contains(query,true)) Row(verticalAlignment=Alignment.CenterVertically) {
            Image(remember(app) { app.loadIcon(pm).toBitmap(88,88).asImageBitmap() },null,Modifier.size(38.dp))
            Spacer(Modifier.width(12.dp))
            val pkg = app.packageName
            Toggle(name,pkg in chosen) { m.put(key,(if (it) chosen+pkg else chosen-pkg).joinToString(",")) }
        }
    }
}
