@file:Suppress("DEPRECATION")
package com.divine.focus

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.service.notification.Condition
import android.service.notification.ZenPolicy
import android.telephony.*
import androidx.room.withTransaction
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
fun Context.allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
fun Context.alerts() = getSystemService(NotificationManager::class.java)!!
fun Context.alarms() = getSystemService(AlarmManager::class.java)!!
fun AlarmManager.precise() = Build.VERSION.SDK_INT < 31 || canScheduleExactAlarms()

@SuppressLint("ScheduleExactAlarm")
fun AlarmManager.at(type: Int, whenMs: Long, action: PendingIntent) {
    if (precise()) try {
        setExactAndAllowWhileIdle(type,whenMs,action)
        return
    } catch (_: SecurityException) { /* permission revoked */ }
    setAndAllowWhileIdle(type,whenMs,action)
}

fun openApp(c: Context, action: String, plan: Plan? = null): PendingIntent =
    PendingIntent.getActivity(c,plan?.id ?: 0,Intent(c,MainActivity::class.java)
        .setAction(action).putExtra("plan",plan),FLAGS)

fun Context.note(title: String, body: String, live: Boolean = false): Notification.Builder {
    val channel = if (live) "clock" else "study"
    alerts().createNotificationChannel(NotificationChannel(channel,
        if (live) "Focus timer" else "Study reminders",
        if (live) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH))
    return Notification.Builder(this,channel).setSmallIcon(R.drawable.status)
        .setContentTitle(title).setContentText(body).setContentIntent(openApp(this,"focus"))
        .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(!live)
}

@SuppressLint("MissingPermission")
fun Context.post(id: Int, n: Notification.Builder) {
    if (alerts().areNotificationsEnabled()) runCatching { alerts().notify(id,n.build()) }
}

fun command(c: Context, action: String, session: Session? = null) {
    c.startForegroundService(Intent(c,ClockService::class.java).setAction(action).putExtra("session",session))
}

// A separate rule leaves existing user modes and policy untouched.
fun Context.quiet(enable: Boolean): Boolean = runCatching {
    val manager = alerts()
    if (!manager.isNotificationPolicyAccessGranted) return false
    val uri = Uri.parse("condition://$packageName/study")
    val rule = manager.automaticZenRules.entries.firstOrNull { it.value.conditionId == uri }
    if (!enable) {
        if (rule != null) manager.removeAutomaticZenRule(rule.key)
        return true
    }
    val policy = ZenPolicy.Builder().allowCalls(ZenPolicy.PEOPLE_TYPE_ANYONE)
        .allowRepeatCallers(true).allowAlarms(true).allowMessages(ZenPolicy.PEOPLE_TYPE_NONE)
        .allowReminders(false).allowEvents(false).build()
    val id = rule?.key ?: manager.addAutomaticZenRule(AutomaticZenRule(
        "DIVINE FOCUS", null, ComponentName(this, MainActivity::class.java),uri,
        policy,NotificationManager.INTERRUPTION_FILTER_PRIORITY,true))
    manager.setAutomaticZenRuleState(id,Condition(uri,"Study session",Condition.STATE_TRUE))
    true
}.getOrDefault(false)

