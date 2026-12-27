package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.os.Looper;
import android.provider.AlarmClock;
import android.view.View;
import java.time.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static ahnu.timetable.IntegrationProbeTest.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="zh-rCN-w360dp-h720dp")
public class ClockFlowTest {
    private Application app;
    @Before public void prepare(){
        app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("app_updates",0).edit().putBoolean("enabled",false).commit();
        ShadowAlarmManager.setAutoSchedule(false);
        ShadowAlarmManager.setCanScheduleExactAlarms(false);
    }
    private static AlertDialog latest(){return (AlertDialog)ShadowDialog.getLatestDialog();}
    private static long soon(){return (System.currentTimeMillis()/60000+35)*60000;}
    private static Intent alarm(){
        return SystemAlarm.request(soon(),System.currentTimeMillis(),ZoneId.systemDefault(),"测试 · 上课");
    }
    static class FakePhone extends ContextWrapper {
        final List<Intent> calls=new ArrayList<>();
        boolean explicit,show,launcher,throwDenied;
        FakePhone(Context context){super(context);}
        @Override public void startActivity(Intent intent){
            calls.add(intent);
            if(explicit&&intent.getPackage()!=null&&AlarmClock.ACTION_SET_ALARM.equals(intent.getAction()))return;
            if(show&&AlarmClock.ACTION_SHOW_ALARMS.equals(intent.getAction()))return;
            if(launcher&&Intent.ACTION_MAIN.equals(intent.getAction()))return;
            if(throwDenied)throw new SecurityException("blocked");
            throw new ActivityNotFoundException();
        }
    }
    @Test public void rejectedIntentCanUsePackageScopedAlarmEditor(){
        FakePhone c=new FakePhone(app);c.explicit=true;
        ResolveInfo handler=new ResolveInfo();
        handler.isDefault=true;
        handler.activityInfo=new ActivityInfo();
        handler.activityInfo.applicationInfo=new ApplicationInfo();
        handler.activityInfo.packageName="com.coloros.alarmclock";
        handler.activityInfo.name="com.coloros.alarmclock.SetAlarm";
        handler.activityInfo.exported=handler.activityInfo.enabled=true;
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(new Intent(AlarmClock.ACTION_SET_ALARM),handler);
        Intent full=alarm();
        assertEquals(ClockLauncher.Result.REQUESTED,new ClockLauncher(c).send(full));
        assertEquals(2,c.calls.size());
        Intent scoped=c.calls.get(1);
        assertEquals("com.coloros.alarmclock",scoped.getPackage());
        assertEquals(full.getIntExtra(AlarmClock.EXTRA_HOUR,-1),scoped.getIntExtra(AlarmClock.EXTRA_HOUR,-2));
        assertEquals(full.getIntExtra(AlarmClock.EXTRA_MINUTES,-1),scoped.getIntExtra(AlarmClock.EXTRA_MINUTES,-2));
        assertFalse(scoped.hasExtra(AlarmClock.EXTRA_MESSAGE));
        assertFalse(scoped.hasExtra(AlarmClock.EXTRA_DAYS));
    }
    @Test public void openingTheListIsNotReportedAsAnAlarm(){
        FakePhone c=new FakePhone(app);c.show=true;c.throwDenied=true;
        assertEquals(ClockLauncher.Result.OPENED,new ClockLauncher(c).send(alarm()));
        assertEquals(AlarmClock.ACTION_SHOW_ALARMS,c.calls.get(c.calls.size()-1).getAction());
    }
    @Test public void missingAndBlockedClockAppsAreRecoverable(){
        FakePhone c=new FakePhone(app);
        assertEquals(ClockLauncher.Result.UNAVAILABLE,new ClockLauncher(c).send(alarm()));
        c.throwDenied=true;
        assertFalse(new ClockLauncher(c).open(true));
        assertEquals(ClockLauncher.Result.UNAVAILABLE,new ClockLauncher(c).send(alarm()));
    }
    private void installClock(String name,boolean system){
        PackageInfo clock=new PackageInfo();
        clock.packageName=name;
        clock.applicationInfo=new ApplicationInfo();
        clock.applicationInfo.packageName=name;
        clock.applicationInfo.enabled=true;
        if(system)clock.applicationInfo.flags=ApplicationInfo.FLAG_SYSTEM;
        ResolveInfo launch=new ResolveInfo();
        launch.activityInfo=new ActivityInfo();
        launch.activityInfo.applicationInfo=clock.applicationInfo;
        launch.activityInfo.name=name+".Clock";
        launch.activityInfo.packageName=name;
        launch.activityInfo.exported=launch.activityInfo.enabled=true;
        clock.activities=new ActivityInfo[]{launch.activityInfo};
        ShadowPackageManager pm=shadowOf(app.getPackageManager());
        pm.installPackage(clock);
        pm.addResolveInfoForIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(name),launch);
    }
    @Test public void colorOsWithOnlyLauncherDoesNotReceiveCourseOrCreateAlarm(){
        installClock("com.coloros.alarmclock",true);
        FakePhone c=new FakePhone(app);c.launcher=true;
        assertEquals(ClockLauncher.Result.OPENED,new ClockLauncher(c).send(alarm()));
        Intent last=c.calls.get(c.calls.size()-1);
        assertEquals(Intent.ACTION_MAIN,last.getAction());
        assertEquals("com.coloros.alarmclock",last.getComponent().getPackageName());
        assertFalse(last.hasExtra(AlarmClock.EXTRA_MESSAGE));
        assertFalse(last.hasExtra(AlarmClock.EXTRA_HOUR));
        assertFalse(last.hasExtra(AlarmClock.EXTRA_MINUTES));
    }
    @Test public void packageNameAloneDoesNotTrustAnUnrelatedInstalledApp(){
        installClock("com.coloros.alarmclock",false);
        FakePhone c=new FakePhone(app);c.launcher=true;
        assertEquals(ClockLauncher.Result.UNAVAILABLE,new ClockLauncher(c).send(alarm()));
        for(Intent i:c.calls)assertNotEquals(Intent.ACTION_MAIN,i.getAction());
    }
    @Test public void staleWakeConfirmationCannotSendAfterSwitchingBack()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            long time=soon();
            PlannerStore.systemClock(a,true);
            SystemAlarm.confirmWake(a,time,"考试");
            PlannerStore.systemClock(a,false);
            answer(DialogInterface.BUTTON_POSITIVE);
            assertNull(shadowOf(a).getNextStartedActivity());
            assertFalse(PlannerStore.clockRequestWasSent(a,time));
        }
    }
    @Test @Config(sdk={28,33,35}) public void clockWithoutCoursesOrExactAccessDoesNotChangeWakeRules()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            tap(a.ui.panel,"提醒与闹钟");
            assertNotNull(find(a.ui.panel,"打开时钟"));
            tap(a.ui.panel,"设系统闹钟");
            assertTrue(latest() instanceof TimePickerDialog);
            answer(DialogInterface.BUTTON_POSITIVE);
            assertNotNull(find(latest().getWindow().getDecorView(),"前往时钟"));
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent first=shadowOf(a).getNextStartedActivity();
            assertEquals(AlarmClock.ACTION_SET_ALARM,first.getAction());
            assertEquals(7,first.getIntExtra(AlarmClock.EXTRA_HOUR,-1));
            assertFalse(first.hasExtra(AlarmClock.EXTRA_DAYS));
            assertFalse(first.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI,true));
            // Simulate an OEM receiving the intent and doing nothing. A retry must never
            // create another alarm, even if the first one happened to work in the background.
            assertTrue(latest().isShowing());
            assertNotNull(find(latest().getWindow().getDecorView(),"直接打开"));
            answer(DialogInterface.BUTTON_POSITIVE);
            assertEquals(AlarmClock.ACTION_SHOW_ALARMS,shadowOf(a).getNextStartedActivity().getAction());
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertFalse(PlannerStore.hasClockChoice(a));
            assertFalse(a.ui.wakeRequested());
            assertTrue(PlannerStore.settings(a).edits.isEmpty());
            tap(a.ui.panel,"返回");tap(a.ui.panel,"添加提醒");select("系统闹钟");
            assertTrue(latest() instanceof TimePickerDialog);
            latest().cancel();
        }
    }
    @Test public void choosingClockForAMorningClassImmediatelyOffersHandoff()throws Exception{
        LocalDate day=LocalDate.now(Schedule.CHINA);
        if(Planner.millis(day,LocalTime.of(7,15))<=System.currentTimeMillis())day=day.plusDays(1);
        long start=Planner.millis(day,LocalTime.of(8,0));
        PlannerStore.save(app,new Planner.Edit("manual:exam",Planner.MID,"数学","","",start,start+3600000,-1));
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            tap(a.ui.panel,"提醒与闹钟");tap(a.ui.panel,"早起闹钟");
            select("提前 45 分钟");select("系统时钟 · 去时钟确认保存");flush(a);
            assertTrue(PlannerStore.systemClock(a));
            assertFalse(a.ui.wakeRequested());
            assertTrue(latest().isShowing());
            assertNotNull(find(latest().getWindow().getDecorView(),"早起闹钟 · 数学"));
            assertNull(shadowOf(a).getNextStartedActivity());
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent handoff=shadowOf(a).getNextStartedActivity();
            assertEquals(AlarmClock.ACTION_SET_ALARM,handoff.getAction());
            ZonedDateTime target=Instant.ofEpochMilli(start-45*60000L).atZone(ZoneId.systemDefault());
            assertEquals(target.getHour(),handoff.getIntExtra(AlarmClock.EXTRA_HOUR,-1));
            assertEquals(target.getMinute(),handoff.getIntExtra(AlarmClock.EXTRA_MINUTES,-1));
            assertNull(app.getSystemService(AlarmManager.class).getNextAlarmClock());
        }
    }
    @Test public void farDateCanOnlyOpenClockForManualEntry()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            SystemAlarm.confirm(a,soon()+3*86400000L,"期末");
            assertNull(find(latest().getWindow().getDecorView(),"前往时钟"));
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent opening=shadowOf(a).getNextStartedActivity();
            assertEquals(AlarmClock.ACTION_SHOW_ALARMS,opening.getAction());
            assertFalse(opening.hasExtra(AlarmClock.EXTRA_HOUR));
            assertFalse(opening.hasExtra(AlarmClock.EXTRA_DAYS));
        }
    }
    @Test public void expiredTimeRequiresUserToPickAgain()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            long at=(System.currentTimeMillis()/60000-1)*60000;
            SystemAlarm.confirm(a,at,"已过时间");
            answer(DialogInterface.BUTTON_POSITIVE);
            assertTrue(latest() instanceof TimePickerDialog);
            assertNull(shadowOf(a).getNextStartedActivity());
            assertFalse(PlannerStore.clockRequestWasSent(a,at));
            latest().cancel();
        }
    }
    @Test public void returningFromWrittenCalendarRestoresSettingsThenHome()throws Exception{
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR,android.Manifest.permission.WRITE_CALENDAR);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            View panel=a.ui.panel;
            tap(panel,"设置");
            a.ui.calendarView(LocalDate.now(Schedule.CHINA).plusDays(5));
            flush(a);
            assertTrue(a.ui.readingCalendar());
            tap(panel,"返回");flush(a);
            assertNotNull(find(panel,"检查更新"));
            tap(panel,"返回");
            assertNotNull(find(panel,"提醒与闹钟"));
            assertFalse(a.ui.back());
        }
    }
    @Test public void notificationCanBeTestedImmediatelyAfterChoosingMode()throws Exception{
        allowNotifications(app);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            tap(a.ui.panel,"提醒与闹钟");tap(a.ui.panel,"手动提醒方式");
            select("仅振动");
            assertTrue(latest().isShowing());
            assertEquals(2,Alerts.actualMode(a,Alerts.MANUAL));
            assertEquals(0,Alerts.actualMode(a,Alerts.LESSON));
            answer(DialogInterface.BUTTON_POSITIVE);flush(a);
            Notification n=shadowOf(app.getSystemService(NotificationManager.class)).getNotification(Alerts.MANUAL,72);
            assertNotNull(n);
            assertEquals(Alerts.active(a,Alerts.MANUAL),n.getChannelId());
        }
    }
    @Test public void matchingNextTimeIsShownWithoutAssumingOtherAlarmsWereSaved()throws Exception{
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            long time=soon();
            SystemAlarm.confirm(a,time,"考试");
            answer(DialogInterface.BUTTON_POSITIVE);
            assertEquals(AlarmClock.ACTION_SET_ALARM,shadowOf(a).getNextStartedActivity().getAction());
            AlarmManager alarms=app.getSystemService(AlarmManager.class);
            PendingIntent pending=PendingIntent.getBroadcast(app,97,new Intent("example.CLOCK"),PendingIntent.FLAG_IMMUTABLE);
            alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(time,null),pending);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            assertNotNull(find(latest().getWindow().getDecorView(),"下次闹钟时间相符"));
            alarms.cancel(pending);
            answer(DialogInterface.BUTTON_NEGATIVE);
        }
    }
}
