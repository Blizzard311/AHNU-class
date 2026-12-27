package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.view.inspector.WindowInspector;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.*;
import java.time.*;

/** Check actual Android text layout. The sample term only exists in the SDK activity. */
public final class ClockLayoutProbe extends Instrumentation {
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    private MainActivity screen;
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    // Pass view assertions to the instrumentation runner without crashing the target activity.
    private void onUi(Runnable action){
        Throwable[] failure={null};
        runOnMainSync(()->{
            try{action.run();}catch(AssertionError|RuntimeException e){failure[0]=e;}
        });
        if(failure[0]!=null)throw new AssertionError("layout check failed",failure[0]);
    }
    private TextView find(View v,String label){
        if(v instanceof TextView&&label.contentEquals(((TextView)v).getText()))return (TextView)v;
        if(v instanceof ViewGroup){
            ViewGroup children=(ViewGroup)v;
            for(int i=0;i<children.getChildCount();i++){
                TextView found=find(children.getChildAt(i),label);
                if(found!=null)return found;
            }
        }
        return null;
    }
    private TextView caption(String label){
        TextView t=find(screen.ui.panel,label);
        check(t!=null&&t.getLayout()!=null&&t.getLineCount()==1&&t.getLayout().getEllipsisCount(0)==0,
            "truncated or split: "+label);
        return t;
    }
    private void activate(String label){
        View control=caption(label);
        while(!control.isClickable()&&control.getParent() instanceof View)control=(View)control.getParent();
        check(control.performClick(),"cannot activate: "+label);
    }
    private void capture(String name)throws Exception{capture(name,screen.ui.panel);}
    private void capture(String name,View panel)throws Exception{
        waitForIdleSync();
        Bitmap[] picture={null};
        onUi(()->{
            picture[0]=Bitmap.createBitmap(panel.getWidth(),panel.getHeight(),Bitmap.Config.ARGB_8888);
            panel.draw(new Canvas(picture[0]));
        });
        try(FileOutputStream out=new FileOutputStream(new File(screen.getCacheDir(),name+".png"))){
            check(picture[0].compress(Bitmap.CompressFormat.PNG,100,out),"snapshot");
        }finally{picture[0].recycle();}
    }
    private void checkDialog(long at,boolean wake,String name)throws Exception{
        onUi(()->{
            if(wake)SystemAlarm.confirmWake(screen,at,"早起闹钟 · 概率论与数理统计");
            else SystemAlarm.confirm(screen,at,"大学英语");
        });
        checkButtons(name,true);
    }
    private void checkButtons(String name,boolean neutral)throws Exception{
        waitForIdleSync();
        View[] dialog={null};
        onUi(()->{
            for(View v:WindowInspector.getGlobalWindowViews()){
                if(v.findViewById(android.R.id.button1)!=null)dialog[0]=v;
            }
        });
        check(dialog[0]!=null,"missing dialog: "+name);
        capture(name,dialog[0]);
        onUi(()->{
            for(int id:new int[]{android.R.id.button1,android.R.id.button2,android.R.id.button3}){
                if(!neutral&&id==android.R.id.button3)continue;
                TextView button=dialog[0].findViewById(id);
                Rect bounds=new Rect();
                check(button.getGlobalVisibleRect(bounds)&&bounds.width()==button.getWidth()&&bounds.height()==button.getHeight()
                        &&button.getLineCount()==1&&button.getLayout().getEllipsisCount(0)==0,
                    "clipped button: "+button.getText());
            }
            dialog[0].findViewById(android.R.id.button2).performClick();
        });
        waitForIdleSync();
    }
    private static String lesson(int number,String name,String weekday,int first,int last,String room){
        return name+"\n"+(98200310+number)+" 公共基础课程\n总课时(2)已安排课时(2)\n授课教师：示例教师\n"+
            "一班 16周 周"+weekday+" 第"+first+"节~第"+last+"节 赭山校区 "+room+" 示例教师\n";
    }
    @Override public void onStart(){
        Bundle b=new Bundle();int code=Activity.RESULT_CANCELED;
        try{
            Context c=getTargetContext();
            check(Build.FINGERPRINT.contains("sdk_")&&c.getPackageName().endsWith(".dev"),"SDK debug only");
            check(!c.getSharedPreferences("local_course",0).contains("copy"),"empty SDK timetable required");
            screen=(MainActivity)startActivitySync(new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            LocalDate today=LocalDate.now(Schedule.CHINA);
            String weekday="一二三四五六日".substring(today.getDayOfWeek().getValue()-1,today.getDayOfWeek().getValue());
            String rows=lesson(0,"概率论与数理统计",weekday,1,2,"田楼8119")+
                lesson(1,"大学英语",weekday,3,4,"教学楼1502")+
                lesson(2,"管理信息系统",weekday,6,7,"教学楼1403")+
                lesson(3,"运筹学",weekday.equals("二")?"三":"二",6,7,"教学楼1313");
            Schedule term=Schedule.parse(rows,Agenda.monday(today).minusWeeks(15));
            SharedPreferences selection=c.getSharedPreferences("demo_layout",0);
            java.util.Set<String> codes=new java.util.HashSet<>();
            for(AhnuCourseParser.Course course:term.courses)codes.add(course.code);
            check(selection.edit().clear().putStringSet("enabled",codes).putBoolean("future",false).commit(),"sample courses");
            onUi(()->screen.ui.restore(term,selection));
            waitForIdleSync();
            capture("layout-home");
            onUi(()->{
                caption("AHNU-class");
                caption(today.getMonthValue()+"月"+today.getDayOfMonth()+"日");
                int[] row={0,0};
                caption("全部课程").getLocationInWindow(row);
                int[] other={0,0};
                for(String label:new String[]{"添加提醒","提醒与闹钟"}){
                    caption(label).getLocationInWindow(other);
                    check(Math.abs(row[1]-other[1])<=1,"unaligned quick actions");
                }
                TextView footer=caption("写入日历");
                caption("更新课表");
                caption("学期与作息");caption("08:00");
                caption(BellSchedule.range(BellSchedule.suggested(term.monday).winterOn(today),6,7).start.toString());
                ScrollView list=(ScrollView)screen.ui.panel.getChildAt(0);
                Rect initial=new Rect(),after=new Rect(),last=new Rect();
                check(footer.getGlobalVisibleRect(initial),"missing footer");
                list.scrollTo(0,list.getChildAt(0).getHeight());
                check(footer.getGlobalVisibleRect(after)&&after.equals(initial),"footer moved");
                TextView login=caption("教务登录");
                check(login.isClickable()&&login.getGlobalVisibleRect(last)&&last.height()==login.getHeight()
                    &&last.bottom<=after.top,"footer covers final action");
            });
            capture("layout-bottom");
            onUi(()->check(caption("写入日历").performClick(),"calendar selection"));
            capture("layout-write");
            onUi(()->{
                caption("写入日历");caption("剩余课程");caption("整学期");
                caption("选择课程");caption("时间与提醒");caption("选课后确认");
                caption(today.getMonthValue()+"月"+today.getDayOfMonth()+"日  星期"+weekday);
                Rect left=new Rect(),right=new Rect();
                TextView export=caption("导出日历文件"),write=caption("写入 4 次课");
                check(export.isEnabled()&&write.isEnabled()&&export.getGlobalVisibleRect(left)&&write.getGlobalVisibleRect(right)
                        &&left.width()==export.getWidth()&&right.width()==write.getWidth()&&left.height()==export.getHeight()
                        &&right.height()==write.getHeight()&&left.right<right.left&&Math.abs(left.top-right.top)<=1,
                    "calendar actions clipped or unaligned");
                activate("时间与提醒");
            });
            capture("layout-times");
            onUi(()->{
                caption("首周周一");caption("日历提醒");
                caption((BellSchedule.suggested(term.monday).winterOn(today)?"冬令时":"夏令时")+" · 第 1-2 节");
                caption("08:00");caption("09:35");
                check(screen.ui.back(),"return from calendar selection");
            });
            waitForIdleSync();
            onUi(()->{
                screen.ui.panel.getChildAt(0).scrollTo(0,0);
                activate("提醒与闹钟");
            });
            capture("layout-clock");
            if(Build.VERSION.SDK_INT>=29){
                onUi(()->check(caption("设系统闹钟").performClick(),"time picker"));
                checkButtons("layout-picker",false);
            }
            onUi(()->{
                caption("提醒与闹钟");caption("打开时钟");
                check(caption("设系统闹钟").getGlobalVisibleRect(new Rect()),"missing initial clock action");
                caption("手动提醒方式");caption("课程提醒方式");
                ScrollView list=(ScrollView)screen.ui.panel.getChildAt(1);
                int[] pos={0,0};
                caption("普通通知").getLocationInWindow(pos);
                list.scrollTo(0,pos[1]-list.getTop());
                check(caption("提醒与闹钟").getGlobalVisibleRect(new Rect()),"missing header after scroll");
            });
            capture("layout-modes");
            if(Build.VERSION.SDK_INT>=29){
                onUi(()->activate("手动提醒方式"));
                checkButtons("layout-notify",true);
                long next=(System.currentTimeMillis()/60000+120)*60000;
                checkDialog(next,true,"layout-confirm");
                checkDialog(next+3*86400000L,false,"layout-far");
            }
            onUi(()->{
                check(screen.ui.back(),"back");
            });
            b.putString("status","PASS synthetic term, single-line brand and shortcuts, unobstructed footer, calendar selection and export, clock controls, dialogs and navigation");
            code=Activity.RESULT_OK;
        }catch(Throwable e){b.putString("error",android.util.Log.getStackTraceString(e));}
        finish(code,b);
    }
}
