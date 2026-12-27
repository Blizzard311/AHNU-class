package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.os.Build;
import java.util.*;
import java.util.concurrent.*;

/** Only the next instant in each queue is registered. Dispatch uses a fresh local snapshot. */
public final class Alerts extends BroadcastReceiver {
    static final String LESSON="lesson", MANUAL="manual_reminders", WAKE="wake";
    static final String[] MODES={"响铃并振动","仅响铃","仅振动","静音"};
    private static final String SHOW="ahnu.timetable.SHOW";
    static final int FLAGS=PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();

    static boolean exact(Context c){
        return Build.VERSION.SDK_INT<31||c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }
    private static SharedPreferences modes(Context c){return c.getSharedPreferences("notification_modes",Context.MODE_PRIVATE);}
    private static int savedMode(Context c,String kind){
        int mode=modes(c).getInt(kind,-1);
        return mode>=0&&mode<MODES.length?mode:-1;
    }
    static int requestedMode(Context c,String kind){
        int mode=savedMode(c,kind);
        return mode<0?0:mode;
    }
    static String active(Context c,String kind){
        if(WAKE.equals(kind))return kind;
        int mode=savedMode(c,kind);
        return mode<0?kind:kind+"_mode_"+mode;
    }
    // Android keeps the user's sound, vibration and importance choices for each
    // existing channel. Only a user-initiated mode change selects another one.
    private static void reminderChannel(Context c,NotificationManager n,String kind,String label){
        String id=active(c,kind);
        if(n.getNotificationChannel(id)!=null)return;
        int mode=savedMode(c,kind);
        boolean sound=mode<=1,vibrate=mode<=0||mode==2;
        NotificationChannel channel=new NotificationChannel(id,mode<0?label:label+" · "+MODES[mode],
            mode==3?NotificationManager.IMPORTANCE_LOW:NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(sound?RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION):null,
            new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
        if(vibrate)channel.setVibrationPattern(new long[]{0,300,150,350});
        channel.enableVibration(vibrate);
        try{n.createNotificationChannel(channel);}catch(SecurityException|IllegalArgumentException unavailable){
            // The preference is still saved. A missing channel will be shown as
            // unavailable rather than claiming that it was successfully configured.
        }
    }
    static void channels(Context c){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        reminderChannel(c,n,LESSON,"课程提醒");
        reminderChannel(c,n,MANUAL,"补课、考试与手动提醒");
        if(n.getNotificationChannel(WAKE)==null){
            NotificationChannel ch=new NotificationChannel(WAKE,"起床闹钟",NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null,null);
            try{n.createNotificationChannel(ch);}
            catch(SecurityException|IllegalArgumentException ignored){
                // A rejected wake channel must not block the user's system clock or regular notifications.
            }
        }
    }
    static boolean enabled(Context c,String channel){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        NotificationChannel ch=n.getNotificationChannel(active(c,channel));
        return n.areNotificationsEnabled()&&ch!=null&&ch.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    static boolean setMode(Context c,String kind,int mode){
        if(!(MANUAL.equals(kind)||LESSON.equals(kind))||mode<0||mode>=MODES.length)return false;
        // Persist the preference before the UI reports it saved; the OS retains
        // authority over the sound, vibration and importance of existing channels.
        if(!modes(c).edit().putInt(kind,mode).commit())return false;
        channels(c);
        refresh(c);
        return true;
    }
    private static int actualMode(NotificationChannel ch){
        if(ch==null)return -1;
        if(ch.getImportance()<NotificationManager.IMPORTANCE_DEFAULT)return 3;
        return (ch.getSound()==null?2:0)+(ch.shouldVibrate()?0:1);
    }
    static int actualMode(Context c,String kind){
        return actualMode(c.getSystemService(NotificationManager.class).getNotificationChannel(active(c,kind)));
    }
    /** A selected mode is local preference; the effective channel belongs to Android. */
    static final class ModeStatus {
        final int requested,actual,importance;
        final boolean notificationsEnabled,channelPresent,doNotDisturb;
        ModeStatus(int request,NotificationChannel ch,boolean enabled,boolean dnd){
            requested=request;
            actual=actualMode(ch);
            importance=ch==null?NotificationManager.IMPORTANCE_NONE:ch.getImportance();
            notificationsEnabled=enabled;
            channelPresent=ch!=null;
            doNotDisturb=dnd;
        }
        boolean canNotify(){return notificationsEnabled&&channelPresent&&importance!=NotificationManager.IMPORTANCE_NONE;}
        boolean needsSettings(){return !canNotify()||requested!=actual;}
        String choice(){return MODES[requested];}
        String systemState(){
            String state=!notificationsEnabled?"应用通知未开启":!channelPresent?"通知类别尚未就绪":
                importance==NotificationManager.IMPORTANCE_NONE?"通知类别已关闭":
                MODES[actual]+(importance<NotificationManager.IMPORTANCE_DEFAULT?"（提醒级别低）":"");
            return "手机设置 · "+state+(doNotDisturb&&requested!=3?" · 勿扰可能限制":"");
        }
        String detail(){return "已选："+choice()+"\n"+systemState();}
    }
    static ModeStatus modeStatus(Context c,String kind){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        int filter=NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
        try{filter=n.getCurrentInterruptionFilter();}catch(RuntimeException ignored){}
        boolean dnd=filter==NotificationManager.INTERRUPTION_FILTER_PRIORITY||
            filter==NotificationManager.INTERRUPTION_FILTER_NONE||filter==NotificationManager.INTERRUPTION_FILTER_ALARMS;
        return new ModeStatus(requestedMode(c,kind),n.getNotificationChannel(active(c,kind)),
            n.areNotificationsEnabled(),dnd);
    }
    static void test(Context c,String kind){
        channels(c);
        String title=MANUAL.equals(kind)?"手动提醒测试":"课程提醒测试";
        Notification sample=new Notification.Builder(c,active(c,kind)).setSmallIcon(icon(c))
            .setContentTitle(title).setContentText("这是一条测试通知，不会更改你的日程。")
            .setCategory(Notification.CATEGORY_REMINDER).setAutoCancel(true).setTimeoutAfter(30000)
            .setContentIntent(open(c)).build();
        c.getSystemService(NotificationManager.class).notify(kind,72,sample);
    }
    static PendingIntent open(Context c){
        Intent intent=new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c,20,intent,FLAGS);
    }
    static final String DATE="ahnu.timetable.DATE";
    private static PendingIntent day(Context c,Agenda.Item item){
        Intent i=new Intent(c,MainActivity.class).setAction(DATE).putExtra("at",item.start)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(c,(int)item.date.toEpochDay(),i,FLAGS);
    }
    static int icon(Context c){return R.drawable.ic_bell;}
    private static String lessonChannel(Planner.Signal s){return s.entry.row==null?MANUAL:LESSON;}
    private static String signalKey(Planner.Signal s){return s.entry.key+"/"+s.at;}
    private static void dispatchLessons(Context c,Planner plan,long at,long now,Set<String> armed){
        for(Planner.Signal s:Planner.due(plan.notifications,at,now)){
            if(armed!=null&&!armed.contains(signalKey(s)))continue;
            String channel=lessonChannel(s);
            if(!enabled(c,channel))continue;
            Agenda.Item item=s.entry.item;
            String body=item.date+"  "+Agenda.clock(item.start)+"–"+Agenda.clock(item.end)
                +(item.place.isEmpty()?"":"  "+item.place);
            if(s.entry.edit!=null&&!s.entry.edit.note.isEmpty())body+="\n"+s.entry.edit.note;
            Notification notification=new Notification.Builder(c,active(c,channel)).setSmallIcon(icon(c))
                .setContentTitle(s.label()+" · "+item.title).setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body)).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(day(c,item)).build();
            try{c.getSystemService(NotificationManager.class).notify(s.entry.key,70,notification);}
            catch(SecurityException|IllegalArgumentException ignored){}
        }
    }
    static void refresh(Context ctx){
        Context c=ctx.getApplicationContext();
        worker.execute(()->reconcile(c,PlannerStore.read(c),System.currentTimeMillis()));
    }
    static void reconcile(Context c,Planner plan,long now){
        // A late broadcast can arrive after a foreground refresh. Use the stored
        // queue, not the potentially stale timestamp in the intent.
        dispatchPending(c,plan,now);
        schedule(c,plan,now);
    }
    private static SharedPreferences queue(Context c){return c.getSharedPreferences("lesson_alarm_queue",Context.MODE_PRIVATE);}
    private static void dispatchPending(Context c,Planner plan,long now){
        long at=queue(c).getLong("at",0);
        if(at==0||at>now)return;
        Set<String> armed=queue(c).getStringSet("armed",null);
        queue(c).edit().remove("at").remove("armed").apply();
        channels(c);
        dispatchLessons(c,plan,at,now,armed);
    }
    private static void schedule(Context c,Planner plan,long now){
        channels(c);
        AlarmManager m=c.getSystemService(AlarmManager.class);
        Planner.Signal due=null,bell=PlannerStore.systemClock(c)?null:Planner.next(plan.wakes,now);
        boolean manual=enabled(c,MANUAL),lesson=enabled(c,LESSON);
        Set<String> armed=new HashSet<>();
        for(Planner.Signal s:plan.notifications)if(s.at>now&&(s.entry.row==null?manual:lesson)){
            if(due==null)due=s;
            armed.add(signalKey(s));
        }
        PendingIntent p=PendingIntent.getBroadcast(c,21,new Intent(c,Alerts.class).setAction(SHOW)
            .putExtra("at",due==null?0:due.at),FLAGS);
        PendingIntent ring=PendingIntent.getForegroundService(c,22,new Intent(c,WakeService.class)
            .setAction(WakeService.RING).putExtra("at",bell==null?0:bell.at),FLAGS);
        queue(c).edit().putLong("at",due==null?0:due.at).putStringSet("armed",armed).apply();
        if(due==null)m.cancel(p);
        else{
            boolean done=false;
            if(exact(c))try{m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due.at,p);done=true;}
            catch(SecurityException ignored){}
            if(!done)m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,due.at,p);
        }
        if(bell!=null&&exact(c)&&enabled(c,WAKE)){
            try{m.setAlarmClock(new AlarmManager.AlarmClockInfo(bell.at,open(c)),ring);}
            catch(SecurityException denied){m.cancel(ring);}
        }else m.cancel(ring);
    }
    @Override public void onReceive(Context c,Intent intent){
        String action=intent.getAction();
        if(!SHOW.equals(action)&&!Intent.ACTION_BOOT_COMPLETED.equals(action)&&
            !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)&&!Intent.ACTION_TIME_CHANGED.equals(action)&&
            !Intent.ACTION_TIMEZONE_CHANGED.equals(action)&&!AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED.equals(action)&&
            !NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED.equals(action)&&
            !NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED.equals(action))return;
        PendingResult completion=goAsync();
        worker.execute(()->{
            try{
                reconcile(c,PlannerStore.read(c),System.currentTimeMillis());
            }finally{completion.finish();}
        });
    }
}
