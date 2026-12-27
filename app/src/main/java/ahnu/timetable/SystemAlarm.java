package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.provider.AlarmClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Explicit one-off handoff only. Android's alarm intent cannot encode a one-off date. */
final class SystemAlarm {
    private SystemAlarm(){}
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA);
    private static final DateTimeFormatter DAY=DateTimeFormatter.ofPattern("M 月 d 日  E",Locale.CHINA);
    static Intent request(long at,long now,ZoneId zone,String label){
        if(!Planner.nextClockOccurrence(at,now,zone))return null;
        LocalTime time=Instant.ofEpochMilli(at).atZone(zone).toLocalTime();
        return new Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR,time.getHour()).putExtra(AlarmClock.EXTRA_MINUTES,time.getMinute())
            .putExtra(AlarmClock.EXTRA_MESSAGE,label).putExtra(AlarmClock.EXTRA_VIBRATE,true)
            .putExtra(AlarmClock.EXTRA_SKIP_UI,false);
    }
    private static String localWhen(long at,ZoneId zone){
        return Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("M 月 d 日 HH:mm",Locale.CHINA));
    }
    static String actionCaption(long at,long now,ZoneId zone,String directLabel){
        return (Planner.nextClockOccurrence(at,now,zone)?directLabel:"打开时钟，手动选日期")+" · "+localWhen(at,zone);
    }
    static String actionDiagnostic(Context c,boolean create){
        String action=create?AlarmClock.ACTION_SET_ALARM:AlarmClock.ACTION_SHOW_ALARMS;
        boolean detected=false;
        try{
            detected=c.getPackageManager().resolveActivity(new Intent(action),PackageManager.MATCH_DEFAULT_ONLY)!=null;
        }catch(RuntimeException ignored){}
        if(create)return detected?"将尝试在时钟里填好时间":"若时间没有自动填好，请手动添加";
        return detected?"仅打开时钟，需手动添加":"仅打开时钟。若未跳转，请从桌面进入";
    }
    static AlarmManager.AlarmClockInfo next(Context c){
        try{return c.getSystemService(AlarmManager.class).getNextAlarmClock();}
        catch(SecurityException ignored){return null;}
    }
    static String day(ZonedDateTime target){
        LocalDate date=target.toLocalDate(),today=LocalDate.now(target.getZone());
        String relative=date.equals(today)?"今天  ":date.equals(today.plusDays(1))?"明天  ":"";
        return relative+DAY.format(target);
    }
    static void open(MainActivity a,View source){
        ClockLauncher launcher=new ClockLauncher(a);
        if(!launcher.open(false)){
            unavailable(a);return;
        }
        // A few vendor activities accept SHOW_ALARMS but immediately finish.
        source.postDelayed(()->{
            if(!source.isAttachedToWindow()||a.isFinishing()||a.isDestroyed()||!a.hasWindowFocus())return;
            new AlertDialog.Builder(a).setTitle("没有打开时钟？")
                .setMessage("可以尝试从手机的时钟应用入口打开，再选择「闹钟」。")
                .setNegativeButton("关闭",null).setPositiveButton("直接打开",(d,w)->{
                    if(!launcher.open(true))unavailable(a);
                }).show();
        },1800);
    }
    private static void unavailable(MainActivity a){
        new AlertDialog.Builder(a).setTitle("请从桌面打开时钟")
            .setMessage("手机没有提供可用的时钟入口。请检查自带时钟是否已启用，或在桌面打开「时钟 → 闹钟」。")
            .setPositiveButton("知道了",null).show();
    }
    static void pick(MainActivity a){
        pick(a,null,LocalTime.of(7,0),"AHNU-class");
    }
    private static void pick(MainActivity a,LocalDate day,LocalTime initial,String label){
        ZoneId zone=ZoneId.systemDefault();
        TimePickerDialog picker=new TimePickerDialog(a,(v,h,m)->{
            if(!zone.equals(ZoneId.systemDefault())){say(a,"手机时区已变化，请重新选择时间");return;}
            LocalTime time=LocalTime.of(h,m);
            ZonedDateTime now=ZonedDateTime.now(zone);
            LocalDate date=day==null?now.toLocalDate():day;
            LocalDateTime target=date.atTime(time);
            if(day==null&&!target.isAfter(now.toLocalDateTime()))target=target.plusDays(1);
            if(zone.getRules().getValidOffsets(target).size()!=1){
                say(a,"该时刻遇到夏令时切换，请在手机时钟中核对");return;
            }
            confirm(a,target.atZone(zone).toInstant().toEpochMilli(),label,day==null?Kind.FREE:Kind.EVENT);
        },initial.getHour(),initial.getMinute(),true);
        picker.setTitle(day==null?"一次性闹钟 · 手机当地时间":"更改 "+day.getMonthValue()+" 月 "+day.getDayOfMonth()+" 日的闹钟");
        picker.show();
    }
    private static TextView line(MainActivity a,String value,int size,int color,boolean bold){
        TextView t=new TextView(a);
        t.setText(value);t.setTextColor(color);t.setTextSize(size);
        t.setGravity(Gravity.CENTER);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private enum Kind { FREE, EVENT, WAKE }
    static void confirm(MainActivity a,long at,String label){
        confirm(a,at,label,Kind.EVENT);
    }
    static void confirmWake(MainActivity a,long at,String label){
        confirm(a,at,label,Kind.WAKE);
    }
    private static void confirm(MainActivity a,long at,String label,Kind kind){
        ZoneId zone=ZoneId.systemDefault();
        ZonedDateTime target=Instant.ofEpochMilli(at).atZone(zone);
        long now=System.currentTimeMillis();
        boolean expired=at<=now;
        boolean wake=kind==Kind.WAKE;
        boolean direct=Planner.nextClockOccurrence(at,now,zone);
        boolean retry=direct&&PlannerStore.clockRequestWasSent(a,at);
        String info=expired?"这个时间已过，请重新选时间。":
            retry?"之前尝试过设置这个时间。请先查看时钟，确认没有相同闹钟后再试。":
            direct?"请在时钟里核对时间，确认闹钟已开启并保存。":
                "请在时钟里手动选这一天，或临近当天再设，避免提前响铃。";
        if(wake)info+="\n应用自动响铃已关闭。";
        else if(a.ui.wakeRequested())info+="\n应用自动响铃仍开启，请留意重复闹钟。";
        LinearLayout content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(a.getResources().getDisplayMetrics().density*20);
        content.setPadding(pad,pad/2,pad,pad/2);
        content.addView(line(a,TIME.format(target),38,a.ui.accent,true));
        content.addView(line(a,day(target)+" · 手机时间",14,a.ui.ink,true));
        TextView item=line(a,label,15,a.ui.ink,false);
        item.setPadding(0,pad/2,0,0);content.addView(item);
        TextView status=line(a,info,14,a.ui.muted,false);
        status.setPadding(0,pad/2,0,0);status.setGravity(Gravity.START);
        content.addView(status);
        TextView diagnostic=line(a,expired?"":actionDiagnostic(a,direct),12,a.ui.muted,false);
        diagnostic.setPadding(0,pad/2,0,0);content.addView(diagnostic);
        ScrollView viewport=new ScrollView(a);viewport.addView(content);
        String title=retry?"核对或重试闹钟":direct?"设置系统闹钟":"核对闹钟时间";
        String primary=expired?"重新选择":retry?"确认重试":direct?"前往时钟":"手动设置";
        String secondary=expired?null:retry?"先核对":wake?"应用响铃":"改时间";
        AlertDialog d=new AlertDialog.Builder(a).setTitle(title)
            .setView(viewport).setPositiveButton(primary,null)
            .setNeutralButton(secondary,null).setNegativeButton("取消",null).show();
        Button send=d.getButton(DialogInterface.BUTTON_POSITIVE);
        Button other=d.getButton(DialogInterface.BUTTON_NEUTRAL);
        Runnable edit=()->{
            d.dismiss();
            pick(a,expired||kind==Kind.FREE?null:target.toLocalDate(),target.toLocalTime(),label);
        };
        ClockLauncher launcher=new ClockLauncher(a);
        if(other!=null&&!expired)other.setOnClickListener(v->{
            if(retry){
                if(!launcher.open(true))status.setText("请从桌面进入「时钟 → 闹钟」，先核对是否已有这次闹钟。");
                return;
            }
            if(wake){d.dismiss();a.ui.offerAppWakeMode();return;}
            edit.run();
        });
        send.setOnClickListener(v->{
            if(expired){edit.run();return;}
            if(wake&&!PlannerStore.systemClock(a)){
                d.dismiss();say(a,"响铃方式已变化，请重新核对");return;
            }
            long click=System.currentTimeMillis();
            Intent intent=request(at,click,zone,label);
            // A stale dialog must never send an alarm for a different occurrence.
            if(!zone.equals(ZoneId.systemDefault())||at<=click||direct!=(intent!=null)
                    ||direct&&!retry&&PlannerStore.clockRequestWasSent(a,at)){
                d.dismiss();confirm(a,at,label,kind);return;
            }
            ClockLauncher.Result result=direct?launcher.send(intent):
                launcher.open(false)?ClockLauncher.Result.OPENED:ClockLauncher.Result.UNAVAILABLE;
            if(result==ClockLauncher.Result.REQUESTED){
                PlannerStore.clockRequestSent(a,at,click);
                a.ui.permissionsChanged();
            }
            diagnostic.setVisibility(View.GONE);
            afterLaunch(a,d,status,target,wake,launcher,result);
        });
    }
    // Keep the target on screen even if Android accepts the intent but never changes apps.
    // A second tap opens the clock only. Creating another alarm needs explicit confirmation.
    private static void afterLaunch(MainActivity a,AlertDialog d,TextView status,ZonedDateTime target,
                                    boolean wake,ClockLauncher launcher,ClockLauncher.Result result){
        long at=target.toInstant().toEpochMilli();
        Button send=d.getButton(DialogInterface.BUTTON_POSITIVE);
        Button other=d.getButton(DialogInterface.BUTTON_NEUTRAL);
        d.setTitle("核对手机闹钟");
        d.getButton(DialogInterface.BUTTON_NEGATIVE).setText("完成");
        String instructions=result==ClockLauncher.Result.REQUESTED?
            "请在时钟里核对并保存。若没有跳转或没看到新增闹钟，点「直接打开」后手动添加。":
            result==ClockLauncher.Result.OPENED?"请在时钟中点「＋」，手动选择上面的日期和时间。":
            "未能打开时钟。请从桌面进入「时钟 → 闹钟」，按上方时间手动添加。";
        status.setText(instructions);
        // Android exposes only the very next alarm, not the whole list or a creation receipt.
        Runnable check=()->{
            if(!d.isShowing()||a.isFinishing()||a.isDestroyed())return;
            AlarmManager.AlarmClockInfo alarm=next(a);
            boolean match=alarm!=null&&alarm.getTriggerTime()==at&&
                (alarm.getShowIntent()==null||!a.getPackageName().equals(alarm.getShowIntent().getCreatorPackage()));
            d.setTitle(match?"下次闹钟时间相符":"核对手机闹钟");
            status.setText(match?"手机报告的下次闹钟与所选时间一致。请核对名称和重复设置，避免重复添加。":instructions);
        };
        ViewTreeObserver.OnWindowFocusChangeListener focus=gained->{if(gained)check.run();};
        status.getViewTreeObserver().addOnWindowFocusChangeListener(focus);
        status.postDelayed(check,1800);
        d.setOnDismissListener(dialog->{
            status.removeCallbacks(check);
            if(status.getViewTreeObserver().isAlive())status.getViewTreeObserver().removeOnWindowFocusChangeListener(focus);
        });
        send.setText("直接打开");
        send.setOnClickListener(button->{
            boolean opened=launcher.open(true);
            status.setText(opened?"请核对闹钟列表。若仍未跳转，请从桌面进入「时钟 → 闹钟」，确认没有这条记录后手动添加。":
                "时钟入口不可用。请检查自带时钟是否启用，或从桌面打开时钟并手动添加。");
        });
        if(wake&&result==ClockLauncher.Result.UNAVAILABLE){
            other.setText("应用响铃");
            other.setOnClickListener(v->{d.dismiss();a.ui.offerAppWakeMode();});
        }else{
            other.setText("复制时间");
            other.setOnClickListener(button->{
                String when=target.toLocalDate()+" "+TIME.format(target);
                a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("闹钟时间",when));
                if(android.os.Build.VERSION.SDK_INT<33)say(a,"已复制闹钟时间");
            });
        }
    }
    private static void say(Context c,String text){Toast.makeText(c,text,Toast.LENGTH_LONG).show();}
}
