package ahnu.timetable;

import android.app.*;
import android.content.Intent;
import android.os.*;
import android.view.*;
import android.widget.TextView;
import java.time.*;
import java.util.*;

/** Real-time foreground check. Dedicated blank SDK emulator only. No clock changes. */
public final class ClockProbe extends Instrumentation {
    private MainActivity screen;
    private final Bundle report=new Bundle();
    private long begun;
    private boolean shortRun;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);shortRun=b!=null&&"true".equals(b.getString("short"));start();
    }
    private static boolean contains(View v,String target){
        if(v instanceof TextView && target.contentEquals(((TextView)v).getText()))return true;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(contains(g.getChildAt(i),target))return true;
        }
        return false;
    }
    private void log(String state){
        Bundle b=new Bundle();
        b.putString("clock",LocalTime.now(Schedule.CHINA)+"  elapsed="+((SystemClock.elapsedRealtime()-begun)/1000)+"s  "+state);
        sendStatus(1,b);
    }
    private void checkAt(long millis,String label,boolean present){
        while(millis>System.currentTimeMillis()){
            long duration=Math.min(millis-System.currentTimeMillis(),60000L);
            if(duration>0)SystemClock.sleep(duration);
        }
        boolean[] observed={false};
        for(int i=0;i<60;i++){
            runOnMainSync(()->observed[0]=contains(screen.ui.panel,label)==present);
            if(observed[0])break;
            SystemClock.sleep(250);
        }
        if(!observed[0])throw new AssertionError("missing state "+label+" expected="+present);
        log(label+"="+present);
    }
    @Override public void onStart(){
        begun=SystemClock.elapsedRealtime();
        int code=Activity.RESULT_CANCELED;
        LocalDate today=LocalDate.now(Schedule.CHINA);
        LocalDate monday=Agenda.monday(today);
        CalendarStore db=new CalendarStore(getTargetContext());
        Map<String,Long> created=null;
        try{
            if(!Build.FINGERPRINT.contains("sdk_"))throw new IllegalStateException("SDK emulator required");
            if(!db.agenda().all.isEmpty()){
                Map<String,Long> stale=db.owned(monday);
                String prefix=CalendarStore.PREFIX+monday+"/09600117/"+today+"/";
                if(db.agenda().all.size()!=2 || stale.size()!=2||!stale.containsKey(prefix+"1")||!stale.containsKey(prefix+"2"))
                    throw new IllegalStateException("Empty emulator required");
                for(Agenda.Item row:db.agenda().all)if(!row.title.equals("前台计时测试"))throw new IllegalStateException("Non-test data");
                db.remove(monday,stale);
            }
            String weekday="周"+"一二三四五六日".charAt(today.getDayOfWeek().getValue()-1);
            String example="前台计时测试\n09600117公共基础课程\n总课时(2)已安排课时(2)\n授课教师：测试教师\n示例班 1周 "+weekday
                    +" 第一节 赭山校区 教学楼101 测试教师;\n1周 "+weekday+" 第二节 赭山校区 教学楼101 测试教师";
            Schedule s=Schedule.parse(example,monday);
            int length=shortRun?5:45, offset=length+5;
            LocalTime start=LocalTime.now(Schedule.CHINA).withSecond(0).withNano(0).plusMinutes(2);
            if(start.getHour()>=22)throw new IllegalStateException("Run in daytime");
            Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
            for(int i=0;i<2;i++){
                LocalTime begin=start.plusMinutes(i*offset);
                times.put(s.rows.get(i).id,new CourseCalendar.TimeRange(begin.toString(),begin.plusMinutes(length).toString()));
            }
            List<Schedule.Event> events=s.chooseByDate(times.keySet(),times,-1);
            db.write(monday,events);created=db.owned(monday);
            screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(()->screen.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
            log(length+" min lesson + 5 min break, starts "+start);
            long startAt=events.get(0).start;
            checkAt(0,"前台计时测试",true);
            checkAt(0,"上课中",false);
            checkAt(startAt-40000,"1 分钟后",true);
            checkAt(startAt,"上课中",true);
            for(int min=shortRun?1:5;min<length;min+=shortRun?1:5){
                checkAt(startAt+min*60000L+2000,"上课中",true);
                checkAt(startAt+min*60000L+2000,(offset-min)+" 分钟后",true);
            }
            checkAt(events.get(0).end,"已结束",true);
            checkAt(events.get(0).end,"上课中",false);
            checkAt(events.get(0).end,"5 分钟后",true);
            checkAt(events.get(1).start-60000L,"1 分钟后",true);
            checkAt(events.get(1).start,"上课中",true);
            checkAt(events.get(1).start,"已结束",true);
            if(shortRun){
                checkAt(events.get(1).end,"已全部结束",true);
                checkAt(events.get(1).end,"上课中",false);
                checkAt(events.get(1).end,"还剩 1 项",false);
            }
            code=Activity.RESULT_OK;
        }catch(Throwable failure){report.putString("error",android.util.Log.getStackTraceString(failure));}
        finally{
            if(created!=null)try{
                db.remove(monday,created);
                if(!db.owned(monday).isEmpty())throw new IllegalStateException("cleanup");
                log("synthetic events removed");
            }catch(Throwable failure){code=Activity.RESULT_CANCELED;report.putString("cleanup",failure.toString());}
        }
        if(code==Activity.RESULT_OK)report.putString("status",shortRun?"PASS real-time 5+5+5":"PASS real-time 45+5");
        finish(code,report);
    }
}
