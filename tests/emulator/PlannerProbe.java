package ahnu.timetable;
import java.time.*;
import java.util.Map;
import android.view.inspector.WindowInspector;
import android.database.Cursor;
import android.provider.CalendarContract.Events;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class PlannerProbe extends Instrumentation {
    private String suffix="",phase="";
    @Override public void onCreate(Bundle b){
        super.onCreate(b);phase=b==null?"":b.getString("phase","");suffix=b==null?"":b.getString("suffix","");start();
    }
    MainActivity screen;
    private View find(View v,String label){
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(label))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View t=find(g.getChildAt(i),label);if(t!=null)return t;}
        }
        return null;
    }
    private void check(boolean ok,String check){if(!ok)throw new AssertionError(check);}
    private void capture(String file) throws Exception {
        final View v=file.startsWith("past")?dialog("18 次课").getRootView():file.startsWith("confirm")?dialog("次课？").getRootView():screen.ui.panel;
        file=file.replace(".png",suffix+".png");
        android.graphics.Bitmap bm=android.graphics.Bitmap.createBitmap(v.getWidth(),v.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
        runOnMainSync(()->v.draw(new android.graphics.Canvas(bm)));
        // Return the synthetic screen in small chunks, even on an emulator with no mounted SD card.
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        bm.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
        String data=android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP);
        for(int n=0;n<data.length();n+=12288){
            Bundle chunk=new Bundle();
            chunk.putString(file,data.substring(n,Math.min(data.length(),n+12288)));
            sendStatus(1,chunk);
        }
    }

    private boolean await(java.util.function.BooleanSupplier test) throws Exception{
        for(int j=0;j<120;j++){
            final boolean[] ok={false};
            runOnMainSync(()->ok[0]=test.getAsBoolean());
            if(ok[0])return true;
            Thread.sleep(250);
        }
        return false;
    }
    private boolean imageLoaded(View v){
        if(v instanceof CampusArt)return ((CampusArt)v).loaded();
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(imageLoaded(g.getChildAt(i)))return true;
        }
        return false;
    }
    private View dialog(String text){
        for(View window:WindowInspector.getGlobalWindowViews()){
            if(window==screen.getWindow().getDecorView())continue;
            View v=find(window,text);if(v!=null)return v;
        }
        return null;
    }
    private void tap(String label){
        runOnMainSync(()->{
            View v=find(screen.ui.panel,label);
            while(v!=null&&!v.isClickable()&&v.getParent() instanceof View)v=(View)v.getParent();
            if(v!=null)v.performClick();
        });
    }

    private View accessible(View v,String desc){
        if(v.getContentDescription()!=null&&v.getContentDescription().toString().startsWith(desc))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){
                View child=accessible(g.getChildAt(i),desc);if(child!=null)return child;
            }
        }
        return null;
    }
    private void press(String desc){
        runOnMainSync(()->{
            View v=accessible(screen.ui.panel,desc);
            if(v!=null)v.performClick();
        });
    }
    private boolean has(String s){return find(screen.ui.panel,s)!=null;}
    private void exists(String s)throws Exception{check(await(()->has(s)),"panel: "+s);}
    private void click(String s)throws Exception{
        check(await(()->dialog(s)!=null),"dialog: "+s);
        runOnMainSync(()->{
            View v=dialog(s);
            while(!v.isClickable()&&v.getParent() instanceof ViewGroup&&!(v.getParent() instanceof ListView))v=(View)v.getParent();
            if(v.getParent() instanceof ListView){
                ListView l=(ListView)v.getParent();int pos=l.getPositionForView(v);l.performItemClick(v,pos,l.getItemIdAtPosition(pos));
            }else v.performClick();
        });
    }
    private EditText field(View v,int[] skip){
        if(v instanceof EditText&&skip[0]--==0)return (EditText)v;
        if(v instanceof ViewGroup)for(int j=0;j<((ViewGroup)v).getChildCount();j++){
            EditText t=field(((ViewGroup)v).getChildAt(j),skip);if(t!=null)return t;
        }
        return null;
    }
    private void enter(int i,String value)throws Exception{
        check(await(()->dialog("保存")!=null),"editor ready");
        runOnMainSync(()->field(dialog("保存").getRootView(),new int[]{i}).setText(value));
    }
    private final LocalDate day=LocalDate.of(2026,12,14);
    private void local()throws Exception{
        exists("林知夏，欢迎回来");
        check(!screen.calendarAccess(),"no calendar access");
        check(screen.ui.book.all.size()==69,"full 69 after migrating selective export");
        tap("日历与 ICS");exists("写入日历 · 51");exists("3 / 4 门");
        press("返回");exists("全部课程");tap("全部课程");exists("示例物流课");exists("免听");exists("网课");
        tap("示例物流课");check(await(()->dialog("18 次课")!=null),"all past lessons");click("关闭");press("返回");
        runOnMainSync(()->screen.ui.pickDay(day));exists("大学英语");
        tap("大学英语");click("换教室与提醒");enter(0,"赭山校区 教学楼1305");enter(1,"带教材");
        click("保存");exists("换教室");
        tap("添加提醒");click("期末考试");enter(0,"概率论与数理统计");enter(1,"田楼 8119");click("保存");click("仍然保存");exists("时间重叠");
        exists("期末考试");
        check(screen.ui.book.all.size()==70,"one exam");
        check(screen.ui.book.on(day.plusWeeks(1)).stream().noneMatch(e->e.place.contains("1305")),"one-off only");
        tap("提醒与闹钟");exists("早起闹钟");
        tap("课前提醒");click("提前 15 分钟");exists("接下来的提醒");
        tap("早起闹钟");click("提前 45 分钟");
        click("应用自动响铃 · 随课表排期");
        tap("午休闹钟");click("提前 30 分钟");
        waitForIdleSync();
        AlarmManager alarms=screen.getSystemService(AlarmManager.class);
        check(await(()->alarms.getNextAlarmClock()!=null&&alarms.getNextAlarmClock().getTriggerTime()==Planner.millis(day,LocalTime.of(8,15))),"actual 08:15 next wake");
        check(PlannerStore.read(screen).wakes.stream().anyMatch(s->s.at==Planner.millis(day,LocalTime.of(13,30))),"afternoon before class");
        capture("alerts60.png");press("返回");
        check(await(()->imageLoaded(screen.ui.panel)),"photo");waitForIdleSync();capture("home60.png");
        tap("全部课程");exists("免听");waitForIdleSync();capture("courses60.png");
    }
    private void restored()throws Exception{
        exists("林知夏，欢迎回来");
        check(!screen.calendarAccess(),"calendar still denied");
        check(screen.ui.book.all.size()==70,"restored independent events");
        runOnMainSync(()->screen.ui.pickDay(day));exists("教学楼1305");exists("期末考试");
        tap("提醒与闹钟");exists("提前 45 分钟");exists("提前 30 分钟");
        waitForIdleSync();capture("dark60.png");
        tap("试听 5 秒");
        check(await(()->WakeService.ringing),"MediaPlayer started");
        check(await(()->!WakeService.ringing),"test stops");
        long now=System.currentTimeMillis();
        PlannerStore.save(screen,new Planner.Edit("manual:probe",Planner.NOTE,"到时测试","会议室","",now+12500,now+120000,0));
        NotificationManager n=screen.getSystemService(NotificationManager.class);
        check(await(()->java.util.Arrays.stream(n.getActiveNotifications()).anyMatch(r->"manual:probe".equals(r.getTag()))),"real reminder received");
        n.cancel("manual:probe",70);PlannerStore.remove(screen,"manual:probe");
    }
    @Override public void onStart(){
        int code=Activity.RESULT_CANCELED;
        Bundle result=new Bundle();
        try{
            check(Build.FINGERPRINT.contains("sdk_"),"isolated SDK emulator only");
            if(phase.equals("resume"))PlannerStore.remove(getTargetContext(),"manual:probe");
            screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            if(phase.equals("seed"))local();
            else if(phase.equals("resume"))restored();
            else throw new AssertionError("missing phase");
            code=Activity.RESULT_OK;result.putString("status","PASS "+phase);
        }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}
        finish(code,result);
    }
}
