package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.AlarmClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.time.ZoneId;

/** Simulate OEM rejection of both alarm actions. The package launcher and system clock are real. */
public final class ClockFallbackProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean value,String text){if(!value)throw new AssertionError(text);}
    @Override public void onStart(){
        Bundle b=new Bundle();
        int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            check(Build.FINGERPRINT.contains("sdk_")&&c.getPackageName().endsWith(".dev"),"SDK debug only");
            AlarmManager alarms=c.getSystemService(AlarmManager.class);
            check(alarms.getNextAlarmClock()==null,"use an empty SDK clock");
            MainActivity a=(MainActivity)startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            boolean[] rejected={false,false};
            Context phone=new ContextWrapper(a){
                @Override public void startActivity(Intent intent){
                    String action=intent.getAction();
                    if(AlarmClock.ACTION_SET_ALARM.equals(action)){
                        rejected[0]=true;throw new ActivityNotFoundException();
                    }
                    if(AlarmClock.ACTION_SHOW_ALARMS.equals(action)){
                        rejected[1]=true;throw new SecurityException();
                    }
                    check(Intent.ACTION_MAIN.equals(action)&&intent.getComponent()!=null&&
                        "com.android.deskclock".equals(intent.getComponent().getPackageName()),"expected SDK clock launcher");
                    check(!intent.hasExtra(AlarmClock.EXTRA_MESSAGE)&&!intent.hasExtra(AlarmClock.EXTRA_HOUR),"manual entry only");
                    super.startActivity(intent);
                }
            };
            long now=System.currentTimeMillis();
            Intent request=SystemAlarm.request((now/60000+60)*60000,now,ZoneId.systemDefault(),"SDK fallback");
            ClockLauncher.Result[] result={null};
            runOnMainSync(()->result[0]=new ClockLauncher(phone).send(request));
            check(rejected[0]&&rejected[1],"both standard actions rejected");
            check(result[0]==ClockLauncher.Result.OPENED,"manual fallback");
            long stop=SystemClock.elapsedRealtime()+90000;
            boolean shown=false;
            while(SystemClock.elapsedRealtime()<stop){
                AccessibilityNodeInfo root=getUiAutomation().getRootInActiveWindow();
                if(root!=null&&"com.android.deskclock".contentEquals(root.getPackageName())){
                    shown=true;break;
                }
                SystemClock.sleep(500);
            }
            check(shown,"expected real clock foreground");
            check(alarms.getNextAlarmClock()==null&&!WakeService.ringing,"unexpected alarm or playback");
            b.putString("status","PASS blocked SET_ALARM and SHOW_ALARMS opened the clock launcher, no unintended alarm");
            code=Activity.RESULT_OK;
        }catch(Throwable t){b.putString("error",android.util.Log.getStackTraceString(t));}
        finish(code,b);
    }
}
