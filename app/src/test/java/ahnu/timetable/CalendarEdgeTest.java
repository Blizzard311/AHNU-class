package ahnu.timetable;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Reminders;
import android.view.View;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import java.time.*;
import java.util.*;

import static ahnu.timetable.IntegrationProbeTest.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=33, qualifiers="zh-rCN-w400dp-h820dp")
public class CalendarEdgeTest {
    public static class CalendarDb extends ContentProvider {
        SQLiteDatabase db;
        void createTable(Uri uri, String[] numbers, String[] texts){
            StringBuilder fields = new StringBuilder("_id INTEGER PRIMARY KEY AUTOINCREMENT");
            for(String s: numbers)fields.append(", ").append(s).append(" INTEGER");
            for(String s: texts)fields.append(", ").append(s).append(" TEXT");
            db.execSQL("CREATE TABLE "+uri.getLastPathSegment()+" ("+fields+")");
        }
        @Override public boolean onCreate(){
            db=SQLiteDatabase.create(null);
            createTable(Calendars.CONTENT_URI, new String[]{Calendars.CALENDAR_COLOR, Calendars.CALENDAR_ACCESS_LEVEL,
                Calendars.SYNC_EVENTS, Calendars.VISIBLE, Calendars.MAX_REMINDERS}, new String[]{Calendars.NAME,
                Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.OWNER_ACCOUNT,
                Calendars.CALENDAR_TIME_ZONE, Calendars.ALLOWED_REMINDERS, Calendars.ALLOWED_AVAILABILITY,
                Calendars.ALLOWED_ATTENDEE_TYPES});
            createTable(Events.CONTENT_URI, new String[]{Events.CALENDAR_ID,Events.DTSTART,Events.DTEND,Events.HAS_ALARM,
                Events.DELETED},new String[]{Events.EVENT_TIMEZONE,Events.CUSTOM_APP_PACKAGE,Events.CUSTOM_APP_URI,
                Events.TITLE,Events.DESCRIPTION,Events.EVENT_LOCATION});
            createTable(Reminders.CONTENT_URI,new String[]{Reminders.MINUTES,Reminders.METHOD,Reminders.EVENT_ID},new String[0]);
            return true;
        }
        @Override public Cursor query(Uri u,String[] fields,String where,String[] args,String order) {
            return db.query(u.getLastPathSegment(),fields,where,args,null,null,order);
        }
        @Override public String getType(Uri u) {return null;}
        @Override public Uri insert(Uri u,ContentValues v) {
            if(u.equals(Events.CONTENT_URI))v.put(Events.DELETED,0);
            return ContentUris.withAppendedId(u,db.insertOrThrow(u.getLastPathSegment(),null,v));
        }
        @Override public int update(Uri u,ContentValues v,String where,String[] args) {
            return db.update(u.getLastPathSegment(),v,where,args);
        }
        @Override public int delete(Uri u,String where,String[] args) {
            return db.delete(u.getLastPathSegment(),where,args);
        }
    }

    LocalDate monday;
    CalendarStore store;
    CalendarDb db;
    Schedule saved;
    List<Schedule.Event> selected;
    Application app;

