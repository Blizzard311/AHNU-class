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
    static void confirm(MainActivity a,long at,String label){
        ZoneId zone=ZoneId.systemDefault();
        String when=localWhen(at,zone);
        if(!Planner.nextClockOccurrence(at,System.currentTimeMillis(),zone)){
            new AlertDialog.Builder(a).setTitle("请核对闹钟日期")
                .setMessage("目标为手机当地时间 "+when+"。系统时钟只能接收时分，现在设置可能响错日期。请稍后再试，或自行选择日期。")
                .setPositiveButton("打开时钟",(d,w)->open(a)).setNegativeButton("取消",null).show();
            return;
        }
        new AlertDialog.Builder(a).setTitle("在系统时钟设置闹钟？")
            .setMessage(label+"\n手机当地时间 "+when+"\n\n请在时钟中确认一次性闹钟。课表变动后请自行修改，避免重复设置。")
            .setNegativeButton("取消",null).setPositiveButton("前往时钟",(d,w)->{
                Intent intent=request(at,System.currentTimeMillis(),ZoneId.systemDefault(),label);
                if(intent==null||!zone.equals(ZoneId.systemDefault())){say(a,"时间已变化，请重新核对");return;}
                try{a.startActivity(intent);}
                catch(ActivityNotFoundException|SecurityException e){say(a,"此设备不支持直接设置，请手动添加 "+when+" 的闹钟");}
            }).show();
    }
    private static void say(Context c,String text){Toast.makeText(c,text,Toast.LENGTH_LONG).show();}
}
