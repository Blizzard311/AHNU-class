package ahnu.timetable;

import android.app.*;
import android.provider.AlarmClock;
import android.content.*;
import android.content.pm.*;
import android.provider.CalendarContract;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.lang.reflect.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33, qualifiers="zh-rCN-w400dp-h820dp")
public class IntegrationProbeTest {
    @org.junit.Before public void stayOffline(){
        RuntimeEnvironment.getApplication().getSharedPreferences("app_updates",0)
            .edit().putBoolean("enabled",false).commit();
    }
    static final String ENGLISH="英语\n91234567 公共基础课程\n总课时(2)已安排课时(2)\n授课教师:陈老师\n"+
        "1周 周三 第一节~第二节 赭山校区 教学楼1206 陈老师";
    static final String COURSES=ENGLISH+"\n"+ENGLISH.replace("英语","经济学").replace("91234567","91234569").replace("1周","3周");
    static void answer(int button){
        AlertDialog d=(AlertDialog)ShadowDialog.getLatestDialog();
        assertTrue(d.isShowing());
        d.getButton(button).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }
    static void select(String item){
        AlertDialog dialog=(AlertDialog)ShadowDialog.getLatestDialog();
        android.widget.ListView list=dialog.getListView();
        for(int i=0;i<list.getCount();i++)if(item.equals(list.getItemAtPosition(i))){
            assertTrue(list.performItemClick(list.getAdapter().getView(i,null,list),i,list.getItemIdAtPosition(i)));
            shadowOf(Looper.getMainLooper()).idle();
            return;
        }
        fail("missing option "+item);
    }
    static void drainWorker(Class<?> owner, Object target) throws Exception {
        Field field = owner.getDeclaredField("worker");
        field.setAccessible(true);
        ExecutorService worker = (ExecutorService)field.get(target);
        worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }
    static void flush(MainActivity a) throws Exception {
        drainWorker(MainActivity.class, a);
        drainWorker(Alerts.class,null);
    }
    static void read(MainActivity a, String raw, LocalDate first) throws Exception {
        a.ui.receive("collected",MainActivity.json("monday",first.toString(),"text",raw),null);
        flush(a);
    }
    static View find(View root, String text) {
        if (text.contentEquals(String.valueOf(root.getContentDescription())) ||
                root instanceof TextView && text.contentEquals(((TextView)root).getText())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)root;
            for (int i=0;i<group.getChildCount();i++) {
                View child = find(group.getChildAt(i),text);
                if(child!=null)return child;
            }
        }
        return null;
    }
    static void tap(View root, String text) {
        View v=find(root,text);
        assertNotNull("missing "+text,v);
        while(!v.isClickable() && v.getParent() instanceof View)v=(View)v.getParent();
        assertTrue("unclickable "+text,v.performClick());
        shadowOf(Looper.getMainLooper()).idle();
    }
    static void allowNotifications(Context context) {
        shadowOf(context.getSystemService(NotificationManager.class)).setNotificationsEnabled(true);
        ShadowAlarmManager.setCanScheduleExactAlarms(false);
        ShadowAlarmManager.setAutoSchedule(false);
        Alerts.channels(context);
        assertTrue(Alerts.enabled(context,Alerts.LESSON));
        assertFalse(Alerts.exact(context));
    }

    @Test public void partialRefreshIsReversibleAndBadCourseDoesNotBreakRestart() throws Exception {
        LocalDate monday=Agenda.monday(LocalDate.now(Schedule.CHINA)).plusWeeks(1);
        Application c=RuntimeEnvironment.getApplication();
        PlannerStore.before(c,15);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            read(a,COURSES,monday);
            read(a,"英语\n91234567\n总课时(2)\n授课教师:陈老师",monday);
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertEquals(2,a.ui.book.all.size());
            assertEquals(2,PlannerStore.read(c).notifications.size());
            read(a,ENGLISH+"\n数学\n91234568\n总课时(2)已安排课时(0)\n2周(单) 周三 第一节~第二节 示例校区 101 甲老师",monday);
            answer(DialogInterface.BUTTON_POSITIVE);
            assertEquals(1,a.ui.data.warnings.size());
            assertEquals(1,PlannerStore.read(c).notifications.size());
        }
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            assertEquals("英语",a.ui.book.all.get(0).title);
            assertEquals(1,a.ui.book.all.size());
        }
    }
    @Test @Config(sdk=35) public void conflictingDateRequiresConfirmationAndCancellationPreservesSchedule()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();
            LocalDate original=LocalDate.of(2026,8,31),correct=LocalDate.of(2026,9,7);
            PlannerStore.before(a,15);
            read(a,COURSES,original);
            String saved=a.getSharedPreferences("local_course",0).getString("copy","");
            long alarm=PlannerStore.read(a).notifications.get(0).at;
            a.ui.receive("collected",MainActivity.json("monday",correct.toString(),"explicitMonday",true),null);
            read(a,COURSES,original);
            assertTrue(ShadowDialog.getLatestDialog() instanceof DatePickerDialog);
            assertEquals(saved,a.getSharedPreferences("local_course",0).getString("copy",""));
            assertEquals(alarm,PlannerStore.read(a).notifications.get(0).at);
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertEquals(original,a.ui.data.monday);
            // A first read with no metadata must also require confirmation.
            a.ui.receive("collected",MainActivity.json("text",COURSES),null);
            DatePickerDialog date=(DatePickerDialog)ShadowDialog.getLatestDialog();
            date.getDatePicker().updateDate(2026,8,8); // Tuesday
            answer(DialogInterface.BUTTON_POSITIVE);
            assertTrue(date.isShowing());
            assertEquals(saved,a.getSharedPreferences("local_course",0).getString("copy",""));
            assertEquals(alarm,PlannerStore.read(a).notifications.get(0).at);
            date.getDatePicker().updateDate(2026,8,7); // correct Monday in the same picker
            answer(DialogInterface.BUTTON_POSITIVE);
            flush(a);
            assertEquals(correct,a.ui.data.monday);
            assertEquals(LocalDate.of(2026,9,9),a.ui.book.all.get(0).date);
            assertEquals(alarm+7L*86400000L,PlannerStore.read(a).notifications.get(0).at);
        }
    }
    @Test @Config(sdk=35) public void notificationOpensSelectedDayAfterLeavingPortal()throws Exception{
        LocalDate date=LocalDate.now(Schedule.CHINA).plusDays(3);
        long at=Planner.millis(date,LocalTime.of(10,0));
        PlannerStore.save(RuntimeEnvironment.getApplication(),new Planner.Edit("manual:note",Planner.NOTE,"提交报告","","",at,at+900000,15));
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            View root=a.getWindow().getDecorView();
            assertNotNull(find(root,"查看日历里的课程"));
            tap(root,"设置");assertNotNull(find(root,"查看已写入的课程"));tap(root,"返回");
            tap(root,"教务登录");
            ctrl.newIntent(new Intent(a,MainActivity.class).setAction(Alerts.DATE).putExtra("at",at));
            tap(root,"关闭教务网页");
            assertNotNull(find(root,"回今天"));
            assertNotNull(find(root,"提交报告"));
        }
    }
    @Test public void firstWakeRequiresExplicitClockAndCancellingKeepsItOff()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            View panel=a.ui.panel;
            tap(panel,"提醒与闹钟");
            assertNotNull(find(panel,"启用时选择"));
            tap(panel,"早起闹钟");select("提前 45 分钟");
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertFalse(PlannerStore.hasClockChoice(a));
            assertEquals("off",PlannerStore.settings(a).morning);
            tap(panel,"早起闹钟");select("提前 45 分钟");
            select("系统时钟 · 去时钟确认保存");
            assertEquals("打开时钟",((AlertDialog)ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
            answer(DialogInterface.BUTTON_NEGATIVE);flush(a);
            assertEquals("45",PlannerStore.settings(a).morning);
            assertTrue(PlannerStore.systemClock(a));
            assertFalse(a.ui.wakeRequested());
            assertNotNull(find(panel,"打开时钟"));
            tap(panel,"午休闹钟");select("提前 30 分钟");
            answer(DialogInterface.BUTTON_NEGATIVE);flush(a);
            assertEquals("30",PlannerStore.settings(a).afternoon);
            assertFalse(a.ui.wakeRequested());
        }
    }
    private static long nextMorningAlarm(MainActivity a,int daysLater){
        long now=System.currentTimeMillis();
        LocalDate day=Agenda.day(now);
        long at=Planner.millis(day,LocalTime.of(8,15));
        if(at<=now){day=day.plusDays(1);at=Planner.millis(day,LocalTime.of(8,15));}
        day=day.plusDays(daysLater);at=Planner.millis(day,LocalTime.of(8,15));
        long start=at+45*60000L;
        PlannerStore.save(a,new Planner.Edit("manual:wake-path",Planner.MAKEUP,"合成课程","", "",
            start,start+45*60000L,15));
        a.ui.itemChanged(day);
        return at;
    }
    @Test public void savingSystemWakeFromRealSettingsOffersNativeClockImmediately()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            allowNotifications(a);
            long at=nextMorningAlarm(a,0);
            tap(a.ui.panel,"提醒与闹钟");tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            select("系统时钟 · 去时钟确认保存");
            assertTrue(PlannerStore.systemClock(a));
            assertEquals("45",PlannerStore.settings(a).morning);
            assertEquals("前往时钟",((AlertDialog)ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
            answer(DialogInterface.BUTTON_NEGATIVE);flush(a);
            assertNull(shadowOf(a).getNextStartedActivity());
            assertFalse(PlannerStore.clockRequestWasSent(a,at));
            assertFalse(a.ui.wakeRequested());
            assertEquals(1,PlannerStore.read(a).notifications.size());
            assertNull(a.getSystemService(AlarmManager.class).getNextAlarmClock());
            // Saving the same setting again must immediately offer the actual handoff.
            tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            answer(DialogInterface.BUTTON_POSITIVE);flush(a);
            Intent request=shadowOf(a).getNextStartedActivity();
            assertNotNull(request);
            assertEquals(AlarmClock.ACTION_SET_ALARM,request.getAction());
            LocalTime target=Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime();
            assertEquals(target.getHour(),request.getIntExtra(AlarmClock.EXTRA_HOUR,-1));
            assertEquals(target.getMinute(),request.getIntExtra(AlarmClock.EXTRA_MINUTES,-1));
            assertFalse(request.hasExtra(AlarmClock.EXTRA_DAYS));
            assertFalse(request.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI,true));
            assertTrue(PlannerStore.clockRequestWasSent(a,at)); // request, not proof of saved alarm
            // A launch is not proof of saving. The student can check the Clock
            // and explicitly retry the same request if no correct alarm exists.
            tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            assertEquals("确认重试",((AlertDialog)ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
            answer(DialogInterface.BUTTON_NEUTRAL);
            Intent open=shadowOf(a).getNextStartedActivity();
            assertNotNull(open);assertEquals(AlarmClock.ACTION_SHOW_ALARMS,open.getAction());
            tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent retry=shadowOf(a).getNextStartedActivity();
            assertNotNull(retry);assertEquals(AlarmClock.ACTION_SET_ALARM,retry.getAction());
            assertEquals(target.getHour(),retry.getIntExtra(AlarmClock.EXTRA_HOUR,-1));
            assertEquals(target.getMinute(),retry.getIntExtra(AlarmClock.EXTRA_MINUTES,-1));
            assertTrue(PlannerStore.systemClock(a));assertFalse(a.ui.wakeRequested());
            tap(a.ui.panel,"响铃方式");select("应用自动响铃 · 不写入手机时钟");
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertTrue(PlannerStore.systemClock(a));
            tap(a.ui.panel,"响铃方式");select("应用自动响铃 · 不写入手机时钟");
            answer(DialogInterface.BUTTON_POSITIVE);
            assertFalse(PlannerStore.systemClock(a));
            assertEquals("45",PlannerStore.settings(a).morning);
        }
    }
    @Test public void farWakeDoesNotSendWrongDatedAlarm()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            long at=nextMorningAlarm(a,3);
            tap(a.ui.panel,"提醒与闹钟");tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            select("系统时钟 · 去时钟确认保存");
            assertEquals("手动设置",((AlertDialog)ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent open=shadowOf(a).getNextStartedActivity();
            assertNotNull(open);assertEquals(AlarmClock.ACTION_SHOW_ALARMS,open.getAction());
            assertFalse(PlannerStore.clockRequestWasSent(a,at));
            assertTrue(PlannerStore.systemClock(a));
            assertEquals("45",PlannerStore.settings(a).morning);
        }
    }
    @Test public void noCompatibleClockDoesNotPretendRequestWasSentOrAutoFallback()throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        shadowOf(app).checkActivities(true);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            assertNull(a.getPackageManager().resolveActivity(new Intent(AlarmClock.ACTION_SET_ALARM),0));
            long at=nextMorningAlarm(a,0);
            tap(a.ui.panel,"提醒与闹钟");tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            select("系统时钟 · 去时钟确认保存");
            answer(DialogInterface.BUTTON_POSITIVE);
            AlertDialog failure=(AlertDialog)ShadowDialog.getLatestDialog();
            assertEquals("应用响铃",failure.getButton(DialogInterface.BUTTON_NEUTRAL).getText().toString());
            // Only the missing Clock handler is under test. Let Android's
            // unrelated permissions controller behave normally on explicit fallback.
            shadowOf(app).checkActivities(false);
            shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
            assertFalse(PlannerStore.clockRequestWasSent(a,at));
            assertTrue(PlannerStore.systemClock(a));
            assertFalse(a.ui.wakeRequested());
            answer(DialogInterface.BUTTON_NEUTRAL);
            // Switching back still requires a separate, explicit acknowledgement.
            assertTrue(PlannerStore.systemClock(a));
            answer(DialogInterface.BUTTON_POSITIVE);
            assertFalse(PlannerStore.systemClock(a));
            assertTrue(a.ui.wakeRequested());
        } finally{shadowOf(app).checkActivities(false);}
    }
    @Test public void activeLegacyWakeIsNotSilentlyChangedUntilModeChosen()throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("local_planner",0).edit().putString("morning","30").commit();
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            nextMorningAlarm(a,0);tap(a.ui.panel,"提醒与闹钟");
            tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertFalse(PlannerStore.hasExplicitClockChoice(a));
            assertEquals("30",PlannerStore.settings(a).morning);
            assertTrue(a.ui.wakeRequested());
            tap(a.ui.panel,"早起闹钟");select("提前 45 分钟");
            select("系统时钟 · 去时钟确认保存");
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertTrue(PlannerStore.hasExplicitClockChoice(a));
            assertTrue(PlannerStore.systemClock(a));
            assertEquals("45",PlannerStore.settings(a).morning);
            assertFalse(a.ui.wakeRequested());
            assertEquals(1,PlannerStore.read(a).notifications.size());
        }
    }
    @Test public void requestedManualModeSurvivesSystemChannelOverrideAndReturn()throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            allowNotifications(a);
            NotificationManager manager=a.getSystemService(NotificationManager.class);
            NotificationChannel quiet=new NotificationChannel(Alerts.MANUAL+"_mode_1","user setting",NotificationManager.IMPORTANCE_LOW);
            quiet.setSound(null,null);quiet.enableVibration(false);
            manager.createNotificationChannel(quiet);
            tap(a.ui.panel,"提醒与闹钟");tap(a.ui.panel,"手动提醒方式");select("仅响铃");
            assertNotNull(find(a.ui.panel,"已选 仅响铃"));
            assertNotNull(find(a.ui.panel,"手机设置 · 静音（提醒级别低）"));
            assertEquals(1,Alerts.requestedMode(a,Alerts.MANUAL));
            assertEquals(3,Alerts.actualMode(a,Alerts.MANUAL));
            assertEquals(0,Alerts.requestedMode(a,Alerts.LESSON));
            assertEquals("前往系统设置",((AlertDialog)ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent settings=shadowOf(a).getNextStartedActivity();
            assertNotNull(settings);
            assertEquals(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS,settings.getAction());
            assertEquals(Alerts.MANUAL+"_mode_1",settings.getStringExtra(android.provider.Settings.EXTRA_CHANNEL_ID));
            ctrl.pause().resume();flush(a);
            assertNotNull(find(a.ui.panel,"已选 仅响铃"));
            assertNotNull(find(a.ui.panel,"手机设置 · 静音（提醒级别低）"));
            tap(a.ui.panel,"手动提醒方式");
            AlertDialog choice=(AlertDialog)ShadowDialog.getLatestDialog();
            assertEquals(1,choice.getListView().getCheckedItemPosition());
            answer(DialogInterface.BUTTON_POSITIVE);
            Notification sample=shadowOf(manager).getNotification(Alerts.MANUAL,72);
            assertNotNull(sample);
            assertEquals(Alerts.MANUAL+"_mode_1",sample.getChannelId());
            assertEquals(NotificationManager.IMPORTANCE_LOW,manager.getNotificationChannel(Alerts.MANUAL+"_mode_1").getImportance());
            assertEquals(3,Alerts.actualMode(a,Alerts.MANUAL)); // never override user/system channel
        }
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);tap(a.ui.panel,"提醒与闹钟");
            assertEquals(1,Alerts.requestedMode(app,Alerts.MANUAL));
            assertEquals(0,Alerts.requestedMode(app,Alerts.LESSON));
            tap(a.ui.panel,"手动提醒方式");
            assertEquals(1,((AlertDialog)ShadowDialog.getLatestDialog()).getListView().getCheckedItemPosition());
            answer(DialogInterface.BUTTON_NEGATIVE);
        }
    }
    @Test public void disabledNotificationsSavePreferenceButDoNotFakeTestDelivery()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            NotificationManager manager=a.getSystemService(NotificationManager.class);
            shadowOf(manager).setNotificationsEnabled(false);
            tap(a.ui.panel,"提醒与闹钟");tap(a.ui.panel,"手动提醒方式");select("仅振动");
            assertEquals(2,Alerts.requestedMode(a,Alerts.MANUAL));
            assertNotNull(find(a.ui.panel,"已选 仅振动"));
            assertNotNull(find(a.ui.panel,"手机设置 · 应用通知未开启"));
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent appSettings=shadowOf(a).getNextStartedActivity();
            assertNotNull(appSettings);
            assertEquals(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS,appSettings.getAction());
            ctrl.pause().resume();flush(a);
            tap(a.ui.panel,"手动提醒方式");
            assertEquals(2,((AlertDialog)ShadowDialog.getLatestDialog()).getListView().getCheckedItemPosition());
            answer(DialogInterface.BUTTON_POSITIVE); // send test must explain the block
            assertEquals("前往系统设置",((AlertDialog)ShadowDialog.getLatestDialog()).getButton(DialogInterface.BUTTON_POSITIVE).getText().toString());
            assertNull(shadowOf(manager).getNotification(Alerts.MANUAL,72));
            answer(DialogInterface.BUTTON_NEGATIVE);
            assertEquals(0,Alerts.requestedMode(a,Alerts.LESSON));
            assertEquals(2,Alerts.requestedMode(a,Alerts.MANUAL));
        }
    }
    @Test public void existingAutomaticWakesArePreserved()throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("local_planner",0).edit().putString("morning","45").commit();
        assertTrue(PlannerStore.hasClockChoice(app));
        assertFalse(PlannerStore.systemClock(app));
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            tap(a.ui.panel,"提醒与闹钟");
            assertNotNull(find(a.ui.panel,"应用自动响铃"));
            assertTrue(a.ui.wakeRequested());
        }
    }
    @Test public void savingAManualEventCanContinueToCalendarAfterNotificationDenial()throws Exception{
        shadowOf(RuntimeEnvironment.getApplication()).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            new PlanEditor(a.ui,null,Planner.MID,LocalDate.now(Schedule.CHINA).plusDays(1),"英语").show();
            android.widget.CheckBox add=(android.widget.CheckBox)find(
                ShadowDialog.getLatestDialog().getWindow().getDecorView(),"保存后添加到手机日历");
            assertTrue(add.isClickable());
            add.performClick();
            assertTrue(add.isChecked());
            answer(DialogInterface.BUTTON_POSITIVE);
            assertEquals(1,PlannerStore.settings(a).edits.size());
            assertTrue(a.getSharedPreferences("options",0).getBoolean("askedPost",false));
            a.onRequestPermissionsResult(76,new String[0],new int[0]);
            assertNotNull(find(ShadowDialog.getLatestDialog().getWindow().getDecorView(),"直接写入"));
            answer(DialogInterface.BUTTON_NEGATIVE);
            flush(a);
            assertEquals("英语",PlannerStore.read(a).entries.get(0).item.title);
        }
    }
    private static void registerOnly(Application app,Intent intent){
        ResolveInfo handler=new ResolveInfo();
        handler.isDefault=true;
        handler.activityInfo=new ActivityInfo();
        handler.activityInfo.applicationInfo=new ApplicationInfo();
        handler.activityInfo.packageName="test.phone";
        handler.activityInfo.name="test.phone.Handler";
        handler.activityInfo.enabled=handler.activityInfo.exported=true;
        shadowOf(app.getPackageManager()).addResolveInfoForIntent(intent,handler);
    }
    private void mimeOnlyCalendar(String action)throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        String mime="vnd.android.cursor.item/event";
        registerOnly(app,new Intent(action).setType(mime));
        shadowOf(app).checkActivities(true);
        long at=(System.currentTimeMillis()/60000+60)*60000;
        PlannerStore.save(app,new Planner.Edit("manual:one",Planner.FINAL,"英语","201","私人备注",at,at+3600000,15));
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            a.addToCalendar(PlannerStore.read(a).byKey.get("manual:one"));
            answer(DialogInterface.BUTTON_NEUTRAL);
            answer(DialogInterface.BUTTON_POSITIVE);
            Intent editor=shadowOf(a).getNextStartedActivity();
            assertNotNull(editor);
            assertEquals(action,editor.getAction());assertEquals(mime,editor.getType());
            assertNull(editor.getData());
            assertEquals("期末考试 · 英语",editor.getStringExtra(CalendarContract.Events.TITLE));
            assertEquals("201",editor.getStringExtra(CalendarContract.Events.EVENT_LOCATION));
            assertEquals("",editor.getStringExtra(CalendarContract.Events.DESCRIPTION));
            assertEquals(at,editor.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,0));
            assertEquals(at+3600000,editor.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME,0));
            assertNull(shadowOf(a).getNextStartedActivity());
        }finally{shadowOf(app).checkActivities(false);}
    }
    @Test public void calendarWithOnlyTypedInsertGetsOneEvent()throws Exception{mimeOnlyCalendar(Intent.ACTION_INSERT);}
    @Test public void calendarWithOnlyTypedEditGetsOneEvent()throws Exception{mimeOnlyCalendar(Intent.ACTION_EDIT);}
    @Test public void calendarAndNotificationSettingsHaveSafeFallbacks()throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        registerOnly(app,new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR));
        registerOnly(app,new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:"+app.getPackageName())));
        shadowOf(app).checkActivities(true);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            a.action(MainActivity.json("action","calendar","time",System.currentTimeMillis()));
            Intent calendar=shadowOf(a).getNextStartedActivity();
            assertNotNull(calendar);assertTrue(calendar.hasCategory(Intent.CATEGORY_APP_CALENDAR));
            assertNull(calendar.getExtras());
            a.openNotificationSettings(Alerts.MANUAL);
            Intent settings=shadowOf(a).getNextStartedActivity();
            assertNotNull(settings);
            assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,settings.getAction());
            assertEquals("package:"+app.getPackageName(),settings.getDataString());
            assertNull(shadowOf(a).getNextStartedActivity());
        }finally{shadowOf(app).checkActivities(false);}
    }
    @Test public void pastTermCanBeSelectedWithoutRequestingCalendarAccess()throws Exception{
        LocalDate monday=Agenda.monday(LocalDate.now(Schedule.CHINA)).minusWeeks(7);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);read(a,COURSES,monday);
            View panel=a.ui.panel;
            tap(panel,"写入日历");
            assertFalse(find(panel,"暂无课程").isEnabled());
            assertFalse(find(panel,"导出日历文件").isEnabled());
            tap(panel,"查看整学期");
            assertTrue(find(panel,"写入 2 次课").isEnabled());
            tap(panel,"选择课程");tap(panel,"取消全选");
            assertFalse(find(panel,"请先选课").isEnabled());
            tap(panel,"全选");tap(panel,"返回");tap(panel,"写入日历");
            assertTrue(find(panel,"写入 2 次课").isEnabled());
            tap(panel,"剩余课程");
            assertNotNull(find(panel,"查看整学期"));
            assertNull(shadowOf(a).getLastRequestedPermission());
        }
    }
    @Test public void calendarSelectionSurvivesCancellationAndPermissionDenial()throws Exception{
        Application app=RuntimeEnvironment.getApplication();
        shadowOf(app).denyPermissions(android.Manifest.permission.READ_CALENDAR,android.Manifest.permission.WRITE_CALENDAR);
        LocalDate monday=Agenda.monday(LocalDate.now(Schedule.CHINA)).plusWeeks(1);
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);read(a,COURSES,monday);
            View panel=a.ui.panel;
            tap(panel,"写入日历");
            assertNull(shadowOf(a).getLastRequestedPermission());
            assertNotNull(find(panel,"写入 2 次课"));
            tap(panel,"英语");tap(panel,"经济学");
            assertFalse(find(panel,"请先选课").isEnabled());
            assertFalse(find(panel,"导出日历文件").isEnabled());
            tap(panel,"选中这 2 次课");
            tap(panel,"英语");
            tap(panel,"写入 1 次课");
            if(!BellSchedule.suggested(monday).published())answer(DialogInterface.BUTTON_POSITIVE);
            Dialog review=ShadowDialog.getLatestDialog();
            assertTrue(review.isShowing());
            assertNull(shadowOf(a).getLastRequestedPermission());
            tap(review.getWindow().getDecorView(),"取消");
            assertNotNull(find(panel,"写入 1 次课"));
            tap(panel,"写入 1 次课");
            tap(ShadowDialog.getLatestDialog().getWindow().getDecorView(),"写入日历");
            assertNotNull(shadowOf(a).getLastRequestedPermission());
            a.onRequestPermissionsResult(52,new String[0],new int[0]);
            tap(ShadowDialog.getLatestDialog().getWindow().getDecorView(),"导出日历文件");
            Intent picker=shadowOf(a).getNextStartedActivity();
            assertEquals(Intent.ACTION_CREATE_DOCUMENT,picker.getAction());
            assertEquals("text/calendar",picker.getType());
            android.os.Bundle state=new android.os.Bundle();
            a.onSaveInstanceState(state);
            PendingIcs drafts=new PendingIcs(new java.io.File(a.getNoBackupFilesDir(),"ics-exports"));
            String file=new String(drafts.read(state.getString("pendingIcsToken")),java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(file.contains("SUMMARY:经济学"));
            assertFalse(file.contains("英语"));
            assertEquals(file.indexOf("BEGIN:VEVENT"),file.lastIndexOf("BEGIN:VEVENT"));
            a.onActivityResult(51,Activity.RESULT_CANCELED,null);
            assertTrue(find(panel,"写入 1 次课").isEnabled());
            assertTrue(find(panel,"导出日历文件").isEnabled());
            tap(panel,"写入 1 次课");
            assertTrue(ShadowDialog.getLatestDialog().isShowing());
            tap(ShadowDialog.getLatestDialog().getWindow().getDecorView(),"取消");
        }
    }
    @Test public void deniedManualWriteStillOffersSingleIcsWithoutPrivateNotes()throws Exception{
        long at=System.currentTimeMillis()+3600000;
        PlannerStore.save(RuntimeEnvironment.getApplication(),new Planner.Edit("manual:exam",Planner.MID,"数学","","私人备注",at,at+900000,15));
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            a.addToCalendar(PlannerStore.read(a).entries.get(0));
            answer(DialogInterface.BUTTON_POSITIVE);
            a.onRequestPermissionsResult(52,new String[0],new int[0]);
            answer(DialogInterface.BUTTON_NEUTRAL);
            Intent picker=shadowOf(a).getNextStartedActivity();
            assertEquals(Intent.ACTION_CREATE_DOCUMENT,picker.getAction());
            assertEquals("text/calendar",picker.getType());
            android.os.Bundle state=new android.os.Bundle();
            a.onSaveInstanceState(state);
            PendingIcs drafts=new PendingIcs(new java.io.File(a.getNoBackupFilesDir(),"ics-exports"));
            String file=new String(drafts.read(state.getString("pendingIcsToken")),java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(file.contains("SUMMARY:期中考试 · 数学"));
            assertFalse(file.contains("私人备注"));
            assertFalse(file.contains("VALARM"));
            a.onActivityResult(51,Activity.RESULT_CANCELED,null);
            assertThrows(IllegalStateException.class,()->drafts.read(state.getString("pendingIcsToken")));
        }
    }
}
