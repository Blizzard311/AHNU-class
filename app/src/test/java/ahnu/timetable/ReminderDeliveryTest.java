package ahnu.timetable;

import android.app.*;
import android.content.Intent;
import android.provider.AlarmClock;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlarmManager;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33)
public class ReminderDeliveryTest {
    private Application app;
    private NotificationManager manager;
    private final Planner.Settings settings=new Planner.Settings();
    private final long at=Planner.millis(LocalDate.now(Schedule.CHINA).plusDays(1),LocalTime.of(8,0));
    @Before public void setUp(){
        app=RuntimeEnvironment.getApplication();
        manager=app.getSystemService(NotificationManager.class);
        shadowOf(manager).setNotificationsEnabled(true);
        ShadowAlarmManager.setCanScheduleExactAlarms(false);
        ShadowAlarmManager.setAutoSchedule(false);
        Alerts.channels(app);
    }
    private void add(String id,long start){
        String key="manual:"+id;
        settings.edits.put(key,new Planner.Edit(key,Planner.MID,id,"101","",start,start+3600000,15));
    }
    private void runAt(long now){
        Planner p=new Planner(null,BellSchedule.suggested(Agenda.day(at)),Collections.emptyMap(),settings);
        Alerts.reconcile(app,p,now);
    }
    private Notification find(String key){return shadowOf(manager).getNotification("manual:"+key,70);}

