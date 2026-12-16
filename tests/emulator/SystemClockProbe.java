package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.*;
import java.time.ZoneId;

/** Last test on a disposable AOSP emulator only. Creates an actual DeskClock alarm. */
public final class SystemClockProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            if(!Build.FINGERPRINT.contains("sdk_")||!c.getPackageName().endsWith(".dev"))
                throw new AssertionError("SDK debug only");
            AlarmManager alarms=c.getSystemService(AlarmManager.class);
            if(alarms.getNextAlarmClock()!=null)throw new AssertionError("use an empty emulator");
            MainActivity screen=(MainActivity)startActivitySync(
                new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            PlannerStore.systemClock(c,true);
            long now=System.currentTimeMillis(),at=(now/60000+480)*60000;
            Intent handoff=SystemAlarm.request(at,now,ZoneId.systemDefault(),"AHNU SDK test");
            if(handoff==null)throw new AssertionError("invalid target");
            runOnMainSync(()->screen.startActivity(handoff));
            long deadline=SystemClock.elapsedRealtime()+120000;
            AlarmManager.AlarmClockInfo clock=null;
            while(SystemClock.elapsedRealtime()<deadline){
                clock=alarms.getNextAlarmClock();
                if(clock!=null)break;
                SystemClock.sleep(500);
            }
            if(clock==null)throw new AssertionError("check whether the Clock app needs confirmation");
            String owner=clock.getShowIntent().getCreatorPackage();
            if(!"com.android.deskclock".equals(owner)||clock.getTriggerTime()!=at||WakeService.ringing)
                throw new AssertionError("unexpected alarm owner, time or app audio: "+owner);
            result.putString("status","PASS "+owner+" owns exact requested alarm, no app playback");
            code=Activity.RESULT_OK;
        }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}
        finish(code,result);
    }
}
