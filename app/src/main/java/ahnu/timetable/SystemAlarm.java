package ahnu.timetable;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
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
    static void openForManual(Context c,long at){
        say(c,"本次只打开时钟，不创建闹钟。请自行核对 "+localWhen(at,ZoneId.systemDefault())+" 并保存。");
        open(c);
    }
    private static String localWhen(long at,ZoneId zone){
        return Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("M 月 d 日 HH:mm",Locale.CHINA));
    }
    static String actionCaption(long at,long now,ZoneId zone,String directLabel){
        return (Planner.nextClockOccurrence(at,now,zone)?directLabel:"打开时钟手动核对（仅打开）")+" · "+localWhen(at,zone);
    }
    static String actionDiagnostic(Context c,boolean create){
        String action=create?AlarmClock.ACTION_SET_ALARM:AlarmClock.ACTION_SHOW_ALARMS;
        boolean detected=false;
        try{
            detected=c.getPackageManager().resolveActivity(new Intent(action),PackageManager.MATCH_DEFAULT_ONLY)!=null;
        }catch(RuntimeException ignored){}
        return (create?"本次动作：提交创建请求（SET_ALARM）":"本次动作：仅打开时钟（SHOW_ALARMS）")+
            "\n兼容时钟："+(detected?"已探测到接收应用":"未探测到接收应用，实际以系统打开结果为准");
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
            say(a,"已发出 SET_ALARM 创建请求；没有系统保存回执，请在时钟核对启用状态及日期，需要时点击保存。");
        }catch(ActivityNotFoundException|SecurityException e){
            AlertDialog.Builder unavailable=new AlertDialog.Builder(a).setTitle("无法直接打开系统闹钟")
                .setMessage("未能发出 SET_ALARM 创建请求。请在时钟中手动添加 "+localWhen(at,zone)+"，并确认保存与启用。"+wakeStatus(wake))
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
                .setMessage("目标为手机当地时间 "+when+"。系统接口无法安全表示这次日期，未发送创建请求。\n"+actionDiagnostic(a,false)+"\n\n请在支持日期选择的时钟中自行设置并保存，或等日期临近再试。"+wakeStatus(wake))
                .setPositiveButton("打开时钟",(d,w)->openForManual(a,at)).setNegativeButton("取消",(d,w)->notSent(a,wake))
                .setOnCancelListener(d->notSent(a,wake));
            if(wake)date.setNeutralButton("切回应用响铃",(d,w)->a.ui.offerAppWakeMode());
            date.show();
            return;
        }
        // Android Clock may create immediately or open an editor. A successful
        // startActivity is only a handoff, never proof of a saved alarm.
        if(PlannerStore.clockRequestWasSent(a,at)){
            new AlertDialog.Builder(a).setTitle("已发送过请求，核对或重试")
                .setMessage("上次已向时钟提交 "+when+" 的创建请求，但 Android 没有通用保存回执。如果时钟里已有这次启用的正确闹钟，不要重复创建；若确认没有，可立即重试。\n"+actionDiagnostic(a,true)+wakeStatus(wake))
                .setPositiveButton("确认没有，重试创建",(d,w)->send(a,at,zone,label,wake))
                .setNeutralButton("先查看时钟",(d,w)->open(a))
                .setNegativeButton("已有或稍后",(d,w)->{if(wake)say(a,"未再次发送，应用自动响铃仍关闭");}).show();
            return;
        }
        AlertDialog.Builder request=new AlertDialog.Builder(a).setTitle("在系统时钟设置闹钟？")
            .setMessage(label+"\n手机当地时间 "+when+"\n"+actionDiagnostic(a,true)+"\n\n将发送一次性闹钟请求；请在时钟中核对日期、启用状态，若出现编辑界面请点保存。已有同一时刻的闹钟无需重复设置。"+wakeStatus(wake))
            .setNegativeButton("取消",(d,w)->notSent(a,wake))
            .setPositiveButton("前往时钟",(d,w)->send(a,at,zone,label,wake))
            .setOnCancelListener(d->notSent(a,wake));
        if(wake)request.setNeutralButton("切回应用响铃",(d,w)->a.ui.offerAppWakeMode());
        request.show();
    }
    private static void say(Context c,String text){Toast.makeText(c,text,Toast.LENGTH_LONG).show();}
}
