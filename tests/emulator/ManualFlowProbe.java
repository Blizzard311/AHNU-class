package ahnu.timetable;

import android.app.*;
import android.content.Context;
import android.net.Uri;
import android.os.*;
import android.provider.CalendarContract.Events;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.*;
import java.util.UUID;

/** Real application controls and CalendarProvider, only on the isolated SDK debug install. */
public final class ManualFlowProbe extends Instrumentation {
    private final String title="日历验证 "+UUID.randomUUID().toString().substring(0,8);
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private TextView locate(View root,String label){
        if(root instanceof TextView){
            TextView text=(TextView)root;
            if(label.contentEquals(text.getText())||label.equals(text.getHint()))return text;
        }
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                TextView result=locate(group.getChildAt(i),label);
                if(result!=null)return result;
            }
        }
        return null;
    }
    private void tap(String label){interact(label,null);}
    private void interact(String label,String value){
        long deadline=SystemClock.elapsedRealtime()+60000;
        boolean[] done={false};
        do{
            runOnMainSync(()->{
                for(View root:WindowInspector.getGlobalWindowViews()){
                    if(!root.hasWindowFocus())continue;
                    TextView text=locate(root,label);
                    if(text==null)continue;
                    if(value!=null){
                        if(text instanceof EditText){text.setText(value);done[0]=true;}
                        return;
                    }
                    for(View v=text;v!=null;){
                        if(v.getParent() instanceof ListView){
                            ListView list=(ListView)v.getParent();
                            int pos=list.getPositionForView(v);
                            if(pos>=0)done[0]=list.performItemClick(v,pos,list.getItemIdAtPosition(pos));
                            return;
                        }
                        if(v.isClickable()){done[0]=v.performClick();return;}
                        v=v.getParent() instanceof View?(View)v.getParent():null;
                    }
                }
            });
            if(done[0]){waitForIdleSync();return;}
            SystemClock.sleep(250);
        }while(SystemClock.elapsedRealtime()<deadline);
        throw new AssertionError("missing control: "+label);
    }
    private Planner.Entry fixture(Context c){
        for(Planner.Entry item:PlannerStore.read(c).entries)
            if(item.row==null&&title.equals(item.item.title)&&Planner.MID.equals(item.type))return item;
        return null;
    }
    private long inspect(CalendarStore store,Planner.Entry exam){
        CalendarStore.Plan result=store.inspectManual(exam.calendarEvent(false,false));
        check(result.same==1&&result.before.size()==1,"expected one identical calendar item");
        CalendarStore.Entry row=result.before.values().iterator().next();
        check("201".equals(row.place)&&!String.valueOf(row.description).contains("座位号"),"room or note privacy");
        return row.id;
    }
    private void exercise(Context c){
        CalendarStore store=new CalendarStore(c);
        check(fixture(c)==null,"duplicate test fixture");
        startActivitySync(new android.content.Intent(c,MainActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            tap("添加提醒");tap(Planner.MID);
            interact("例如，概率论与数理统计",title);
            interact("教室或考场","201");
            interact("可记录座位号、携带物品等","座位号 19");
            tap("保存后添加到手机日历");tap("保存");tap("直接写入");tap("完成");
            Planner.Entry exam=fixture(c);
            check(exam!=null,"exam was not saved in the app");
            long first=inspect(store,exam);
            tap(title);tap("添加到日历");tap("直接写入");tap("完成");
            check(first==inspect(store,exam),"duplicate calendar item on a second tap");
        }finally{
            Planner.Entry exam=fixture(c);
            if(exam!=null){
                store.resolver.delete(Events.CONTENT_URI,Events.CUSTOM_APP_PACKAGE+"=? AND "+Events.CUSTOM_APP_URI+"=?",
                    new String[]{c.getPackageName(),"kexu://manual/"+Uri.encode(exam.key)});
                PlannerStore.remove(c,exam.key);
                check(c.getSharedPreferences("local_planner",0).edit().commit(),"flush cleanup");
                check(store.inspectManual(exam.calendarEvent(false,false)).before.isEmpty(),"calendar cleanup");
            }
        }
    }
    @Override public void onStart(){
        Bundle b=new Bundle();int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            check(Build.VERSION.SDK_INT>=29&&Build.FINGERPRINT.contains("sdk_")&&
                "io.github.blizzard311.kexu.mobile.dev".equals(c.getPackageName()),"SDK 29+ debug only");
            check(c.checkSelfPermission(android.Manifest.permission.READ_CALENDAR)==0&&
                c.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR)==0,"grant calendar access");
            exercise(c);
            b.putString("status","PASS home > midterm > calendar > detail > add again, one event, private note excluded");
            code=Activity.RESULT_OK;
        }catch(Throwable e){b.putString("error",android.util.Log.getStackTraceString(e));}
        finish(code,b);
    }
}
