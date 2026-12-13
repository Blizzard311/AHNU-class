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

public final class SeasonProbe extends Instrumentation {
    private boolean deny;
    @Override public void onCreate(Bundle b){
        super.onCreate(b);deny=b!=null && "true".equals(b.getString("deny"));start();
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
        final View v=screen.ui.panel;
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
    private View confirm(){
        for(View window:WindowInspector.getGlobalWindowViews()){
            if(window==screen.getWindow().getDecorView())continue;
            View button=window.findViewById(android.R.id.button1);
            if(button instanceof TextView && "写入日历".contentEquals(((TextView)button).getText()))return button;
        }
        return null;
    }
    private boolean dialogVisible(){
        boolean[] shown={false};
        runOnMainSync(()->shown[0]=dialog("未授权日历")!=null);
        return shown[0];
    }
    private boolean declinePermissions() throws Exception {
        UiAutomation automation=getUiAutomation();
        android.accessibilityservice.AccessibilityServiceInfo info=automation.getServiceInfo();
        info.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
        automation.setServiceInfo(info);
        for(int n=0;n<130;n++){
            if(screen.checkSelfPermission(android.Manifest.permission.READ_CALENDAR)!=0 && dialogVisible())return true;
            android.view.accessibility.AccessibilityNodeInfo root=automation.getRootInActiveWindow();
            if(root!=null && "com.android.permissioncontroller".contentEquals(String.valueOf(root.getPackageName()))){
                for(String id:new String[]{"permission_deny_button","permission_deny_and_dont_ask_again_button"}){
                    for(android.view.accessibility.AccessibilityNodeInfo node:root.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/"+id)){
                        if(node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))return true;
                    }
                }
            }
            Thread.sleep(400);
        }
        return false;
    }
    private void permissionTest(String sample, LocalDate monday) throws Exception {
        check(screen.checkSelfPermission(android.Manifest.permission.READ_CALENDAR)!=0,"revoke first");
        runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text",sample,"monday",monday.toString()),null));
        check(await(()->screen.ui.data!=null),"preview without permissions");
        tap("日历与 ICS");tap("整学期");tap("写入日历 · 3");
        check(await(()->confirm()!=null),"confirmation before permission request");
        runOnMainSync(()->confirm().performClick());
        check(declinePermissions(),"decline Android permission dialog");
        check(await(()->dialog("未授权日历")!=null),"denied, ICS available");
        runOnMainSync(()->dialog("知道了").performClick());
        check(screen.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR)!=0,"write remains denied");
        java.util.concurrent.atomic.AtomicBoolean exporting=new java.util.concurrent.atomic.AtomicBoolean(false);
        ActivityMonitor monitor=new ActivityMonitor(){
            @Override public ActivityResult onStartActivity(Intent it){
                if(!Intent.ACTION_CREATE_DOCUMENT.equals(it.getAction()))return null;
                exporting.set("text/calendar".equals(it.getType()));
                return new ActivityResult(Activity.RESULT_CANCELED,null);
            }
        };
        addMonitor(monitor);tap("导出 ICS");
        check(await(exporting::get),"ICS request intercepted");
        waitForIdleSync();removeMonitor(monitor);
        tap("写入日历 · 3");check(await(()->confirm()!=null),"retry after export cancellation");
        runOnMainSync(()->dialog("取消").performClick());
    }
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            if(!Build.FINGERPRINT.contains("sdk_")&&!Build.MODEL.contains("sdk_"))
                throw new IllegalStateException("Disposable emulator required");
            LocalDate monday=LocalDate.of(2026,8,31);
            CalendarStore db=new CalendarStore(getTargetContext());
            if(!deny)check(db.owned(monday).isEmpty(),"Require empty emulator term");
            screen=(MainActivity)startActivitySync(new Intent(getTargetContext(),MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            check(await(()->find(screen.ui.panel,"从教务系统导入")!=null && imageLoaded(screen.ui.panel)),"home");
            check(find(screen.ui.panel,"粘贴")==null && find(screen.ui.panel,"分享")==null,"no free text entry");
            String sample="管理信息系统\n90514180公共基础课程\n总课时(9)已安排课时(9)\n授课教师：示例教师\n一班 8~9周 周一 第六节~第八节 赭山校区 教学楼1502 示例教师;\n16周 周一 第六节~第八节 赭山校区 教学楼1502 示例教师";
            if(deny){
                permissionTest(sample,monday);
                result.putString("status","PASS OS permission denial, ICS picker request, cancel and retry");
                finish(Activity.RESULT_OK,result);return;
            }
            check(await(()->find(screen.ui.panel,"冬令时")!=null||find(screen.ui.panel,"夏令时")!=null),"clock chip");
            waitForIdleSync();capture("home40.png");
            runOnMainSync(()->((View)find(screen.ui.panel,"作息时间").getParent()).performClick());
            check(await(()->find(screen.ui.panel,"2027-04-06")!=null && find(screen.ui.panel,"2026-10-26")!=null && imageLoaded(screen.ui.panel)),"rules");
            check(await(()->find(screen.ui.panel,"夏令时")!=null&&find(screen.ui.panel,"冬令时")!=null),"season names");
            waitForIdleSync();capture("bells40.png");
            runOnMainSync(()->{screen.ui.back();screen.ui.receive("collected",MainActivity.json("text",sample,"monday",monday.toString()),null);});
            check(await(()->screen.ui.data!=null && screen.ui.data.rows.size()==3),"parsed three");
            tap("日历与 ICS");tap("整学期");
            check(await(()->find(screen.ui.panel,"写入日历 · 3")!=null),"all term");
            tap("选择课程");
            check(await(()->find(screen.ui.panel,"全不选")!=null),"course selector");
            tap("全不选");
            check(await(()->find(screen.ui.panel,"写入日历 · 0")!=null&&!find(screen.ui.panel,"写入日历 · 0").isEnabled()),"prevent empty writes");
            tap("全选");tap("选择课程");
            check(await(()->find(screen.ui.panel,"14:30")!=null && find(screen.ui.panel,"14:00")!=null),"season-specific preview");
            tap("时间与提醒");check(await(()->find(screen.ui.panel,"冬令时 · 第 6-8 节")!=null),"season editor");
            tap("时间与提醒");
            tap("14:30");check(await(()->find(screen.ui.panel,"写入日历 · 2")!=null),"exclude one");
            runOnMainSync(()->screen.ui.setMonday(monday.plusWeeks(1)));
            check(await(()->screen.ui.data!=null && screen.ui.data.monday.equals(monday.plusWeeks(1))
                && find(screen.ui.panel,"写入日历 · 2")!=null && find(screen.ui.panel,"14:30")==null),"rebase preserves skipped lesson");
            runOnMainSync(()->screen.ui.setMonday(monday));
            check(await(()->screen.ui.data!=null && screen.ui.data.monday.equals(monday)
                && find(screen.ui.panel,"写入日历 · 2")!=null && find(screen.ui.panel,"14:30")!=null),"rebase back");
            runOnMainSync(()->screen.ui.back());
            check(await(()->find(screen.ui.panel,"日历与 ICS")!=null),"resume available");
            runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text","无课表","monday","2027-02-22"),null));
            check(await(()->dialog("请检查后重试")!=null),"bad second import rejected");
            runOnMainSync(()->dialog("知道了").performClick());
            check(await(()->screen.ui.data!=null && screen.ui.data.monday.equals(monday)),"original data preserved");
            tap("日历与 ICS");
            check(await(()->find(screen.ui.panel,"写入日历 · 2")!=null),"skipped lesson still skipped");
            tap("选择课程");
            check(await(()->find(screen.ui.panel,"重新勾选当前范围内的 1 次课")!=null),"restore available");
            tap("重新勾选当前范围内的 1 次课");tap("选择课程");
            check(await(()->find(screen.ui.panel,"写入日历 · 3")!=null),"select again");
            waitForIdleSync();capture("review40.png");
            runOnMainSync(()->{
                View submit=find(screen.ui.panel,"写入日历 · 3");submit.performClick();submit.performClick();
            });
            check(await(()->confirm()!=null),"double tap");
            runOnMainSync(()->dialog("取消").performClick());
            check(await(()->confirm()==null),"one dialog only");
            check(db.owned(monday).isEmpty(),"no events on cancel");
            tap("写入日历 · 3");
            check(await(()->confirm()!=null),"native calendar confirmation");
            runOnMainSync(()->confirm().performClick());
            check(await(()->dialog("新增 3 次")!=null),"calendar sync");
            runOnMainSync(()->dialog("完成").performClick());
            CalendarStore.Entry upcoming=db.upcoming(monday.plusWeeks(8).atStartOfDay(Schedule.CHINA).toInstant().toEpochMilli());
            check(upcoming!=null&&upcoming.title.equals("管理信息系统"),"next lesson lookup");
            if(db.upcoming(System.currentTimeMillis())!=null){
                check(await(()->find(screen.ui.panel,"管理信息系统")!=null),"agenda displayed");
                waitForIdleSync();capture("next40.png");
            }
            Map<String,Long> stored=db.owned(monday);
            check(stored.size()==3,"three stored dates");
            for(int j=0;j<2;j++){
                LocalDate day=monday.plusWeeks(7+j);
                long id=stored.get(CalendarStore.PREFIX+monday+"/90514180/"+day+"/6");
                try(Cursor c=db.resolver.query(ContentUris.withAppendedId(Events.CONTENT_URI,id),new String[]{Events.DTSTART,Events.DTEND,Events.EVENT_TIMEZONE},null,null,null)){
                    check(c!=null&&c.moveToFirst(),"calendar event");
                    check("Asia/Shanghai".equals(c.getString(2)),"timezone");
                    check(c.getLong(0)==day.atTime(14,j==0?30:0).atZone(Schedule.CHINA).toInstant().toEpochMilli(),"start");
                    check(c.getLong(1)==day.atTime(16,j==0?55:25).atZone(Schedule.CHINA).toInstant().toEpochMilli(),"end");
                }
            }
            runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text",sample,"monday",monday.toString()),null));
            check(await(()->screen.ui.data!=null),"second preview");
            tap("日历与 ICS");tap("整学期");tap("写入日历 · 3");
            check(await(()->dialog("所选课次已是最新")!=null && dialog("未变 3 次")!=null),"no-op sync");
            runOnMainSync(()->dialog("完成").performClick());
            check(await(()->screen.ui.data==null),"close no-op draft");
            String moved=sample.replace("教学楼1502","教学楼1712");
            runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text",moved,"monday",monday.toString()),null));
            check(await(()->screen.ui.data!=null),"third preview");
            tap("日历与 ICS");tap("整学期");tap("写入日历 · 3");
            check(await(()->confirm()!=null && dialog("更新 3 次")!=null&&dialog("教学楼1712")!=null),"diff and room example");
            runOnMainSync(()->confirm().performClick());
            check(await(()->dialog("日历已更新")!=null),"room changes committed");
            runOnMainSync(()->dialog("完成").performClick());
            check(stored.equals(db.owned(monday)),"room change kept event IDs");
            check(db.agenda().all.get(0).place.contains("1712"),"room changed in agenda");
            if(LocalDate.now(Schedule.CHINA).isBefore(monday.plusWeeks(15))){
                String shifted=moved.replace("16周 周一","16周 周二");
                runOnMainSync(()->screen.ui.receive("collected",MainActivity.json("text",shifted,"monday",monday.toString()),null));
                check(await(()->screen.ui.data!=null),"shifted lesson preview");
                tap("日历与 ICS");tap("整学期");tap("写入日历 · 3");
                check(await(()->confirm()!=null && dialog("找不到 1 次")!=null&&dialog("2026-12-14  14:00")!=null),"old lesson date");
                runOnMainSync(()->confirm().performClick());
                check(await(()->dialog("查看旧课")!=null),"review action");
                runOnMainSync(()->dialog("查看旧课").performClick());
                check(await(()->find(screen.ui.panel,"12月14日  星期一")!=null&&find(screen.ui.panel,"教学楼1712")!=null),"jump to old day");
                Map<String,Long> allNow=db.owned(monday);
                check(allNow.size()==4 && allNow.entrySet().containsAll(stored.entrySet()),"old course retained");
                stored=allNow;
            }
            db.remove(monday,stored);
            check(db.owned(monday).isEmpty()&&db.upcoming(0)==null,"cleanup");
            result.putString("status","PASS two photos, rebase, invalid input, resume exclusions, double tap, cancel, cross-season, next, readback, unchanged reimport, changed room, cleanup");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable t){result.putString("error",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);}
    }
}
