package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.View;
import android.view.inspector.WindowInspector;
import android.widget.Button;
import java.io.*;
import java.time.ZoneId;

/** Last test on a disposable AOSP emulator only. Creates an actual DeskClock alarm. */
public final class SystemClockProbe extends Instrumentation {
    private boolean soon;
    @Override public void onCreate(Bundle args){
        super.onCreate(args);
        soon=args!=null&&"true".equals(args.getString("soon"));
        start();
    }
    // Android package visibility can hide the creator of a foreign PendingIntent.
    // Check the actual registered alarm on the isolated SDK without broadening app permissions.
    private boolean deskClockOwns(long at)throws IOException{
        ParcelFileDescriptor pipe=getUiAutomation().executeShellCommand("dumpsys alarm");
        try(BufferedReader lines=new BufferedReader(new InputStreamReader(new ParcelFileDescriptor.AutoCloseInputStream(pipe)))){
            String line;
            while((line=lines.readLine())!=null){
                if(line.contains("origWhen "+at+" ")&&line.contains(" com.android.deskclock}"))return true;
            }
            return false;
        }
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            if(Build.VERSION.SDK_INT<29||!Build.FINGERPRINT.contains("sdk_")||!c.getPackageName().endsWith(".dev"))
                throw new AssertionError("SDK 29+ debug only");
            AlarmManager alarms=c.getSystemService(AlarmManager.class);
            if(alarms.getNextAlarmClock()!=null)throw new AssertionError("use an empty emulator");
            MainActivity screen=(MainActivity)startActivitySync(
                new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            PlannerStore.systemClock(c,true);
            long now=System.currentTimeMillis(),at=(now/60000+(soon?2:480))*60000;
            runOnMainSync(()->SystemAlarm.confirm(screen,at,"AHNU-class SDK test"));
            boolean[] approved={false};
            runOnMainSync(()->{
                for(View window:WindowInspector.getGlobalWindowViews()){
                    Button button=window.findViewById(android.R.id.button1);
                    if(button!=null&&"前往时钟".contentEquals(button.getText())){
                        approved[0]=button.performClick();break;
                    }
                }
            });
            if(!approved[0])throw new AssertionError("expected system clock confirmation");
            Bundle requested=new Bundle();
            requested.putString("scheduled",java.time.Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toString());
            sendStatus(1,requested);
            long deadline=SystemClock.elapsedRealtime()+120000;
            AlarmManager.AlarmClockInfo clock=null;
            while(SystemClock.elapsedRealtime()<deadline){
                clock=alarms.getNextAlarmClock();
                if(clock!=null)break;
                SystemClock.sleep(500);
            }
            if(clock==null)throw new AssertionError("check whether the Clock app needs confirmation");
            String owner=clock.getShowIntent()==null?null:clock.getShowIntent().getCreatorPackage();
            if(owner==null&&deskClockOwns(at))owner="com.android.deskclock";
            if(!"com.android.deskclock".equals(owner)||clock.getTriggerTime()!=at||WakeService.ringing)
                throw new AssertionError("unexpected alarm owner, time or app audio: "+owner);
            result.putString("status","PASS "+owner+" owns exact requested alarm, no app playback");
            code=Activity.RESULT_OK;
        }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}
        finish(code,result);
    }
}
