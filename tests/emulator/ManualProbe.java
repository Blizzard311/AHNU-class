package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Calendars;
import android.database.Cursor;
import java.time.*;
import java.util.*;

/** Runs against the Android calendar provider on a disposable, offline SDK emulator. */
public final class ManualProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            check(Build.FINGERPRINT.contains("sdk_")&&c.getPackageName().endsWith(".dev"),"SDK debug only");
            CalendarStore store=new CalendarStore(c);
            LocalDate first=Agenda.monday(LocalDate.now(Schedule.CHINA)).plusWeeks(2);
            long start=Planner.millis(first,LocalTime.of(9,0));
            int lessons=store.agenda().all.size();
            for(String type:new String[]{Planner.MAKEUP,Planner.MID,Planner.FINAL,Planner.NOTE}){
                String key="manual:"+UUID.randomUUID();
                Planner.Settings settings=new Planner.Settings();
                settings.edits.put(key,new Planner.Edit(key,type,"离线日程测试","201","私密备注",start,start+3600000,15));
                Planner plan=new Planner(null,BellSchedule.suggested(first),Collections.emptyMap(),settings);
                Planner.Entry entry=plan.byKey.get(key);
                boolean include=type.equals(Planner.MID),alarm=!type.equals(Planner.NOTE);
                Schedule.Event original=entry.calendarEvent(include,alarm);
                CalendarStore.Plan empty=store.inspectManual(original);
                check(empty.added==1&&empty.before.isEmpty(),"new item");
                try{
                    store.writeManual(original,empty);
                    try(Cursor calendar=store.resolver.query(Calendars.CONTENT_URI,
                            new String[]{Calendars.CALENDAR_DISPLAY_NAME},
                            Calendars.ACCOUNT_NAME+"=? AND "+Calendars.NAME+"=?",
                            new String[]{store.owner,store.calendarKey},null)){
                        check(calendar!=null&&calendar.getCount()==1&&calendar.moveToFirst(),"one local calendar");
                        check(CalendarStore.LABEL.equals(calendar.getString(0)),"calendar label on clean or migrated SDK");
                    }
                    CalendarStore.Plan preview=store.inspectManual(original);
                    check(preview.same==1&&preview.before.size()==1,"read back after insert");
                    CalendarStore.Entry row=preview.before.values().iterator().next();
                    check(include==String.valueOf(row.description).contains("私密备注"),"note opt-in");
                    check(row.hasAlert(alarm?15:-1),"calendar reminder");
                    store.writeManual(original,preview);
                    Schedule.Event changed=new Schedule.Event(entry.calendarEvent(include,!alarm),"306");
                    store.writeManual(changed,store.inspectManual(changed));
                    CalendarStore.Plan actual=store.inspectManual(changed);
                    check(actual.same==1&&actual.before.size()==1,"one row after retry");
                    CalendarStore.Entry updated=actual.before.values().iterator().next();
                    check(updated.id==row.id&&"306".equals(updated.place)&&updated.alerts.equals(row.alerts),"preserved id and alarms");
                    try{store.writeManual(original,preview);throw new AssertionError("accepted stale calendar");}
                    catch(IllegalStateException expected){check(expected.getMessage().contains("变化"),"rejected stale preview");}
                    check(store.agenda().all.size()==lessons,"lesson records isolated");
                }finally{
                    String tag="kexu://manual/"+Uri.encode(key);
                    store.resolver.delete(Events.CONTENT_URI,Events.CUSTOM_APP_PACKAGE+"=? AND "+Events.CUSTOM_APP_URI+"=?",
                        new String[]{c.getPackageName(),tag});
                    check(store.inspectManual(original).before.isEmpty(),"test cleanup");
                }
            }
            Alerts.channels(c);
            check(Alerts.enabled(c,Alerts.MANUAL),"grant notification permission");
            NotificationChannel channel=c.getSystemService(NotificationManager.class).getNotificationChannel(Alerts.active(c,Alerts.MANUAL));
            check(channel.getSound()!=null&&channel.shouldVibrate()&&channel.getImportance()>=NotificationManager.IMPORTANCE_DEFAULT,"sound and vibration");
            Alerts.test(c,Alerts.MANUAL);
            result.putString("status","PASS AHNU-class calendar, four event types, notes, alarms, room changes, repeat writes, stale preview, notification channel");
            code=Activity.RESULT_OK;
        }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}
        finish(code,result);
    }
}
