package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.content.res.AssetFileDescriptor;
import android.media.*;
import android.os.*;
import java.util.List;

/** Runs only while sounding. Tapping the notification or its stop action silences the alarm. */
public final class WakeService extends Service {
    static final String RING="ahnu.timetable.RING", SAMPLE="ahnu.timetable.SAMPLE", STOP="ahnu.timetable.STOP";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private MediaPlayer player;
    private boolean actual;
    private int token;
    static volatile boolean ringing;
    @Override public IBinder onBind(Intent i){return null;}
    private Notification message(String text){
        PendingIntent stop=PendingIntent.getService(this,23,new Intent(this,WakeService.class).setAction(STOP),Alerts.FLAGS);
        Notification.Builder n=new Notification.Builder(this,Alerts.WAKE).setSmallIcon(Alerts.icon(this))
            .setContentTitle(actual?"AHNU-class · 起床闹钟":"AHNU-class · 试听闹钟").setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(stop).setDeleteIntent(stop)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"关闭闹钟",stop).build());
        if(Build.VERSION.SDK_INT>=31)n.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        return n.build();
    }
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i==null||STOP.equals(i.getAction())||PlannerStore.systemClock(this)||!Alerts.enabled(this,Alerts.WAKE)){
            stopSelf();return START_NOT_STICKY;
        }
        if(actual&&SAMPLE.equals(i.getAction()))return START_NOT_STICKY;
        int version=++token;
        actual=RING.equals(i.getAction());
        Alerts.channels(this);
        startForeground(71,message(actual?"轻触关闭闹钟":"试听 5 秒 · 轻触关闭"));
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(()->{if(version==token)stopSelf();},actual?180000:5000);
        if(!actual){play();return START_NOT_STICKY;}
        long at=i.getLongExtra("at",0);
        new Thread(()->{
            Planner p=PlannerStore.read(getApplicationContext());
            List<Planner.Signal> list=Planner.due(p.wakes,at,System.currentTimeMillis());
            Alerts.refresh(this);
            handler.post(()->{
                if(token!=version)return;
                if(list.isEmpty()||PlannerStore.systemClock(this)||!Alerts.enabled(this,Alerts.WAKE)){stopSelf();return;}
                Agenda.Item item=list.get(0).entry.item;
                startForeground(71,message(Agenda.clock(item.start)+"  "+item.title+"  ·  轻触关闭"));
                play();
            });
        },"wake-check").start();
        return START_NOT_STICKY;
    }
    private void play(){
        release();
        try(AssetFileDescriptor fd=getAssets().openFd("morning.wav")){
            player=new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            player.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);
            player.setDataSource(fd.getFileDescriptor(),fd.getStartOffset(),fd.getLength());
            player.setLooping(true);
            player.setOnErrorListener((m,what,extra)->{stopSelf();return true;});
            player.setOnPreparedListener(m->{
                if(m!=player)return;
                if(PlannerStore.systemClock(this)){stopSelf();return;}
                m.start();ringing=true;
            });
            player.prepareAsync();
        }catch(Exception unavailable){stopSelf();}
    }
    private void release(){
        ringing=false;
        if(player!=null){player.release();player=null;}
    }
    @Override public void onDestroy(){
        token++;handler.removeCallbacksAndMessages(null);release();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
