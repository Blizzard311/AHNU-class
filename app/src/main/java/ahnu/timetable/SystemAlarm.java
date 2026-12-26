package ahnu.timetable;

import android.app.AlertDialog;
import android.content.*;
import android.provider.AlarmClock;
import android.widget.Toast;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Hand a single, explicitly selected occurrence to the user's Clock app. */
final class SystemAlarm {
    private SystemAlarm(){}
    static Intent request(long at,long now,ZoneId zone,String label){
        if(!Planner.nextClockOccurrence(at,now,zone))return null;
        LocalTime time=Instant.ofEpochMilli(at).atZone(zone).toLocalTime();
        return new Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR,time.getHour()).putExtra(AlarmClock.EXTRA_MINUTES,time.getMinute())
            .putExtra(AlarmClock.EXTRA_MESSAGE,label).putExtra(AlarmClock.EXTRA_VIBRATE,true)
            .putExtra(AlarmClock.EXTRA_SKIP_UI,false);
    }
    static void open(Context c){
        try{c.startActivity(new Intent(AlarmClock.ACTION_SHOW_ALARMS));}
        catch(ActivityNotFoundException|SecurityException e){say(c,"请打开手机自带的「时钟」查看闹钟");}
    }
    private static String localWhen(long at,ZoneId zone){
        return Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("M 月 d 日 HH:mm",Locale.CHINA));
    }
    static String actionCaption(long at,long now,ZoneId zone,String directLabel){
        return (Planner.nextClockOccurrence(at,now,zone)?directLabel:"打开时钟手动核对")+" · "+localWhen(at,zone);
    }
    static void confirm(MainActivity a,long at,String label){confirm(a,at,label,false);}
    static void confirmWake(MainActivity a,long at,String label){confirm(a,at,label,true);}
    private static String wakeStatus(boolean wake){
        return wake?"\n\n应用自动响铃已关闭。若不在时钟中保存，请在「响铃方式」核对后有意切回应用响铃。":"";
    }
    private static void notSent(MainActivity a,boolean wake){
        if(wake)say(a,"未发送本次系统时钟请求；应用自动响铃仍关闭，可在响铃方式中切回");
    }
    private static void send(MainActivity a,long at,ZoneId zone,String label,boolean wake){
        long now=System.currentTimeMillis();
        Intent intent=request(at,now,ZoneId.systemDefault(),label);
        if(intent==null||!zone.equals(ZoneId.systemDefault())||wake&&!PlannerStore.systemClock(a)){
            say(a,"时间或响铃方式已变化，请重新核对"+(wake&&PlannerStore.systemClock(a)?"；应用自动响铃仍关闭":""));return;
        }
        try{
            a.startActivity(intent);
            PlannerStore.clockRequestSent(a,at,now);
            say(a,"已发送请求。请在手机时钟核对日期、启用状态，并在需要时点击保存。");
        }catch(ActivityNotFoundException|SecurityException e){
            AlertDialog.Builder unavailable=new AlertDialog.Builder(a).setTitle("无法直接打开系统闹钟")
                .setMessage("未能向手机时钟发送请求。请在时钟中手动添加 "+localWhen(at,zone)+"，并确认保存与启用。"+wakeStatus(wake))
                .setPositiveButton("打开时钟",(d,w)->open(a)).setNegativeButton("取消",null);
            if(wake)unavailable.setNeutralButton("切回应用响铃",(d,w)->a.ui.offerAppWakeMode());
            unavailable.show();
        }
    }
    private static void confirm(MainActivity a,long at,String label,boolean wake){
        ZoneId zone=ZoneId.systemDefault();
        String when=localWhen(at,zone);
        if(!Planner.nextClockOccurrence(at,System.currentTimeMillis(),zone)){
            AlertDialog.Builder date=new AlertDialog.Builder(a).setTitle("请核对闹钟日期")
                .setMessage("目标为手机当地时间 "+when+"。系统接口不能指定这次闹钟的日期，未发送创建请求。请在支持日期选择的时钟中自行设置并保存，或等日期临近再试。"+wakeStatus(wake))
                .setPositiveButton("打开时钟",(d,w)->open(a)).setNegativeButton("取消",(d,w)->notSent(a,wake))
                .setOnCancelListener(d->notSent(a,wake));
            if(wake)date.setNeutralButton("切回应用响铃",(d,w)->a.ui.offerAppWakeMode());
            date.show();
            return;
        }
        // Android Clock may create immediately or open an editor. A successful
        // startActivity is only a handoff, never proof of a saved alarm.
        if(PlannerStore.clockRequestWasSent(a,at)){
            new AlertDialog.Builder(a).setTitle("先核对是否已设置")
                .setMessage("已向时钟发过 "+when+" 的请求，无法确认是否保存。请先核对相同时刻的闹钟；再次发送可能造成重复。"+wakeStatus(wake))
                .setPositiveButton("打开时钟",(d,w)->open(a))
                .setNeutralButton("再次发送请求",(d,w)->send(a,at,zone,label,wake))
                .setNegativeButton("取消",(d,w)->{if(wake)say(a,"未再次发送，应用自动响铃仍关闭");}).show();
            return;
        }
        AlertDialog.Builder request=new AlertDialog.Builder(a).setTitle("在系统时钟设置闹钟？")
            .setMessage(label+"\n手机当地时间 "+when+"\n\n将发送一次性闹钟请求；请在时钟中核对日期、启用状态，若出现编辑界面请点保存。已有同一时刻的闹钟无需重复设置。"+wakeStatus(wake))
            .setNegativeButton("取消",(d,w)->notSent(a,wake))
            .setPositiveButton("前往时钟",(d,w)->send(a,at,zone,label,wake))
            .setOnCancelListener(d->notSent(a,wake));
        if(wake)request.setNeutralButton("切回应用响铃",(d,w)->a.ui.offerAppWakeMode());
        request.show();
    }
    private static void say(Context c,String text){Toast.makeText(c,text,Toast.LENGTH_LONG).show();}
}
