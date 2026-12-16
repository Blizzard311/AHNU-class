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

public final class ImportProbe extends Instrumentation {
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
    private static final String PAGE=
        "示例物流课\n90211082专业基础课程\n总课时(34)已安排课时(36)\n授课教师：周老师\n示例班 1~9周 周三 第一节~第二节 赭山校区 教学楼1703 周老师;\n1~9周 周五 第三节~第四节 赭山校区 教学楼1703 周老师\n"+
        "高等数学B(I)重修免听\n98111083公共基础课程\n总课时(85)已安排课时(78)\n授课教师：周老师\n示例班 5~17周 周一 第六节~第八节 赭山校区 教学楼1206 周老师;\n5~17周 周四 第三节~第五节 赭山校区 教学楼1201 周老师\n"+
        "创新思维训练\n98111084网络课程\n总课时(20)已安排课时(0)\n授课教师：示例教师\n"+
        "时代音画\n98111085网络课程\n总课时(20)\n授课教师：示例教师\n"+
        "大学英语(III)\n98111086公共基础课程\n总课时(34)已安排课时(34)\n授课教师：示例教师\n示例班 1~17周 周一 第三节~第四节 赭山校区 田楼8419 示例教师\n"+
        "中国近现代史纲要\n98111087公共基础课程\n总课时(51)已安排课时(51)\n授课教师：示例教师\n示例班 1~17周 周一 第六节~第八节 赭山校区 教学楼1593 示例教师\n"+
        "概率论与数理统计\n98111088公共基础课程\n总课时(51)已安排课时(51)\n授课教师：示例教师\n示例班 1~17周 周二 第三节~第五节 赭山校区 田楼8119 示例教师\n";
    private boolean has(String s){return find(screen.ui.panel,s)!=null;}
    private void assertTestOnly(LocalDate term,Map<String,Long> records){
        java.util.Set<String> allowed=new java.util.HashSet<>();
        for(Schedule.Row r:Schedule.parse(PAGE,term).rows)if(r.course.selectable())allowed.add(CalendarStore.PREFIX+r.id);
        check(allowed.size()==69&&allowed.containsAll(records.keySet()),"test records only");
    }
    private int count(View v,String text){
        int n=v instanceof TextView&&((TextView)v).getText().toString().contains(text)?1:0;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)n+=count(g.getChildAt(i),text);
        }
        return n;
    }
    private void clickDialog(String text){runOnMainSync(()->dialog(text).performClick());}
    // Each phase runs in a separate process. Force-stop between phases on an empty
    // SDK emulator. Deny calendar in seed/resume, grant both in save/archive.
    private void resumeTest(LocalDate term,CalendarStore db)throws Exception{
        screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        if(phase.equals("seed")){
            check(!screen.calendarAccess(),"calendar denied");
            check(await(()->has("从教务系统导入")),"empty home");
            runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text",PAGE,"student","林知夏","monday",term.toString()),null));
            check(await(()->has("日历与 ICS")),"local first");tap("日历与 ICS");
            check(await(()->has("4 / 4 门")&&screen.ui.data.warnings.isEmpty()),"initial counts");
            tap("整学期");tap("选择课程");tap("大学英语");tap("选择课程");
            check(await(()->has("3 / 4 门")&&has("写入日历 · 52")),"whole course deselected");
            tap("08:00");check(await(()->has("写入日历 · 51")),"one date removed");
            return;
        }
        if(phase.equals("archive")){
            check(await(()->has("日历与 ICS")&&screen.ui.book.all.size()==69),"archived local term");
            tap("日历与 ICS");check(await(()->has("写入日历 · 51")&&has("3 / 4 门")),"archived exclusions");
            press("返回");
            check(await(()->has("日历与 ICS")&&!has("继续核对")&&screen.ui.book.all.size()==69&&screen.ui.book.all.stream().allMatch(x->x.id<0)),"back preserves full schedule");
            press("设置");tap("清除本机课表");
            check(await(()->dialog("清除课表")!=null),"privacy prompt");clickDialog("清除课表");
            check(await(()->screen.ui.data==null&&!has("日历与 ICS")&&!has("继续核对")),"local copy cleared");
            check(!screen.getSharedPreferences("local_course",0).contains("copy"),"archive deleted");
            Map<String,Long> records=db.owned(term);
            check(records.size()==51,"clear preserved calendar");
            assertTestOnly(term,records);
            db.remove(term,records);check(db.owned(term).isEmpty(),"test cleanup");
            press("设置");tap("清除欢迎语姓名");
            return;
        }
        check(await(()->has("日历与 ICS")&&has("林知夏，欢迎回来")&&screen.ui.book.all.size()==69),"local weekly view");
        check(screen.ui.book.all.stream().noneMatch(e->e.title.contains("高等数学")||e.id>=0),"local only");
        if(phase.equals("resume")){
            check(!screen.calendarAccess(),"no permission needed");
            runOnMainSync(()->screen.ui.pickDay(LocalDate.of(2026,12,14)));
            check(await(()->has("中国近现代史纲要")&&imageLoaded(screen.ui.panel)),"offline day");
            waitForIdleSync();capture("local60.png");
        }
        tap("日历与 ICS");
        check(await(()->has("写入日历 · 51")&&has("3 / 4 门")&&!has("78/85")),"scope, schedule and exclusions");
        if(phase.equals("resume")){
            runOnMainSync(()->screen.ui.setMonday(term.plusWeeks(1)));
            check(await(()->screen.ui.data.monday.equals(term.plusWeeks(1))&&has("写入日历 · 51")),"rebase stored rows");
            runOnMainSync(()->screen.ui.setMonday(term));
            check(await(()->screen.ui.data.monday.equals(term)&&has("写入日历 · 51")),"rebase back");
            runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text","无效的网页","monday","2027-02-22"),null));
            check(await(()->dialog("请检查后重试")!=null),"invalid replacement rejected");
            clickDialog("知道了");return;
        }
        check(phase.equals("save")&&db.owned(term).isEmpty(),"empty device calendar");
        tap("写入日历 · 51");
        check(await(()->dialog("写入 51 次课？")!=null),"confirm after relaunch");
        clickDialog("写入日历");check(await(()->dialog("日历已更新")!=null),"actual write");
        clickDialog("完成");check(await(()->has("日历与 ICS")&&screen.ui.book.all.size()==69),"review complete");
        check(db.owned(term).size()==51,"saved size");
    }
    @Override public void onStart(){
        LocalDate term=LocalDate.of(2026,8,31);
        CalendarStore db=new CalendarStore(getTargetContext());
        boolean clean=false;
        int code=Activity.RESULT_CANCELED;
        Bundle result=new Bundle();
        try{
            check(Build.FINGERPRINT.contains("sdk_"),"use an SDK emulator");
            if(!phase.isEmpty()){
                resumeTest(term,db);
                result.putString("status","PASS "+phase);
                finish(Activity.RESULT_OK,result);return;
            }
            check(db.owned(term).isEmpty(),"empty test term");
            clean=true;
            screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            check(await(()->find(screen.ui.panel,"从教务系统导入")!=null&&imageLoaded(screen.ui.panel)),"empty home");
            runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text",PAGE,"student","林知夏","monday",term.toString()),null));
            check(await(()->has("林知夏，欢迎回来")&&has("日历与 ICS")),"local greeting");
            tap("日历与 ICS");check(await(()->has("示例物流课")),"all courses");
            check(await(()->find(screen.ui.panel,"网课 2 门")!=null&&find(screen.ui.panel,"免听")!=null&&find(screen.ui.panel,"重修")!=null),"labels");
            check(await(()->find(screen.ui.panel,"18 次课")!=null&&find(screen.ui.panel,"10月30日")!=null),"last day");
            check(await(()->find(screen.ui.panel,"4 / 4 门")!=null&&screen.ui.data.warnings.isEmpty()),"default selection");
            check(await(()->imageLoaded(screen.ui.panel)),"cover loaded");
            waitForIdleSync();capture("review60.png");
            tap("写入日历 · 6");
            check(await(()->dialog("写入 6 次课？")!=null && dialog("提前 20 分钟提醒")!=null),"write confirmation");
            check(await(()->dialog("仅处理")==null&&dialog("未勾选的日程")==null &&dialog("更新 0 次")==null),"concise confirmation");
            waitForIdleSync();capture("confirm60.png");
            clickDialog("取消");check(await(()->dialog("写入 6 次课？")==null),"cancel");
            check(db.owned(term).isEmpty(),"cancel made no changes");
            tap("示例物流课");
            check(await(()->dialog("总课时 34，已安排 36")!=null&&dialog("教学楼1703")!=null&&dialog("周老师")!=null),"details");
            waitForIdleSync();capture("past60.png");
            runOnMainSync(()->dialog("关闭").performClick());
            tap("整学期");check(await(()->find(screen.ui.panel,"写入日历 · 69")!=null),"all occurrences except exempt and online");
            tap("选择课程");check(await(()->find(screen.ui.panel,"总课时 34，已安排 36")!=null),"hour counts");
            check(await(()->count(screen.ui.panel,"高等数学")==1&&find(screen.ui.panel,"78/85")==null),"only one read-only exempt row");
            tap("全不选");check(await(()->has("写入日历 · 0")),"empty list");
            tap("全选");check(await(()->has("写入日历 · 69")&&has("4 / 4 门")),"select all skips exempt");
            tap("选择课程");
            Schedule model=Schedule.parse(PAGE,term);
            Map<String,CourseCalendar.TimeRange> times=new java.util.HashMap<>();
            for(Schedule.Row r:model.rows)if(!r.course.exempt)times.put(r.id,BellSchedule.suggested(term).at(r));
            java.util.List<Schedule.Event> selected=model.chooseByDate(times.keySet(),times,20);
            db.write(term,selected);
            check(db.owned(term).size()==69,"69 stored");
            check(db.agenda().all.stream().filter(x->x.title.equals("示例物流课")).count()==18,"all 18 stored");
            long id=db.agenda().all.get(0).id;
            // Simulate the old package marker on just one synthetic event in our own calendar.
            ContentValues mark=new ContentValues();mark.put(Events.CUSTOM_APP_PACKAGE,"io.github.blizzard311.kexu");
            check(db.resolver.update(ContentUris.withAppendedId(Events.CONTENT_URI,id),mark,null,null)==1,"legacy fixture");
            check(db.agenda().all.size()==69&&db.inspect(model,selected).same==69,"read old and current together");
            check(db.write(term,selected).contains("未变 69 次")&&db.owned(term).size()==69,"legacy reimport without duplicates");
            runOnMainSync(()->screen.ui.receive("unchanged",MainActivity.json(),model));
            runOnMainSync(()->screen.refreshHome());
            check(await(()->find(screen.ui.panel,"林知夏，欢迎回来")!=null&&screen.ui.book.all.size()==69),"home and name");
            runOnMainSync(()->screen.ui.pickDay(LocalDate.of(2026,12,14)));
            check(await(()->find(screen.ui.panel,"大学英语")!=null&&imageLoaded(screen.ui.panel)),"week and campus image");
            waitForIdleSync();capture("home60.png");
            press("设置");check(await(()->find(screen.ui.panel,"清除欢迎语姓名")!=null),"privacy setting");
            tap("清除欢迎语姓名");check(await(()->screen.greetingName().isEmpty()),"name cleared");
            press("返回");check(await(()->find(screen.ui.panel,"林知夏")==null),"cleared in home");
            press("设置");tap("清除本机课表");
            check(await(()->dialog("清除课表")!=null),"local cleanup dialog");
            clickDialog("清除课表");
            check(await(()->!screen.hasCopy()),"local test copy removed");
            code=Activity.RESULT_OK;
        }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));}
        finally{
            if(clean)try{
                Map<String,Long> rows=db.owned(term);
                assertTestOnly(term,rows);
                if(!rows.isEmpty())db.remove(term,rows);
                check(db.owned(term).isEmpty(),"cleanup");
            }catch(Throwable t){code=Activity.RESULT_CANCELED;result.putString("cleanup",t.toString());}
        }
        if(code==Activity.RESULT_OK)result.putString("status","PASS greeting, name removal, tags, 18 logistics, 69 total, legacy marker, dedup, cleanup");
        finish(code,result);
    }
}
