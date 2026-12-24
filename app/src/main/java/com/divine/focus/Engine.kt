package com.divine.focus

import java.time.ZonedDateTime
import java.time.LocalTime

enum class Pause { NONE, USER, CALL }

data class Session(
    val id: Long,
    val boot: Int,
    val subject: String,
    val length: Long,
    val rest: Long,
    val mode: String,
    val profile: String,
    val anchor: Long,
    val bank: Long = 0,
    val pause: Pause = Pause.NONE,
    val onBreak: Boolean = false,
    val attempts: Int = 0,
    val round: Int = 1,
    val rounds: Int = 1,
    val strict: Boolean = false,
    val dnd: Boolean = false,
    val calls: Boolean = false,
    val voip: Boolean = false
) : java.io.Serializable {
    val running get() = pause == Pause.NONE
    val limit get() = if (onBreak) rest else length
    fun elapsed(now: Long) = bank + if (running) (now - anchor).coerceAtLeast(0) else 0
    fun left(now: Long) = (limit - elapsed(now)).coerceAtLeast(0)
    fun done(now: Long) = limit > 0 && left(now) == 0L
    fun restrict(now: Long) = running && !onBreak && !done(now) && profile != "Off"
    fun change(now: Long, reason: Pause) = copy(bank = elapsed(now), anchor = now, pause = reason)
    fun phone(now: Long, busy: Boolean) = when {
        busy && running -> change(now, Pause.CALL)
        !busy && pause == Pause.CALL -> change(now, Pause.NONE)
        else -> this
    }
    // A delayed wakeup must not extend the following break or focus round.
    fun deadline() = anchor + (limit - bank).coerceAtLeast(0)
    fun next(now: Long): Session? {
        val fresh = copy(anchor = now, bank = 0, attempts = 0, pause = Pause.NONE)
        return when {
            !onBreak && rest > 0 -> fresh.copy(onBreak = true)
            round < rounds -> fresh.copy(round = round + 1, onBreak = false)
            else -> null
        }
    }
}

fun nextSlot(now: ZonedDateTime, time: String, days: String): ZonedDateTime {
    val start = LocalTime.parse(time)
    return (0L..7L).map { now.toLocalDate().plusDays(it).atTime(start).atZone(now.zone) }
        .first { it.dayOfWeek.value.toString() in days && it > now }
}

fun eligible(pkg: String, protected: Set<String>, system: Boolean, category: Int): Boolean {
    if (pkg in protected || (pkg.startsWith("com.android.") && pkg != "com.android.chrome") || pkg.startsWith("android.")) return false
    if (listOf("permissioncontroller","installer","settings","emergency","incall","dialer",
            "telecom","systemui","launcher","securitycenter","contacts","phone","whatsapp",
            "messaging","messages","voip","safetycenter").any { pkg.contains(it,true) }) return false
    return !system || category in 0..4 || pkg in setOf("com.google.android.youtube",
        "com.instagram.android","com.facebook.katana","com.android.chrome","com.google.android.apps.chrome")
}


fun displayTime(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s/3600,s/60%60,s%60)
    else "%02d:%02d".format(s/60,s%60)
}
