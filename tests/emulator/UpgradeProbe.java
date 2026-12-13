package ahnu.timetable;
import android.app.*;
import android.os.*;
import android.content.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import org.json.JSONObject;

/** Run once on stock 0.3.0 with -e seed true and once after a regular -r update.
 * Keep every call in this file compatible with the older APK, including in the verify path.
 */
public final class UpgradeProbe extends Instrumentation {
    private boolean seed;
    private final LocalDate term=LocalDate.of(2027,2,22);
    private static final String KEY="upgradeFixture";
    private static final String sample="升级回归示例课\n98123004公共基础课程\n总课时(6)已安排课时(6)\n授课教师：示例教师\n一班 7~8周 周二 第六节~第八节 赭山校区 教学楼1502 示例教师";
    @Override public void onCreate(Bundle b){super.onCreate(b);seed=b!=null&&"true".equals(b.getString("seed"));start();}
    private static void require(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static boolean text(View v,String name){
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(name))return true;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(text(g.getChildAt(i),name))return true;
        }
        return false;
    }
    @Override public void onStart(){
        int code=Activity.RESULT_CANCELED;
        Bundle result=new Bundle();
        try{
            Context ctx=getTargetContext();
            require(Build.FINGERPRINT.contains("sdk_")&&
                android.provider.Settings.Global.getInt(ctx.getContentResolver(),"airplane_mode_on",0)==1,"isolated SDK emulator only");
            String version=ctx.getPackageManager().getPackageInfo(ctx.getPackageName(),0).versionName;
            require((seed?"0.3.0":"0.4.0").equals(version),"wrong app version");
            CalendarStore db=new CalendarStore(ctx);
            SharedPreferences prefs=ctx.getSharedPreferences("options",0);
            JSONObject opts=new JSONObject().put("monday",term.toString()).put("reminder",15)
                .put("years",new JSONObject().put("2026",new JSONObject().put("winter","2026-10-26")
                    .put("summer","2027-04-06").put("checked",true)))
                .put("overrides",new JSONObject().put("S/6-8",new org.json.JSONArray().put("14:35").put("17:00")));
            Schedule schedule=Schedule.parse(sample,term);
            Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
            for(Schedule.Row row:schedule.rows)times.put(row.id,new CourseCalendar.TimeRange("14:35","17:00"));
            List<Schedule.Event> events=schedule.chooseByDate(times.keySet(),times,15);
            require(events.size()==2,"two fixtures");
            String a=CalendarStore.PREFIX+events.get(0).id,b=CalendarStore.PREFIX+events.get(1).id;
            if(seed){
                require(prefs.getAll().isEmpty()&&db.owned(term).isEmpty(),"requires fresh empty app");
                db.write(term,events);
                Map<String,Long> ids=db.owned(term);
                require(ids.size()==2&&ids.containsKey(a)&&ids.containsKey(b),"two stamped rows");
                require(prefs.edit().putString("options",opts.toString()).putString(KEY,ids.get(a)+"/"+ids.get(b)).commit(),"seed preferences");
                result.putString("status","PASS 0.3.0 created courses, custom times, reminders and first Monday");
            }else{
                Map<String,Long> before=db.owned(term);
                require(before.size()==2 && (before.get(a)+"/"+before.get(b)).equals(prefs.getString(KEY,"")),"original event IDs");
                require(opts.toString().equals(prefs.getString("options","")),"unchanged preference storage");
                MainActivity activity=(MainActivity)startActivitySync(new Intent(ctx,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                boolean[] loaded={false};
                for(int i=0;i<100&&!loaded[0];i++){
                    runOnMainSync(()->loaded[0]=text(activity.ui.panel,"更新课表")&&text(activity.ui.panel,"2027-02-22")&&text(activity.ui.panel,"提前 15 分钟"));
                    if(!loaded[0])Thread.sleep(200);
                }
                require(loaded[0],"restored home and preferences");
                runOnMainSync(()->activity.ui.receive("collected",MainActivity.json("text",sample,"monday",term.toString()),null));
                for(int i=0;i<100;i++){
                    runOnMainSync(()->loaded[0]=activity.ui.data!=null);
                    if(loaded[0])break;
                    Thread.sleep(200);
                }
                require(loaded[0],"preview");
                runOnMainSync(()->{
                    activity.ui.showAll();
                    loaded[0]=text(activity.ui.panel,"14:35")&&text(activity.ui.panel,"17:00")&&text(activity.ui.panel,"提前 15 分钟");
                });
                require(loaded[0],"restored time override and reminders in preview");
                require(db.owned(term).equals(before),"start did not rewrite existing calendar");
                require(db.write(term,events).contains("未变 2 次")&&db.owned(term).equals(before),"same records preserved on reimport");
                db.remove(term,before);
                require(db.owned(term).isEmpty(),"clean test dates");
                prefs.edit().remove(KEY).remove("options").commit();
                result.putString("status","PASS 0.4.0 upgrade preserved both IDs, preview times, first Monday and reminders; no duplicates; cleanup");
            }
            code=Activity.RESULT_OK;
        }catch(Throwable error){result.putString("error",android.util.Log.getStackTraceString(error));}
        finish(code,result);
    }
}
