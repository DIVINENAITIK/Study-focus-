package com.divine.focus

import android.app.*
import android.Manifest
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35])
class AndroidTest {
    private val c: Application get() = RuntimeEnvironment.getApplication()
    @Test fun databaseReopensAndRestoresTimer() = runBlocking {
        fun open() = Room.databaseBuilder(c,Journal::class.java,"test.db").build()
        val running = Session(18,1,"Algebra",120000,0,"Timer","Study",4000)
        val plan = Plan(5000,"Biology","06:00","12",30,5,"Study",5)
        val entry = Entry(23,"Maths",60000,50000,true,2)
        val first = open()
        first.records().set(Active(session=running))
        first.records().save(plan)
        first.records().log(entry)
        first.close()
        val second = open()
        val saved = second.records().active().first()!!.session
        assertEquals(90000L,saved.left(34000))
        assertEquals(plan,second.records().plans().first().single())
        assertEquals(entry,second.records().history().first().single())
        second.records().clear()
        assertNull(second.records().active().first())
        second.close()
    }
    @Test fun deniedPermissionsAreSafe() {
        Shadows.shadowOf(c).denyPermissions(Manifest.permission.READ_PHONE_STATE)
        assertFalse(c.allowed(Manifest.permission.READ_PHONE_STATE))
        Shadows.shadowOf(c.alerts()).setNotificationPolicyAccessGranted(false)
        assertFalse(c.quiet(true))
    }
    @Test fun removingFocusRulePreservesPolicy() {
        val manager = c.alerts()
        Shadows.shadowOf(manager).setNotificationPolicyAccessGranted(true)
        val previous = manager.notificationPolicy
        val ids = manager.automaticZenRules.keys.toSet()
        assertTrue(c.quiet(true))
        assertEquals(ids.size+1,manager.automaticZenRules.size)
        assertTrue(c.quiet(false))
        assertEquals(ids,manager.automaticZenRules.keys)
        assertEquals(previous,manager.notificationPolicy)
    }
    @Test fun remindersCanBeCancelled() {
        val plan = Plan(1001,"Maths","10:00","1234567",30,5,"Study",5)
        val alarms = Shadows.shadowOf(c.alarms())
        schedule(c,plan)
        assertTrue(alarms.scheduledAlarms.isNotEmpty())
        schedule(c,plan.copy(enabled=false))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
    @Test fun validatesLinks() {
        assertEquals("abcdEFGh_12",videoId("https://youtu.be/abcdEFGh_12"))
        assertNull(videoId("https://youtube.com/shorts/abcdEFGh_12"))
        assertNull(videoId("https://example.org/watch?v=abcdEFGh_12"))
    }
    @Test fun foregroundServiceRestoresAndCompletes() {
        val dao = Journal.db(c).records()
        val old = Session(32,c.boot(),"Maths",60000,0,"Timer","Study",tick()-70000)
        runBlocking { dao.set(Active(session=old)) }
        val service = Robolectric.buildService(ClockService::class.java).create()
        service.get().onStartCommand(null,0,1)
        val main = Shadows.shadowOf(android.os.Looper.getMainLooper())
        for (i in 1..200) {
            main.idle()
            if (runBlocking { dao.active().first() == null }) break
            Thread.sleep(10)
        }
        main.idle()
        val history = runBlocking { dao.history().first() }
        assertEquals(60000L,history.single().ms)
        assertTrue(history.single().complete)
        assertNull(runBlocking { dao.active().first() })
        service.destroy()
    }
    @Test fun activityStarts() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertFalse(activity.get().isFinishing)
        activity.pause().stop().destroy()
    }
}
