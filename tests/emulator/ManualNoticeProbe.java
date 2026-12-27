package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.*;
import android.service.notification.StatusBarNotification;
import java.util.UUID;

/** Exercise real alarm delivery after changing manual notification modes on an empty SDK. */
public final class ManualNoticeProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private void deliver(Context c,int mode,String courseChannel){
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        Alerts.setMode(c,Alerts.MANUAL,mode);
        check(courseChannel.equals(Alerts.active(c,Alerts.LESSON)),"changed course channel");
        String channel=Alerts.active(c,Alerts.MANUAL);
        NotificationChannel settings=manager.getNotificationChannel(channel);
        check(settings!=null&&settings.getImportance()>NotificationManager.IMPORTANCE_NONE,"channel blocked");
        check((settings.getSound()!=null)==(mode==0||mode==1),"unexpected notification sound");
        check(settings.shouldVibrate()==(mode==0||mode==2),"unexpected notification vibration");
        String id="manual:notice-"+mode+"-"+UUID.randomUUID();
        long at=System.currentTimeMillis()+18000;
        String title="模拟考试 "+Alerts.MODES[mode];
        try{
            PlannerStore.save(c,new Planner.Edit(id,Planner.MID,title,"","",at+60000,at+3660000,1));
            long deadline=SystemClock.elapsedRealtime()+90000;
            while(SystemClock.elapsedRealtime()<deadline){
                for(StatusBarNotification record:manager.getActiveNotifications()){
                    if(!id.equals(record.getTag()))continue;
                    Notification n=record.getNotification();
                    check(record.getId()==70&&channel.equals(n.getChannelId()),"delivery on wrong channel");
                    check(n.extras.getString(Notification.EXTRA_TITLE,"").contains(title),"wrong item");
                    check(record.getPostTime()>=at,"early notification");
                    Bundle b=new Bundle();
                    b.putString("delivery",channel+" "+Alerts.MODES[mode]+" delay_ms="+(record.getPostTime()-at));
                    sendStatus(1,b);
                    // Leave enough time for the OS to process sound and vibration before clearing it.
                    SystemClock.sleep(5000);
                    return;
                }
                SystemClock.sleep(450);
            }
            throw new AssertionError("timed out waiting for "+channel);
        }finally{
            manager.cancel(id,70);
            PlannerStore.remove(c,id);
        }
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            check(Build.FINGERPRINT.contains("sdk_")&&c.getPackageName().endsWith(".dev"),"SDK debug only");
            Planner original=PlannerStore.read(c);
            for(Planner.Entry item:original.entries){
                // An interrupted older probe can have left its last completed exam on disk.
                check(item.key.startsWith("manual:notice-")&&item.item.end<System.currentTimeMillis(),
                    "use an empty emulator");
            }
            Alerts.channels(c);
            check(Alerts.exact(c)&&Alerts.enabled(c,Alerts.MANUAL),"grant notification and exact alarm access");
            MainActivity a=(MainActivity)startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(()->a.moveTaskToBack(true));
            String courseChannel=Alerts.active(c,Alerts.LESSON);
            for(int mode:new int[]{3,2,1,0})deliver(c,mode,courseChannel);
            check(original.byKey.keySet().equals(PlannerStore.read(c).byKey.keySet()),"fixture cleanup");
            // Instrumentation can finish the process before the final apply reaches disk.
            check(c.getSharedPreferences("local_planner",0).edit().commit(),"flush fixture cleanup");
            result.putString("status","PASS all four manual notification modes, course channel unchanged");
            code=Activity.RESULT_OK;
        }catch(Throwable e){result.putString("error",android.util.Log.getStackTraceString(e));}
        finish(code,result);
    }
}