    @Before public void calendar() throws Exception {
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("app_updates",0).edit().putBoolean("enabled",false).commit();
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR,Manifest.permission.WRITE_CALENDAR);
        db=Robolectric.setupContentProvider(CalendarDb.class, CalendarContract.AUTHORITY);
        store=new CalendarStore(app);
        monday=Agenda.monday(LocalDate.now(Schedule.CHINA)).plusWeeks(1);
        saved=Schedule.parse(COURSES,monday);
        BellSchedule bells=BellSchedule.suggested(monday);
        Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
        for(Schedule.Row row:saved.rows)times.put(row.id,bells.at(row));
        selected=saved.chooseByDate(times.keySet(),times,20);
        assertEquals(2,store.inspect(saved,selected).added);
        assertTrue(store.write(monday,selected).startsWith("新增 2 次"));
        assertEquals(2,store.inspect(saved,selected).same);
    }

    @Test public void changingOneOfTwoRemindersBetweenReviewAndSave() throws Exception {
        long eventId=store.agenda().all.get(0).id;
        String event=Reminders.EVENT_ID+"=?";
        String[] args={Long.toString(eventId)};
        ContentValues extra=new ContentValues();
        extra.put(Reminders.EVENT_ID,eventId);
        extra.put(Reminders.MINUTES,30);
        extra.put(Reminders.METHOD,Reminders.METHOD_ALERT);
        assertNotNull(db.insert(Reminders.CONTENT_URI,extra));
        CalendarStore.Plan plan=store.inspect(saved,selected);
        assertEquals(2,plan.same);
        CalendarStore.Entry old=plan.before.get(CalendarStore.PREFIX+selected.get(0).id);
        assertEquals(Arrays.asList(20,30),old.alerts);
        int toChange=20;
        ContentValues edit=new ContentValues();
        edit.put(Reminders.MINUTES,60);
        assertEquals(1,db.update(Reminders.CONTENT_URI,edit,event+" AND "+Reminders.MINUTES+"="+toChange,args));
        CalendarStore.Plan revised=store.inspect(saved,selected);
        CalendarStore.Entry now=revised.before.get(CalendarStore.PREFIX+selected.get(0).id);
        assertFalse(old.unchanged(now));
        assertThrows(IllegalStateException.class,()->store.write(monday,selected,plan));
        assertEquals(Arrays.asList(30,60),now.alerts);
        assertEquals(1,store.alertChanges(monday,10,0).size());
        List<Schedule.Event> moved=new ArrayList<>(selected);
        moved.set(0,new Schedule.Event(selected.get(0),"新教室"));
        store.write(monday,moved,revised);
        assertEquals(now.alerts,store.inspect(saved,moved).before.get(CalendarStore.PREFIX+selected.get(0).id).alerts);
    }

    @Test public void calendarReviewCountsOnlyNewLessonsAndRequiresConfirmation()throws Exception{
        store.removeOne(store.agenda().all.get(0));
        long kept=store.agenda().all.get(0).id;
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);read(a,COURSES,monday);
            tap(a.ui.panel,"写入日历");
            assertEquals(1,store.agenda().all.size());
            tap(a.ui.panel,"写入 2 次课");
            if(!BellSchedule.suggested(monday).published())answer(DialogInterface.BUTTON_POSITIVE);
            flush(a);
            View review=org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertNotNull(find(review,"写入 1 次课？"));
            assertEquals(1,store.agenda().all.size());
            tap(review,"写入日历");flush(a);
            assertEquals(2,store.agenda().all.size());
            assertEquals(kept,store.agenda().all.get(1).id);
            answer(DialogInterface.BUTTON_NEGATIVE);
            tap(a.ui.panel,"写入日历");tap(a.ui.panel,"写入 2 次课");flush(a);
            assertNotNull(find(org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView(),"所选课次已是最新"));
            answer(DialogInterface.BUTTON_POSITIVE);
            assertEquals(2,store.agenda().all.size());
        }
    }
    @Test public void calendarDefaultAndExistingReminderSyncAreIndependent()throws Exception{
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            read(a,COURSES,monday);
            tap(a.ui.panel,"设置");
            tap(a.ui.panel,"新课程提醒");
            select("提前 10 分钟");
            assertEquals(10,new org.json.JSONObject(a.getSharedPreferences("options",0).getString("options","{}")).getInt("reminder"));
            assertEquals(2,store.alertChanges(monday,10,0).size()); // changing the default did not change the provider
            tap(a.ui.panel,"更新已有课程的提醒");flush(a);
            answer(DialogInterface.BUTTON_NEGATIVE);flush(a);
            assertEquals(2,store.alertChanges(monday,10,0).size());
            tap(a.ui.panel,"更新已有课程的提醒");flush(a);
            answer(DialogInterface.BUTTON_POSITIVE);flush(a);
            assertEquals(0,store.alertChanges(monday,10,0).size());
            assertEquals(2,store.agenda().all.size()); // no duplicate events
        }
    }

    @Test public void manualEventKeepsVisibleCalendarCourses() throws Exception {
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            assertTrue(a.calendarAccess());
            assertFalse(a.hasCopy());
            assertEquals(2,a.ui.book.all.size());
            Agenda.Item row=a.ui.book.all.get(0);
            assertTrue(row.id>0);
            assertNotNull(a.ui.overlap("manual:midterm",row.start,row.end));
            PlannerStore.save(a,new Planner.Edit("manual:midterm",Planner.MID,"期中考试","302","",row.start,row.end,15));
            a.ui.itemChanged(row.date);
            assertEquals(3,a.ui.book.all.size());
            assertEquals("期中考试",a.ui.book.all.get(0).title);
            assertEquals(2,store.agenda().all.size());
            tap(a.ui.panel,"设置");
            tap(a.ui.panel,"查看已写入的课程");
            flush(a);
            assertEquals(2,a.ui.book.all.size());
            assertTrue(a.ui.book.all.get(0).id>0);
            assertEquals("英语",a.ui.book.all.get(0).title);
        }
    }

    @Test public void calendarOnClearAndReopen() throws Exception {
        app.getSharedPreferences("local_course",0).edit()
            .putString("copy",LocalTimetable.encode(saved)).putBoolean("pending",false)
            .putStringSet("enabled",new HashSet<>(Arrays.asList("91234567","91234569"))).commit();
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            View panel=a.ui.panel;
            assertTrue(a.calendarAccess());
            assertEquals(2,a.ui.book.all.size());
            tap(panel,"写入日历");
            tap(panel,"返回");
            assertEquals(2,a.ui.book.all.size());
            assertTrue(a.ui.book.all.stream().allMatch(x -> x.id<0));
            tap(panel,"设置");
            tap(panel,"清除本机课表");
            answer(DialogInterface.BUTTON_POSITIVE);
            flush(a);
            assertFalse(a.hasCopy());
            assertEquals(2,store.agenda().all.size());
            assertEquals(2,a.ui.book.all.size());
            ctrl.pause().resume();
            flush(a);
            assertEquals(2,a.ui.book.all.size());
        }
    }

    @Test public void renameUsesTheExistingCalendarAndPreservesPersonalNames()throws Exception{
        Map<String,Long> ids=store.owned(monday);
        for(String name:new String[]{"课序 · 安师大","自己命名的日历"}){
            ContentValues change=new ContentValues();
            change.put(Calendars.CALENDAR_DISPLAY_NAME,name);
            assertEquals(1,db.update(Calendars.CONTENT_URI,change,null,null));
            CalendarStore.Plan before=store.inspect(saved,selected);
            assertEquals(2,before.same);
            try(Cursor c=db.query(Calendars.CONTENT_URI,new String[]{Calendars.CALENDAR_DISPLAY_NAME},null,null,null)){
                assertTrue(c.moveToFirst());assertEquals(name,c.getString(0));
            }
            store.write(monday,selected,before);
            assertEquals(ids,store.owned(monday));
            try(Cursor c=db.query(Calendars.CONTENT_URI,new String[]{Calendars.CALENDAR_DISPLAY_NAME},null,null,null)){
                assertEquals(1,c.getCount());assertTrue(c.moveToFirst());
                assertEquals(name.startsWith("课序")?"AHNU-class · 安师大":name,c.getString(0));
            }
        }
    }
    @Test public void manualWritesAreIndependentAndIdempotent()throws Exception{
        Planner.Settings settings=new Planner.Settings();
        long start=selected.get(0).start;
        for(String type:new String[]{Planner.MID,Planner.FINAL,Planner.MAKEUP,Planner.NOTE}){
            String key="manual:"+UUID.randomUUID();
            settings.edits.put(key,new Planner.Edit(key,type,"代数","201","备忘",start,start+3600000,15));
            Planner plan=new Planner(null,BellSchedule.suggested(monday),Collections.emptyMap(),settings);
            Schedule.Event event=plan.byKey.get(key).calendarEvent(true,true);
            store.writeManual(event,store.inspectManual(event));
            CalendarStore.Plan first=store.inspectManual(event);
            assertEquals(1,first.same);
            CalendarStore.Entry row=first.before.values().iterator().next();
            assertEquals("备忘",row.description);
            assertEquals(Collections.singletonList(15),row.alerts);
            store.writeManual(event,first);
            Schedule.Event revised=new Schedule.Event(event,"306");
            store.writeManual(revised,store.inspectManual(revised));
            CalendarStore.Entry updated=store.inspectManual(revised).before.values().iterator().next();
            assertEquals(row.id,updated.id);assertEquals("306",updated.place);
            assertEquals(row.alerts,updated.alerts);
            assertEquals(2,store.owned(monday).size());
        }
        store.remove(monday,store.owned(monday));
        assertTrue(store.agenda().all.isEmpty());
        try(Cursor all=db.query(Events.CONTENT_URI,new String[]{Events._ID},null,null,null)){
            assertEquals(4,all.getCount());
        }
    }
    @Test public void explicitAlertUpdateRejectsStaleReview()throws Exception{
        Map<String,CalendarStore.Entry> pending=store.alertChanges(monday,5,0);
        assertEquals(2,pending.size());
        assertEquals(2,store.updateAlerts(monday,store.alertChanges(monday,10,0),10,0));
        assertThrows(IllegalStateException.class,()->store.updateAlerts(monday,pending,5,0));
        assertTrue(store.alertChanges(monday,10,0).isEmpty());
    }
}