class ClockService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutex = Mutex()
    private val db by lazy { Journal.db(this) }
    private val dao by lazy { db.records() }
    private var wake: Job? = null
    private var listening = false
    private var cellular = false
    private var internetCall = false
    private val phone by lazy { getSystemService(TelephonyManager::class.java) }
    private val audio by lazy { getSystemService(AudioManager::class.java)!! }
    private val listener by lazy { object : PhoneStateListener() {
        override fun onCallStateChanged(state: Int, number: String?) {
            cellular = state != TelephonyManager.CALL_STATE_IDLE
            dispatch("phone")
        }
    } }
    private var audioListener: Any? = null
    private fun monitor(s: Session?) {
        if (s?.calls == true && !listening && allowed(Manifest.permission.READ_PHONE_STATE)) {
            runCatching {
                phone?.listen(listener,PhoneStateListener.LISTEN_CALL_STATE)
                listening = true
            }
        }
        if (Build.VERSION.SDK_INT >= 31 && s?.voip == true && audioListener == null) {
            val cb = AudioManager.OnModeChangedListener {
                internetCall = it == AudioManager.MODE_IN_COMMUNICATION
                dispatch("phone")
            }
            runCatching {
                audio.addOnModeChangedListener(mainExecutor,cb)
                audioListener = cb
                cb.onModeChanged(audio.mode)
            }
        }
    }

    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(11,note("DIVINE FOCUS","Restoring timer…",true).build())
        if (intent?.action == "scheduled") scope.launch {
            val id = intent.getIntExtra("id",0)
            alerts().cancel(id)
            val plan = dao.plans().first().find { it.id == id && it.enabled }
            if (plan != null) alarms().cancel(reminderIntent(this@ClockService,plan,"later"))
            val p = prefs.data.first()
            dispatch("start",plan?.let {
                Session(System.currentTimeMillis(),boot(),it.subject,it.minutes*60000L,it.rest*60000L,
                    "Study",it.profile,tick(),strict=p.yes("strict"),dnd=p.yes("dnd"),
                    calls=p.yes("calls"),voip=p.yes("voip"))
            })
        } else dispatch(intent?.action ?: "restore",intent?.getSerializableExtra("session") as? Session)
        return START_STICKY
    }

    private fun alarm() = PendingIntent.getForegroundService(this,0,
        Intent(this,ClockService::class.java).setAction("expire"),FLAGS)

    private fun dispatch(action: String, input: Session? = null) {
        scope.launch { mutex.withLock {
            var s = dao.active().first()?.session
            val now = tick()
            if (s?.boot != boot()) s = null
            if (s == null && action == "start") s = input
            monitor(s)
            val old = s
            var message: String? = null
            db.withTransaction {
                while (s?.done(now) == true) {
                    val finished = requireNotNull(s)
                    val boundary = finished.deadline()
                    if (!finished.onBreak) dao.log(Entry(finished.id + finished.round,finished.subject,
                        System.currentTimeMillis() - (now - boundary),finished.limit,true,finished.attempts))
                    message = if (finished.onBreak) "Break complete" else "Study complete"
                    s = finished.next(boundary)
                }
                val phase = s
                if (phase != null) {
                    if (action == "stop") {
                        if (!phase.onBreak && phase.elapsed(now) > 0) dao.log(Entry(phase.id + phase.round,
                            phase.subject,System.currentTimeMillis(),phase.elapsed(now),
                            phase.limit == 0L,phase.attempts))
                        s = null
                    } else s = when (action) {
                        "pause" -> phase.change(now,Pause.USER)
                        "resume" -> phase.change(now,if (cellular || internetCall) Pause.CALL else Pause.NONE)
                        "phone" -> phase.phone(now,cellular || internetCall)
                        "attempt" -> phase.copy(attempts = phase.attempts + 1)
                        else -> phase
                    }
                }
                s?.let { dao.set(Active(session = it)) } ?: dao.clear()
            }
            wake?.cancel()
            alarms().cancel(alarm())
            val current = s
            if (old?.dnd == true || current?.dnd == true || current == null) {
                val enable = current?.dnd == true && current.running && !current.onBreak
                if (!quiet(enable) && enable) post(16,note("DND unavailable","Check notification policy access."))
            }
            message?.let { post(12,note(it,old?.subject.orEmpty())) }
            if (current == null) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else {
                val remaining = current.left(tick())
                if (current.running && current.limit > 0) {
                    alarms().at(AlarmManager.ELAPSED_REALTIME_WAKEUP,current.deadline(),alarm())
                    wake = scope.launch { delay(remaining); dispatch("expire") }
                }
                show(current)
            }
        } }
    }

    private fun show(s: Session) {
        val countdown = s.limit > 0
        val offset = if (countdown) s.left(tick()) else -s.elapsed(tick())
        val state = when {
            s.pause == Pause.CALL -> "Paused for call"
            !s.running -> "Paused"
            s.onBreak -> "Break"
            else -> s.mode
        }
        val n = note(s.subject,state,true).setOngoing(true).setOnlyAlertOnce(true)
        if (s.running) n.setUsesChronometer(true).setChronometerCountDown(countdown)
            .setWhen(System.currentTimeMillis()+offset)
        else n.setContentText("$state • " + displayTime(kotlin.math.abs(offset)))
        val control = if (s.running) "pause" else "resume"
        n.addAction(0,control.replaceFirstChar { it.uppercase() }, PendingIntent.getForegroundService(
            this,2,Intent(this,ClockService::class.java).setAction(control),FLAGS))
        n.addAction(0,"Open timer",openApp(this,"focus"))
        startForeground(11,n.build())
    }

    override fun onDestroy() {
        if (listening) runCatching { phone?.listen(listener,PhoneStateListener.LISTEN_NONE) }
        if (Build.VERSION.SDK_INT >= 31) audioListener?.let {
            audio.removeOnModeChangedListener(it as AudioManager.OnModeChangedListener)
        }
        scope.cancel()
        super.onDestroy()
    }
}
