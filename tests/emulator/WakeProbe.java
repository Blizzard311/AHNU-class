package ahnu.timetable;

import android.app.*;
import android.os.*;
import android.content.*;
import java.time.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Use only on an empty SDK emulator. Move a fake period, never the device clock. */
public final class WakeProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private void await(BooleanSupplier f,int seconds,String label)throws Exception{
        long stop=SystemClock.elapsedRealtime()+seconds*1000L;
        do{if(f.getAsBoolean())return;Thread.sleep(200);}while(SystemClock.elapsedRealtime()<stop);
        throw new AssertionError(label);
    }
    @Override public void onStart(){
        Bundle result=new Bundle();int code=Activity.RESULT_CANCELED;
        try{
            if(!Build.FINGERPRINT.contains("sdk_"))throw new AssertionError("SDK only");
            Context c=getTargetContext();
            if(!Alerts.exact(c)||!Alerts.enabled(c,Alerts.WAKE))throw new AssertionError("grant alert access");
            SharedPreferences course=c.getSharedPreferences("local_course",0),opts=c.getSharedPreferences("options",0);
            if(course.contains("copy")||!PlannerStore.settings(c).edits.isEmpty())throw new AssertionError("empty emulator data required");
            MainActivity a=(MainActivity)startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            LocalDateTime now=LocalDateTime.now(Schedule.CHINA);
            LocalDateTime when=now.plusSeconds(95).withSecond(0).withNano(0);
            LocalDate day=when.toLocalDate();
            LocalTime fake=when.toLocalTime().plusMinutes(1);
            if(fake.getHour()==23&&fake.getMinute()>40)throw new AssertionError("too near midnight");
            Schedule s=Schedule.parse("模拟起床课\n98114567公共基础课程\n总课时(4)已安排课时(4)\n授课教师：周老师\n示例班 1~2周 周"+
                "一二三四五六日".charAt(day.getDayOfWeek().getValue()-1)+" 第一节~第二节 赭山校区 教学楼1206 周老师",Agenda.monday(day));
            String key=BellSchedule.suggested(s.monday).key(s.rows.get(0));
            JSONObject clocks=MainActivity.json(key,NativeScreen.pair(fake.toString(),fake.plusMinutes(10).toString()));
            opts.edit().putString("options",MainActivity.json("overrides",clocks).toString()).commit();
            course.edit().putString("copy",LocalTimetable.encode(s)).commit();
            PlannerStore.wake(c,true,"1");
            AlarmManager alarms=c.getSystemService(AlarmManager.class);
            long at=Planner.millis(day,when.toLocalTime());
            await(()->alarms.getNextAlarmClock()!=null&&alarms.getNextAlarmClock().getTriggerTime()==at,10,"registered alarm");
            runOnMainSync(()->a.moveTaskToBack(true));
            Bundle b=new Bundle();b.putString("scheduled",when.toString());sendStatus(1,b);
            await(()->WakeService.ringing,115,"AlarmClock -> background service -> audio");
            if(System.currentTimeMillis()<at-1500)throw new AssertionError("early");
            result.putLong("delay_ms",System.currentTimeMillis()-at);
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            await(()->Arrays.stream(nm.getActiveNotifications()).anyMatch(r->r.getId()==71),10,"ongoing notification");
            for(android.service.notification.StatusBarNotification r:nm.getActiveNotifications())if(r.getId()==71)
                r.getNotification().actions[0].actionIntent.send();
            await(()->!WakeService.ringing,8,"stop action");
            await(()->alarms.getNextAlarmClock()!=null&&alarms.getNextAlarmClock().getTriggerTime()>at,12,"next alarm after wake");
            PlannerStore.wake(c,true,"off");
            await(()->alarms.getNextAlarmClock()==null,12,"off cancels alarm");
            opts.edit().clear().commit();course.edit().clear().commit();
            result.putString("status","PASS alarm, background service, media start, stop action, rearm, disable");
            code=Activity.RESULT_OK;
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finish(code,result);
    }
}
