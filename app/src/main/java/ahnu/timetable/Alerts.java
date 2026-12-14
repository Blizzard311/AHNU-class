package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.Build;
import java.util.concurrent.*;

/** Only the next instant in each queue is registered. Dispatch uses a fresh local snapshot. */
public final class Alerts extends BroadcastReceiver {
    static final String LESSON="lesson", MANUAL="manual_reminders", WAKE="wake";
    private static final String SHOW="ahnu.timetable.SHOW";
    static final int FLAGS=PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();

    static boolean exact(Context c){
        return Build.VERSION.SDK_INT<31||c.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }
    static void channels(Context c){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        if(n.getNotificationChannel(LESSON)==null)
            n.createNotificationChannel(new NotificationChannel(LESSON,"课程和日程提醒",NotificationManager.IMPORTANCE_HIGH));
        if(n.getNotificationChannel(MANUAL)==null){
            NotificationChannel ch=new NotificationChannel(MANUAL,"补课、考试与手动提醒",NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION),
                new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build());
            ch.enableVibration(true);
            n.createNotificationChannel(ch);
        }
        if(n.getNotificationChannel(WAKE)==null){
            NotificationChannel ch=new NotificationChannel(WAKE,"起床闹钟",NotificationManager.IMPORTANCE_HIGH);
            ch.setSound(null,null);
            n.createNotificationChannel(ch);
        }
    }
    static boolean enabled(Context c,String channel){
        NotificationManager n=c.getSystemService(NotificationManager.class);
        NotificationChannel ch=n.getNotificationChannel(channel);
        return n.areNotificationsEnabled()&&(ch==null||ch.getImportance()!=NotificationManager.IMPORTANCE_NONE);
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
    static int icon(Context c){
        android.content.res.Resources r=c.getResources();
        String pkg=r.getResourcePackageName(c.getApplicationInfo().icon);
        int bell=r.getIdentifier("ic_bell","drawable",pkg);
        return bell==0?android.R.drawable.ic_lock_idle_alarm:bell;
    }
    private static String lessonChannel(Planner.Signal s){return s.entry.row==null?MANUAL:LESSON;}
    private static void dispatchLessons(Context c,Planner plan,long at,long now){
        for(Planner.Signal s:Planner.due(plan.notifications,at,now)){
            String channel=lessonChannel(s);
            if(!enabled(c,channel))continue;
            Agenda.Item item=s.entry.item;
            String body=item.date+"  "+Agenda.clock(item.start)+"–"+Agenda.clock(item.end)
                +(item.place.isEmpty()?"":"  "+item.place);
            if(s.entry.edit!=null&&!s.entry.edit.note.isEmpty())body+="\n"+s.entry.edit.note;
            Notification notification=new Notification.Builder(c,channel).setSmallIcon(icon(c))
                .setContentTitle(s.label()+" · "+item.title).setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body)).setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(day(c,item)).build();
            try{c.getSystemService(NotificationManager.class).notify(s.entry.key,70,notification);}
            catch(SecurityException|IllegalArgumentException ignored){}
        }
    }
    static void refresh(Context ctx){
        Context c=ctx.getApplicationContext();
        worker.execute(()->{
            Planner plan=PlannerStore.read(c);
            long now=System.currentTimeMillis();
            dispatchPending(c,plan,now);
            schedule(c,plan,now);
        });
    }
    private static SharedPreferences queue(Context c){return c.getSharedPreferences("lesson_alarm_queue",Context.MODE_PRIVATE);}
    private static void dispatchPending(Context c,Planner plan,long now){
        long at=queue(c).getLong("at",0);
        if(at==0||at>now)return;
        queue(c).edit().remove("at").apply();
        channels(c);
        dispatchLessons(c,plan,at,now);
    }
    private static void schedule(Context c,Planner plan,long now){
        channels(c);
        AlarmManager m=c.getSystemService(AlarmManager.class);
        Planner.Signal due=null,bell=Planner.next(plan.wakes,now);
        for(Planner.Signal s:plan.notifications)if(s.at>now&&enabled(c,lessonChannel(s))){due=s;break;}
        PendingIntent p=PendingIntent.getBroadcast(c,21,new Intent(c,Alerts.class).setAction(SHOW)
            .putExtra("at",due==null?0:due.at),FLAGS);
        PendingIntent ring=PendingIntent.getForegroundService(c,22,new Intent(c,WakeService.class)
            .setAction(WakeService.RING).putExtra("at",bell==null?0:bell.at),FLAGS);
        queue(c).edit().putLong("at",due==null?0:due.at).apply();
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
        PendingResult completion=goAsync();
        worker.execute(()->{
            try{
                Planner plan=PlannerStore.read(c);
                long now=System.currentTimeMillis();
                // A late broadcast may already have been handled by a foreground refresh.
                // Read only the currently queued signal, not stale PendingIntent extras.
                dispatchPending(c,plan,now);
                schedule(c,plan,now);
            }finally{completion.finish();}
        });
    }
}
