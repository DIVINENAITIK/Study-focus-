@file:Suppress("DEPRECATION")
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

import android.content.Intent
import kotlinx.coroutines.flow.first
import androidx.lifecycle.lifecycleScope
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

class MainActivity : ComponentActivity() {
    private val model by viewModels<StudyModel>()
    private var route by mutableIntStateOf(0)
    private var editing by mutableIntStateOf(0)
    private fun navigate(i: Intent) {
        route = when (i.action) {
            "guard" -> 5
            "focus" -> 1
            "edit" -> { editing = (i.getSerializableExtra("plan") as? Plan)?.id ?: 0; 2 }
            else -> 0
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); navigate(intent) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        navigate(intent)
        setContent {
            val p = model.preferences.collectAsState().value ?: return@setContent
            val s by model.active.collectAsState()
            val colors = if (p.yes("light")) lightColorScheme(primary=Color(0xFF6033AE),
                surfaceContainer=Color(0xFFF1EBFB)) else darkColorScheme(
                background=Color.Black,surface=Color(0xFF100E14),surfaceContainer=Color(0xFF18151F),
                primary=Color(0xFFC3A1FF),onPrimary=Color(0xFF280054),secondaryContainer=Color(0xFF462572))
            MaterialTheme(colorScheme=colors) {
                val tabs = listOf("Home","Focus","Schedule","Statistics","Settings")
                val onboard = !p.yes("ready")
                BackHandler(!onboard && route != 0) { route = if (route == 5) 1 else 0 }
                Scaffold(bottomBar={
                    if (!onboard && route < 5) NavigationBar {
                        tabs.forEachIndexed { i,label ->
                            NavigationBarItem(route == i,{ editing = 0; route = i },
                                icon={ Icon(painterResource(listOf(R.drawable.home,R.drawable.timer,
                                    R.drawable.schedule,R.drawable.stats,R.drawable.settings)[i]),null) },
                                label={ Text(label,fontSize=10.sp,maxLines=1) })
                        }
                    }
                }) { space ->
                    Crossfade(if (onboard) 8 else route,Modifier.padding(space),label="tab") { page ->
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(horizontal=20.dp,vertical=18.dp),
                            verticalArrangement=Arrangement.spacedBy(16.dp)) {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Image(painterResource(R.drawable.mark),null,Modifier.size(36.dp))
                                Text("  DIVINE FOCUS",letterSpacing=3.sp,fontSize=13.sp,
                                    color=colors.primary,fontWeight=FontWeight.Bold)
                            }
                            when (page) {
                                0,3 -> Dashboard(model,p,page == 3,s) { route = it }
                                1,5 -> TimerPage(model,p,s,page == 5) { route = it }
                                2 -> Planner(model,p,editing) { editing = it }
                                4 -> SettingsPage(model,p) { route = it }
                                6 -> Library(model,p) { route = 0 }
                                7 -> BlockList(model,p) { route = 4 }
                                8 -> Welcome { model.put("ready","true") }
                            }
                            Spacer(Modifier.height(22.dp))
                        }
                    }
                }
            }
        }
    }
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            val active = Journal.db(applicationContext).records().active().first()
            if (!isFinishing && !isDestroyed) {
                if (active != null) command(this@MainActivity,"restore")
                else if (alerts().isNotificationPolicyAccessGranted) quiet(false)
            }
        }
    }
}

@Composable fun Title(text: String) = Text(text,fontSize=30.sp,lineHeight=36.sp,
    letterSpacing=(-1).sp,fontWeight=FontWeight.SemiBold)
@Composable fun Small(text: String) = Text(text,color=MaterialTheme.colorScheme.onSurfaceVariant,
    fontSize=14.sp,lineHeight=21.sp)
@Composable fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(24.dp),
        color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(title,fontWeight=FontWeight.SemiBold,fontSize=18.sp)
            content()
        }
    }
}
@Composable fun Primary(label: String, enabled: Boolean = true, action: () -> Unit) {
    val feedback = LocalHapticFeedback.current
    Button({ feedback.performHapticFeedback(HapticFeedbackType.LongPress); action() },
        Modifier.fillMaxWidth().heightIn(min=52.dp),enabled=enabled) { Text(label) }
}
@Composable fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f))
        Switch(checked,change)
    }
}
@Composable fun Field(label: String, text: String, secret: Boolean = false, update: (String) -> Unit) {
    OutlinedTextField(text,update,Modifier.fillMaxWidth(),label={ Text(label) },singleLine=true,
        shape=RoundedCornerShape(14.dp),visualTransformation=if (secret) PasswordVisualTransformation() else VisualTransformation.None)
}
@Composable fun Choices(values: List<String>, selected: String, choose: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        values.forEach { v -> FilterChip(v == selected,{ choose(v) },{ Text(v) }) }
    }
}
val profiles = listOf("Study","Deep","Off")
fun Preferences.subjects() = list("subjects","Physics,Maths,Chemistry").ifEmpty { listOf("Study") }

