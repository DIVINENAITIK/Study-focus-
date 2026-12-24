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

import java.time.temporal.ChronoUnit

fun Long.duration() = "${this / 3600000}h ${(this / 60000) % 60}m"

@Composable fun Dashboard(m: StudyModel,p: Preferences,stats: Boolean,s: Session?,go: (Int)->Unit) {
    val entries by m.history.collectAsState()
    val plans by m.plans.collectAsState()
    val now by produceState(ZonedDateTime.now()) {
        while (true) { value = ZonedDateTime.now(); delay(30000) }
    }
    val today = now.toLocalDate()
    val totals = entries.groupBy { Instant.ofEpochMilli(it.end).atZone(now.zone).toLocalDate() }
        .mapValues { it.value.sumOf(Entry::ms) }
    val daily = totals[today] ?: 0L
    val goal = (p.value("goal").toIntOrNull() ?: 180)*60000L
    val weekly = (0L..6L).sumOf { totals[today.minusDays(it)] ?: 0 }
    var cursor = if (daily > 0) today else today.minusDays(1)
    var streak = 0
    while ((totals[cursor] ?: 0) > 0) { streak++; cursor = cursor.minusDays(1) }
    Title(if (stats) "Your progress" else "Today’s focus")
    Panel("Daily goal  ·  ${goal.duration()}") {
        Title(daily.duration())
        LinearProgressIndicator(progress={ (daily.toFloat()/goal).coerceIn(0f,1f) },
            modifier=Modifier.fillMaxWidth().height(8.dp))
        Small("Last 7 days   ${weekly.duration()}    •    $streak day streak")
        if (!stats) Primary(if (s == null) "Start a session" else "Back to ${s.subject}") { go(1) }
    }
    if (!stats) {
        val next = plans.filter { it.enabled }.map { it to nextSlot(now,it.time,it.days) }.minByOrNull { it.second }
        Panel("Up next") {
            Small(next?.let { "${it.first.subject}  •  ${it.second.dayOfWeek}  ${it.first.time}" }
                ?: "Plan a little time for your next subject.")
            TextButton({ go(2) }) { Text("Manage schedule →") }
        }
        Primary("Study videos  ↗") { go(6) }
        Panel("Exam countdown") {
            listOf("Boards","MHT CET").forEach { name ->
                val days = runCatching { ChronoUnit.DAYS.between(today,LocalDate.parse(p.value(name))) }.getOrNull()
                Small("$name    •    " + when {
                    days == null -> "Set date in Settings"
                    days < 0 -> "Date passed"
                    days == 0L -> "Today"
                    else -> "$days days"
                })
            }
        }
    } else {
        var range by rememberSaveable { mutableStateOf("Week") }
        Panel("Study time") {
            Choices(listOf("Week","Month"),range) { range = it }
            val n = if (range == "Week") 7 else 30
            val bars = (n-1 downTo 0).map { totals[today.minusDays(it.toLong())] ?: 0L }
            val peak = bars.max().coerceAtLeast(60000L)
            Small("Last $n days   •   ${bars.sum().duration()}   •   Peak ${peak.duration()}")
            Row(Modifier.fillMaxWidth().height(126.dp),horizontalArrangement=Arrangement.spacedBy(3.dp),
                verticalAlignment=Alignment.Bottom) {
                bars.forEachIndexed { i,v ->
                    Box(Modifier.weight(1f).height((3+120*v.toFloat()/peak).dp)
                        .background(if (i == n-1) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.primary.copy(alpha=.52f),RoundedCornerShape(8.dp)))
                }
            }
            Small("${today.minusDays(n-1L)}                                  Today")
        }
    }
    Panel("All sessions") {
        Small("${entries.count { it.complete }} completed   •   ${entries.sumOf { it.attempts }} distractions")
        if (entries.isEmpty()) Small("Your first study session will appear here.")
        entries.groupBy { it.subject }.forEach { (name,list) ->
            Text("$name    ·    ${list.sumOf { it.ms }.duration()}")
        }
    }
}

@Composable fun Planner(m: StudyModel,p: Preferences,edit: Int,select: (Int)->Unit) {
    val plans by m.plans.collectAsState()
    Title("Schedule")
    val plan = plans.firstOrNull { it.id == edit }
    key(edit,plan) {
        var subject by remember { mutableStateOf(plan?.subject ?: p.subjects().first()) }
        var time by remember { mutableStateOf(plan?.time ?: "17:00") }
        var mins by remember { mutableStateOf(plan?.minutes?.toString() ?: "45") }
        var pause by remember { mutableStateOf(plan?.rest?.toString() ?: "5") }
        var lead by remember { mutableStateOf(plan?.lead?.toString() ?: "5") }
        var profile by remember { mutableStateOf(plan?.profile ?: "Study") }
        var days by remember { mutableStateOf(plan?.days ?: "12345") }
        Panel(if (plan == null) "New routine" else "Reschedule") {
            Choices(p.subjects(),subject) { subject = it }
            Field("Start · 24-hour HH:mm",time) { time = it.take(5) }
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                listOf("M","Tu","W","Th","F","Sa","Su").forEachIndexed { i,name ->
                    val d = (i+1).toString()
                    FilterChip(d in days,{ days = if (d in days) days.replace(d,"") else days+d },{ Text(name) })
                }
            }
            Field("Study minutes · 1–720",mins) { mins = it.filter(Char::isDigit).take(3) }
            Field("Break minutes · 0–120",pause) { pause = it.filter(Char::isDigit).take(3) }
            Field("Remind minutes before · 0–120",lead) { lead = it.filter(Char::isDigit).take(3) }
            Choices(profiles,profile) { profile = it }
            val valid = days.isNotEmpty() && time.length == 5 && runCatching { LocalTime.parse(time) }.isSuccess &&
                mins.toIntOrNull() in 1..720 && pause.toIntOrNull() in 0..120 && lead.toIntOrNull() in 0..120
            Primary(if (plan == null) "Add routine" else "Save routine",valid) {
                m.save(Plan(plan?.id ?: kotlin.random.Random.nextInt(1000,Int.MAX_VALUE),
                    subject,time,days,mins.toInt(),pause.toInt(),profile,lead.toInt(),plan?.enabled ?: true))
                select(0)
            }
            if (plan != null) TextButton({ select(0) }) { Text("Cancel") }
            Small("Reminders only. Tap Start now to begin blocking. Turn on notifications in Settings.")
        }
    }
    plans.forEach { item ->
        Panel("${item.time}   •   ${item.subject}") {
            Toggle("${item.minutes} min   ·   ${item.profile}",item.enabled) { m.save(item.copy(enabled=it)) }
            Small(DayOfWeek.values().filter { it.value.toString() in item.days }
                .joinToString("  ") { it.name.take(3) })
            Row {
                TextButton({ select(item.id) }) { Text("Edit") }
                TextButton({ m.save(item,true); select(0) }) { Text("Delete") }
            }
        }
    }
}
