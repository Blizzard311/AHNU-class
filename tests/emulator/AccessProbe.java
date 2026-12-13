package ahnu.timetable;
import android.app.*;
import android.os.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.time.*;

/** Run without a term, calendar permissions or exact-alarm access. */
public final class AccessProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean v,String label){if(!v)throw new AssertionError(label);}
    private View find(View v,String text){
        if(v instanceof TextView&&((TextView)v).getText().toString().contains(text))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View x=find(g.getChildAt(i),text);if(x!=null)return x;}
        }
        return null;
    }
    @Override public void onStart(){
        Bundle b=new Bundle();int code=Activity.RESULT_CANCELED;
        try{
            check(Build.FINGERPRINT.contains("sdk_"),"test SDK only");
            Context c=getTargetContext();
            check(!Alerts.exact(c),"revoke exact alarm access before running");
            check(!Alerts.enabled(c,Alerts.WAKE),"revoke notification access");
            check(PlannerStore.read(c).entries.isEmpty(),"require blank app state");
            long at=Planner.millis(LocalDate.now(Schedule.CHINA).plusDays(1),LocalTime.of(9,0));
            PlannerStore.save(c,new Planner.Edit("manual:abc",Planner.MAKEUP,"临时补课","教学楼1001","",at,at+600000,20));
            PlannerStore.wake(c,true,"45");
            MainActivity a=(MainActivity)startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            runOnMainSync(()->{
                View root=a.ui.panel;
                check(!a.hasCopy()&&!a.calendarAccess()&&a.ui.book.all.size()==1,"standalone manual event");
                check(find(root,"临时补课")!=null,"visible without import");
                View parent=(View)find(root,"提醒与闹钟").getParent();parent.performClick();
                check(find(root,"通知未开启")!=null&&find(root,"闹钟和提醒权限")!=null,"permissions displayed");
                check(find(root,"暂不响铃")!=null,"never imply armed");
            });
            check(c.getSystemService(AlarmManager.class).getNextAlarmClock()==null,"no alarm when blocked");
            PlannerStore.remove(c,"manual:abc");PlannerStore.wake(c,true,"off");
            check(PlannerStore.read(c).entries.isEmpty(),"manual deletion");
            b.putString("status","PASS standalone makeup, denied calendar, denied exact alarm, denied POST, delete");
            code=Activity.RESULT_OK;
        }catch(Throwable t){b.putString("error",android.util.Log.getStackTraceString(t));}
        finish(code,b);
    }
}
