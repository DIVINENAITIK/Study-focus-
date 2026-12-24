package com.divine.focus

import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    private val focus = Session(42,1,"Physics",60000,5000,"Pomodoro","Study",1000,rounds=2)
    @Test fun monotonicCountdown() {
        assertEquals(17777L,focus.left(43223))
        assertFalse(focus.done(60999))
        assertTrue(focus.done(61000))
        assertEquals(0L,focus.left(Long.MAX_VALUE))
    }
    @Test fun pauseAndResume() {
        val paused = focus.change(21000,Pause.USER)
        assertEquals(40000L,paused.left(987654))
        assertEquals(39000L,paused.change(1000000,Pause.NONE).left(1001000))
    }
    @Test fun callDoesNotOverrideUserPause() {
        val p = focus.change(2000,Pause.USER)
        assertEquals(p,p.phone(3000,true).phone(6000,false))
        assertEquals(Pause.USER,focus.phone(3000,true).change(4000,Pause.USER).phone(6000,false).pause)
    }
    @Test fun ringingThenActivePausesOnce() {
        val p = focus.phone(2000,true).phone(3000,true)
        assertEquals(1000L,p.elapsed(92000))
        assertEquals(3000L,p.phone(92000,false).elapsed(94000))
    }
    @Test fun pomodoroFinishesAndReleasesBlock() {
        assertTrue(focus.restrict(2000))
        assertFalse(focus.restrict(61000))
        val rest = focus.next(61000)!!
        assertFalse(rest.restrict(62000))
        val second = rest.next(66000)!!
        assertEquals(2,second.round)
        assertNull(second.next(126000)!!.next(131000))
    }
    @Test fun restrictionsRespectPauseAndOptOut() {
        assertFalse(focus.copy(profile="Off").restrict(2000))
        assertFalse(focus.change(2000,Pause.USER).restrict(2100))
        assertFalse(focus.phone(2000,true).restrict(2100))
    }
    @Test fun delayedWakePreservesBoundaries() {
        val rest = focus.next(focus.deadline())!!
        assertEquals(2000L,rest.left(64000))
        val next = rest.next(rest.deadline())!!
        assertEquals(56000L,next.left(70000))
        assertEquals(62000L,focus.change(2000,Pause.USER).change(3000,Pause.NONE).deadline())
    }
    @Test fun stopwatchDoesNotExpire() {
        val watch = focus.copy(length=0)
        assertFalse(watch.done(86401000))
        assertEquals(86400000L,watch.elapsed(86401000))
    }
    @Test fun weeklyRollover() {
        val now = ZonedDateTime.parse("2026-01-05T17:00:00+05:30")
        assertEquals(now.plusWeeks(1),nextSlot(now,"17:00","1"))
        assertEquals(now.plusDays(1).minusMinutes(5),nextSlot(now,"17:00","234").minusMinutes(5))
    }
    @Test fun leadAcrossMidnight() {
        val now = ZonedDateTime.parse("2026-01-05T23:50:00+05:30")
        assertEquals(now.plusMinutes(8),nextSlot(now,"00:03","2").minusMinutes(5))
    }
    @Test fun emergencyAndSystemExclusions() {
        val reserved = setOf("vendor.home","vendor.call","com.divine.focus")
        for (name in reserved + listOf("com.android.settings","com.android.systemui",
            "com.google.android.dialer","com.vendor.emergency","com.android.packageinstaller",
            "com.google.android.permissioncontroller","com.whatsapp"))
            assertFalse(eligible(name,reserved,false,0))
        assertFalse(eligible("vendor.os",reserved,true,-1))
        assertTrue(eligible("com.android.chrome",reserved,true,-1))
        assertTrue(eligible("com.instagram.android",reserved,false,4))
    }
}
