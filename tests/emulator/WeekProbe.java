package ahnu.timetable;
import java.time.LocalDate;
import java.util.Map;
import android.view.inspector.WindowInspector;
import android.database.Cursor;
import android.provider.CalendarContract.Events;
import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class WeekProbe extends Instrumentation {
    private String suffix="";
    @Override public void onCreate(Bundle b){
        super.onCreate(b);suffix=b==null?"":b.getString("suffix","");start();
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
        final View v=file.startsWith("guide")?dialog("怎样导入课表？").getRootView():screen.ui.panel;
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
    private String sample(int i,String day,int from,int to,String room){
        String[] names={"概率论与数理统计","管理信息系统","宏观经济学","运筹学","会计学原理","Python 程序设计"};
        return names[i]+"\n"+(98200310+i)+"公共基础课程\n总课时("+(to-from+1)*4+")已安排课时("+(to-from+1)*4+")\n授课教师：示例教师\n一班 14~17周 周"+day+
            " 第"+from+"节~第"+to+"节 赭山校区 "+room+" 示例教师\n";
    }
    private void exporter() throws Exception {
        java.io.File file=java.io.File.createTempFile("calendar-check",".ics",screen.getCacheDir());
        ActivityMonitor monitor=new ActivityMonitor(){
            @Override public ActivityResult onStartActivity(Intent it){
                if(!Intent.ACTION_CREATE_DOCUMENT.equals(it.getAction()))return null;
                Intent result=new Intent().setData(android.net.Uri.fromFile(file));
                return new ActivityResult(Activity.RESULT_OK,result);
            }
        };
        try{
            addMonitor(monitor);tap("导出 ICS");
            check(await(()->file.length()>0),"private ICS written");
            waitForIdleSync();
            String text=new String(java.nio.file.Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8);
            check(text.startsWith("BEGIN:VCALENDAR") && text.endsWith("END:VCALENDAR\r\n"),"complete ICS file");
            check(text.split("BEGIN:VEVENT").length==25 && text.contains("DTSTART:20261215T015000Z"),"24 correct times");
            check(text.split("田楼8119",-1).length==4 && !text.contains("一班"),"three original rooms and no class metadata");
            check(text.split("测试教学楼501",-1).length==2&&!text.contains("私人备注"),"one new room, no private notes");
        }finally{removeMonitor(monitor);file.delete();}
    }
    @Override public void onStart(){
        LocalDate term=LocalDate.of(2026,8,31);
        String sample=sample(0,"二",3,5,"田楼8119")+sample(1,"二",6,8,"教学楼1502")
                +sample(2,"四",3,4,"教学楼1703")+sample(3,"三",3,5,"教学楼1403")
                +sample(4,"四",6,7,"教学楼1313")+sample(5,"二",1,2,"科技楼（北）402");
        CalendarStore db=new CalendarStore(getTargetContext());
        boolean clean=false;
        int code=Activity.RESULT_CANCELED;
        Bundle result=new Bundle();
        try{
            check(Build.FINGERPRINT.contains("sdk_") && db.owned(term).isEmpty(),"use only an empty SDK emulator");
            clean=true;
            screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            check(await(()->find(screen.ui.panel,"从教务系统导入")!=null&&imageLoaded(screen.ui.panel)),"empty home");
            press("导入说明");
            check(await(()->dialog("我的课表")!=null&&dialog("全部课程")!=null&&dialog("课程与教材")!=null
                    &&dialog("左上角")!=null&&dialog("右上角")!=null&&dialog("读取课表")!=null),"four guide steps");
            waitForIdleSync();capture("guide40.png");
            runOnMainSync(()->dialog("关闭").performClick());
            runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text",sample,"monday",term.toString()),null));
            check(await(()->find(screen.ui.panel,"日历与 ICS")!=null),"local week");tap("日历与 ICS");
            tap("整学期");check(await(()->find(screen.ui.panel,"写入日历 · 24")!=null),"multi-course total");
            if(suffix.isEmpty()){
                Planner.Entry target=PlannerStore.read(screen).entries.stream().filter(e->e.item.title.contains("概率论")).findFirst().get();
                PlannerStore.save(screen,new Planner.Edit(target.key,Planner.ROOM,target.item.title,"测试教学楼501","私人备注",
                    target.item.start,target.item.end,30));
                runOnMainSync(()->screen.ui.redraw());
                check(await(()->find(screen.ui.panel,"测试教学楼501")!=null),"changed room in preview");
                exporter();
            }
            runOnMainSync(()->screen.ui.back());
            press("设置");tap("清除本机课表");check(await(()->dialog("清除课表")!=null),"clear prompt");
            runOnMainSync(()->dialog("清除课表").performClick());
            check(await(()->screen.ui.data==null&&!screen.hasCopy()),"cleared");
            Schedule model=Schedule.parse(sample,term);
            Map<String,CourseCalendar.TimeRange> times=new java.util.HashMap<>();
            for(Schedule.Row r:model.rows)times.put(r.id,BellSchedule.suggested(term).at(r));
            db.write(term,model.chooseByDate(times.keySet(),times,20));
            runOnMainSync(()->screen.refreshHome());
            check(await(()->screen.ui.book.all.size()==24),"loaded calendar");
            LocalDate now=LocalDate.now(Schedule.CHINA);
            if(!Agenda.monday(now).equals(LocalDate.of(2026,12,7))){
                // A deterministic date in the test term when rerunning in a later year.
                runOnMainSync(()->screen.ui.pickDay(LocalDate.of(2026,12,8)));
            }
            press("下一周");
            check(await(()->accessible(screen.ui.panel,"12月15日 星期二")!=null),"week changed");
            press("12月15日 星期二，");
            check(await(()->find(screen.ui.panel,"概率论")!=null && find(screen.ui.panel,"田楼8119")!=null),"Tuesday classes");
            waitForIdleSync();capture("week40.png");
            press("12月16日 星期三，");
            check(await(()->find(screen.ui.panel,"运筹学")!=null && find(screen.ui.panel,"概率论")==null),"weekday");
            press("12月15日 星期二，");
            tap("概率论与数理统计");
            check(await(()->dialog("移除此课次")!=null&&dialog("田楼8119")!=null),"detail");
            runOnMainSync(()->dialog("移除此课次").performClick());
            check(await(()->dialog("确认移除")!=null),"confirm removal");
            runOnMainSync(()->dialog("确认移除").getRootView().findViewById(android.R.id.button2).performClick());
            check(await(()->dialog("确认移除")==null),"cancel dialog dismissed");
            check(db.owned(term).size()==24,"cancel preserves all");
            tap("概率论与数理统计");check(await(()->dialog("移除此课次")!=null),"detail retry");
            runOnMainSync(()->dialog("移除此课次").performClick());
            check(await(()->dialog("确认移除")!=null),"confirm removal");
            runOnMainSync(()->dialog("确认移除").performClick());
            check(await(()->screen.ui.book.all.size()==23&&find(screen.ui.panel,"概率论")==null),"remove single");
            check(db.owned(term).size()==23,"one removed");
            press("上一周");check(await(()->accessible(screen.ui.panel,"12月8日 星期二")!=null),"previous week");
            press("12月8日 星期二，");check(await(()->find(screen.ui.panel,"概率论")!=null),"other weeks remain");
            if(!now.equals(LocalDate.of(2026,12,8))){
                tap("回今天");check(await(()->find(screen.ui.panel,"回今天")==null),"today");
            }
            code=Activity.RESULT_OK;
        }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}
        finally{
            if(clean)try{
                Map<String,Long> rows=db.owned(term);
                for(String key:rows.keySet())check(key.startsWith(CalendarStore.PREFIX+term+"/982003"),"test records only");
                if(!rows.isEmpty())db.remove(term,rows);
            }catch(Throwable t){code=Activity.RESULT_CANCELED;result.putString("cleanup",t.toString());}
        }
        if(code==Activity.RESULT_OK)result.putString("status","PASS native guide, "+(suffix.isEmpty()?"ICS file, ":"")+"draft, browse week, details, cancel, remove one, return today, cleanup");
        finish(code,result);
    }
}
