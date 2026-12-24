@file:Suppress("DEPRECATION")
package com.divine.focus

import android.app.*
import android.content.*
import android.os.*
import android.speech.tts.TextToSpeech
import java.time.ZonedDateTime
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

fun reminderIntent(c: Context, p: Plan, action: String): PendingIntent =
    PendingIntent.getBroadcast(c,p.id,Intent(c,Reminder::class.java).setAction(action)
        .putExtra("id",p.id),FLAGS)

fun schedule(c: Context, plan: Plan) {
    for (action in listOf("lead","due","later")) c.alarms().cancel(reminderIntent(c,plan,action))
    c.alerts().cancel(plan.id)
    if (!plan.enabled) return
    val now = ZonedDateTime.now()
    val next = nextSlot(now,plan.time,plan.days)
    val lead = next.minusMinutes(plan.lead.toLong())
    if (plan.lead > 0 && lead > now)
        c.alarms().at(AlarmManager.RTC_WAKEUP,lead.toInstant().toEpochMilli(),reminderIntent(c,plan,"lead"))
    c.alarms().at(AlarmManager.RTC_WAKEUP,next.toInstant().toEpochMilli(),reminderIntent(c,plan,"due"))
}

class Reminder : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val c = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = Journal.db(c).records()
                val plans = dao.plans().first()
                val id = intent.getIntExtra("id",0)
                if (id == 0) {
                    if (intent.action == Intent.ACTION_BOOT_COMPLETED && dao.active().first()?.session?.boot != c.boot()) {
                        dao.clear()
                        c.quiet(false)
                    }
                    plans.forEach { schedule(c,it) }
                    return@launch
                }
                val plan = plans.firstOrNull { it.id == id && it.enabled } ?: return@launch
                when (intent.action) {
                    "5","10" -> {
                        c.alerts().cancel(id)
                        c.alarms().at(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            tick()+intent.action!!.toInt()*60000L,reminderIntent(c,plan,"later"))
                        return@launch
                    }
                    "due" -> schedule(c,plan)
                }
                val p = c.prefs.data.first()
                val early = intent.action == "lead"
                val title = if (early) "In ${plan.lead} minutes" else "Time to study"
                val start = PendingIntent.getForegroundService(c,id,Intent(c,ClockService::class.java)
                    .setAction("scheduled").putExtra("id",id),FLAGS)
                val edit = openApp(c,"edit",plan)
                val n = c.note(title,"${plan.subject} • ${plan.minutes} min • Tap to reschedule")
                    .setContentIntent(edit)
                    .addAction(0,"Start now",start)
                    .addAction(0,"+5 min",reminderIntent(c,plan,"5"))
                    .addAction(0,"+10 min",reminderIntent(c,plan,"10"))
                    .addAction(0,"Reschedule",edit)
                c.post(id,n)
                val voice = p.value("voice","Off")
                if (!early && voice != "Off") withContext(Dispatchers.Main) {
                    val ready = CompletableDeferred<Int>()
                    val engine = TextToSpeech(c) { ready.complete(it) }
                    try {
                        if (withTimeoutOrNull(1800) { ready.await() } == TextToSpeech.SUCCESS) {
                            val hindi = voice == "Hindi"
                            if (engine.setLanguage(if (hindi) Locale.forLanguageTag("hi-IN") else Locale.ENGLISH) >= 0) {
                                engine.speak(if (hindi) "नैतिक, पढ़ाई का समय हो गया है। अपना स्टडी सेशन शुरू करो।"
                                    else "Naitik, it's time to study. Start your focus session.",
                                    TextToSpeech.QUEUE_FLUSH,null,"reminder")
                                delay(6000)
                            }
                        }
                    } finally { engine.shutdown() }
                }
            } finally { pending.finish() }
        }
    }
}