    @Test public void lateDeliveryAtResumeDoesNotReplayOrFireAdjacentAlarm(){
        add("一",at+900000);add("二",at+960000);add("三",at+960000);
        runAt(at-1000);
        runAt(at+58500);
        assertNotNull(find("一"));assertNull(find("二"));assertNull(find("三"));
        assertEquals(Alerts.MANUAL,find("一").getChannelId());
        manager.cancel("manual:一",70);
        runAt(at+60000);
        assertNull(find("一"));assertNotNull(find("二"));assertNotNull(find("三"));
        manager.cancelAll();
        runAt(at+61000);
        assertEquals(0,manager.getActiveNotifications().length);
    }
    @Test public void changesWhilePendingDoNotReplayNewOrCancelledReminders(){
        add("保留",at+900000);add("取消",at+900000);
        runAt(at-10000);
        settings.edits.remove("manual:取消");add("已过",at+900000);
        runAt(at+11000);
        assertNotNull(find("保留"));assertNull(find("取消"));assertNull(find("已过"));
        manager.cancelAll();runAt(at+12000);
        assertNull(find("保留"));
    }
    @Test @Config(sdk={28,33,35}) public void userCanTestSoundAndVibrationIndependently()throws Exception{
        assertNotNull(manager.getNotificationChannel(Alerts.MANUAL).getSound());
        assertTrue(manager.getNotificationChannel(Alerts.MANUAL).shouldVibrate());
        assertNull(manager.getNotificationChannel(Alerts.WAKE).getSound());
        for(int i=0;i<Alerts.MODES.length;i++){
            assertTrue(Alerts.setMode(app,Alerts.MANUAL,i));
            assertEquals(i,Alerts.requestedMode(app,Alerts.MANUAL));
            assertEquals(i,Alerts.modeStatus(app,Alerts.MANUAL).actual);
            assertFalse(Alerts.modeStatus(app,Alerts.MANUAL).needsSettings());
            assertEquals(i,Alerts.actualMode(app,Alerts.MANUAL));
            assertEquals(0,Alerts.actualMode(app,Alerts.LESSON));
            Alerts.test(app,Alerts.MANUAL);
            assertEquals(Alerts.active(app,Alerts.MANUAL),shadowOf(manager).getNotification(Alerts.MANUAL,72).getChannelId());
        }
        IntegrationProbeTest.drainWorker(Alerts.class,null);
    }
    @Test public void requestedChannelModeRepresentsSystemRestrictionsWithoutOverwriting()throws Exception{
        NotificationChannel soundMissing=new NotificationChannel(Alerts.MANUAL+"_mode_0","restricted",NotificationManager.IMPORTANCE_HIGH);
        soundMissing.setSound(null,null);soundMissing.enableVibration(true);
        manager.createNotificationChannel(soundMissing);
        assertTrue(Alerts.setMode(app,Alerts.MANUAL,0));
        Alerts.ModeStatus noSound=Alerts.modeStatus(app,Alerts.MANUAL);
        assertEquals(0,noSound.requested);
        assertEquals(2,noSound.actual);
        assertTrue(noSound.needsSettings());
        assertNull(manager.getNotificationChannel(Alerts.MANUAL+"_mode_0").getSound());
        NotificationChannel disabled=new NotificationChannel(Alerts.MANUAL+"_mode_1","disabled",NotificationManager.IMPORTANCE_NONE);
        manager.createNotificationChannel(disabled);
        assertTrue(Alerts.setMode(app,Alerts.MANUAL,1));
        Alerts.ModeStatus blocked=Alerts.modeStatus(app,Alerts.MANUAL);
        assertEquals(1,blocked.requested);assertFalse(blocked.canNotify());assertTrue(blocked.needsSettings());
        assertEquals(NotificationManager.IMPORTANCE_NONE,manager.getNotificationChannel(Alerts.MANUAL+"_mode_1").getImportance());
        NotificationChannel vibrationMissing=new NotificationChannel(Alerts.MANUAL+"_mode_2","no vibration",NotificationManager.IMPORTANCE_HIGH);
        vibrationMissing.setSound(null,null);vibrationMissing.enableVibration(false);
        manager.createNotificationChannel(vibrationMissing);
        assertTrue(Alerts.setMode(app,Alerts.MANUAL,2));
        Alerts.ModeStatus noVibration=Alerts.modeStatus(app,Alerts.MANUAL);
        assertEquals(2,noVibration.requested);assertEquals(3,noVibration.actual);assertTrue(noVibration.needsSettings());
        assertEquals(0,Alerts.requestedMode(app,Alerts.LESSON));
        assertEquals(0,Alerts.actualMode(app,Alerts.LESSON));
        shadowOf(manager).setNotificationPolicyAccessGranted(true);
        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE);
        assertTrue(Alerts.modeStatus(app,Alerts.MANUAL).doNotDisturb);
        IntegrationProbeTest.drainWorker(Alerts.class,null);
    }
    @Test public void choosingSystemClockCancelsOnlyAppWakeups()throws Exception{
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
        add("期末考试",at+3600000);settings.morning="60";
        runAt(at-60000);
        AlarmManager alarms=app.getSystemService(AlarmManager.class);
        assertNotNull(alarms.getNextAlarmClock());
        PlannerStore.systemClock(app,true);
        IntegrationProbeTest.drainWorker(Alerts.class,null);
        runAt(at-60000);
        assertNull(alarms.getNextAlarmClock());
        assertEquals(1,shadowOf(alarms).getScheduledAlarms().size());
        ZoneId zone=ZoneId.of("Asia/Tokyo");
        Intent clock=SystemAlarm.request(at,at-7200000,zone,"期末考试");
        assertEquals(AlarmClock.ACTION_SET_ALARM,clock.getAction());
        assertEquals(9,clock.getIntExtra(AlarmClock.EXTRA_HOUR,-1));
        assertEquals(0,clock.getIntExtra(AlarmClock.EXTRA_MINUTES,-1));
        assertFalse(clock.hasExtra(AlarmClock.EXTRA_DAYS));
        assertFalse(clock.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI,true));
        assertNull(SystemAlarm.request(at,at-90000000,zone,"期末考试"));
        assertTrue(SystemAlarm.actionCaption(at,at-7200000,zone,"另设系统闹钟").startsWith("另设系统闹钟"));
        assertTrue(SystemAlarm.actionCaption(at,at-90000000,zone,"另设系统闹钟").startsWith("打开时钟手动核对"));
        assertTrue(SystemAlarm.actionCaption(at,at-90000000,zone,"另设系统闹钟").endsWith("09:00"));
        assertTrue(SystemAlarm.actionDiagnostic(app,true).contains("SET_ALARM"));
        assertTrue(SystemAlarm.actionDiagnostic(app,false).contains("SHOW_ALARMS"));
    }
}