@Composable fun TimerPage(m: StudyModel,p: Preferences,s: Session?,guard: Boolean,go: (Int) -> Unit) {
    val c = LocalContext.current
    var subject by rememberSaveable { mutableStateOf(p.subjects().first()) }
    var mode by rememberSaveable { mutableStateOf("Pomodoro") }
    var minutes by rememberSaveable { mutableStateOf(p.value("minutes","25")) }
    var rest by rememberSaveable { mutableStateOf(p.value("break","5")) }
    var rounds by rememberSaveable { mutableStateOf("4") }
    var profile by rememberSaveable { mutableStateOf("Study") }
    var confirm by remember { mutableStateOf(false) }
    val now by produceState(tick(),s) {
        while (s?.running == true) { value = tick(); delay(500) }
        value = tick()
    }
    val study = minutes.toIntOrNull() ?: 0
    val pause = rest.toIntOrNull() ?: -1
    val count = rounds.toIntOrNull() ?: 0
    val time = if (s == null) (if (mode == "Stopwatch") 0L else study*60000L)
        else if (s.limit == 0L) s.elapsed(now) else s.left(now)+999
    Title(when { guard -> "Stay with your goal"; s == null -> "Focus timer"
        s.onBreak -> "Take a breather"; else -> s.subject })
    if (guard) Small("One small step at a time. Your study space is waiting.")
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center) {
        val progress = if (s == null) 1f else if (s.limit == 0L) (time%3600000)/3600000f
            else s.left(now).toFloat()/s.limit
        CircularProgressIndicator(progress={ progress.coerceIn(0f,1f) },
            modifier=Modifier.size(244.dp),strokeWidth=10.dp,strokeCap=StrokeCap.Round,
            trackColor=MaterialTheme.colorScheme.surfaceContainer)
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Small(if (guard) s?.subject.orEmpty() else s?.mode ?: mode)
            Text(displayTime(time),fontWeight=FontWeight.Medium,fontSize=if (time>=3600000) 34.sp else 50.sp)
            Small(when { s == null -> subject; s.pause == Pause.CALL -> "Call in progress"
                !s.running -> "Paused"; s.onBreak -> "Break"; else -> "Round ${s.round} / ${s.rounds}" })
        }
    }
    if (guard) { Primary("Return to study") { go(1) }; return }
    if (s == null) {
        Panel("Session") {
            Choices(listOf("Timer","Pomodoro","Stopwatch"),mode) { mode = it }
            Choices(p.subjects(),subject) { subject = it }
            if (mode != "Stopwatch") {
                Field("Study minutes · 1–720",minutes) { minutes = it.filter(Char::isDigit).take(3) }
                Field("Break minutes · 0–120",rest) { rest = it.filter(Char::isDigit).take(3) }
                if (mode == "Pomodoro") Field("Rounds · 1–12",rounds) { rounds = it.filter(Char::isDigit).take(2) }
            }
            Small("Blocking profile • Configure in Settings")
            Choices(profiles,profile) { profile = it }
            if (profile != "Off") Small("${p.list("block$profile").size} selected • Accessibility must be enabled")
        }
        Primary("Start focus",mode == "Stopwatch" || (study in 1..720 && pause in 0..120 &&
                (mode != "Pomodoro" || count in 1..12))) {
            if (mode != "Stopwatch") { m.put("minutes",minutes); m.put("break",rest) }
            m.start(subject,study,pause,mode,profile,count)
        }
    } else {
        Primary(if (s.running) "Pause" else if (s.pause == Pause.CALL) "Keep paused after call" else "Resume") {
            command(c,if (s.pause == Pause.USER) "resume" else "pause")
        }
        OutlinedButton({ if (s.strict) confirm = true else command(c,"stop") },Modifier.fillMaxWidth()) {
            Text("End session")
        }
        if (confirm) AlertDialog(onDismissRequest={ confirm=false },title={ Text("End this session early?") },
            text={ Text("Your progress will be saved and focus restrictions will stop.") },
            confirmButton={ TextButton({ confirm=false; command(c,"stop") }) { Text("Yes, end session") } },
            dismissButton={ TextButton({ confirm=false }) { Text("Keep studying") } })
    }
    TextButton({ go(6) }) { Text("Open study videos →") }
}
