package ahnu.timetable;

import android.app.Application;
import android.view.View;
import android.widget.TextView;
import java.time.LocalDate;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static ahnu.timetable.IntegrationProbeTest.*;
import static org.junit.Assert.*;

/** Native glyph metrics catch clipped labels that are still present in the view tree. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=33,qualifiers="zh-rCN-w320dp-h640dp-night-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CalendarLayoutTest {
    private void layout(View page,String... labels){
        android.util.DisplayMetrics display=page.getResources().getDisplayMetrics();
        int height=display.heightPixels-Math.round(24*display.density);
        page.measure(View.MeasureSpec.makeMeasureSpec(display.widthPixels,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        page.layout(0,0,display.widthPixels,height);
        for(String label:labels){
            TextView view=(TextView)find(page,label);
            assertNotNull(label,view);
            assertEquals(label,1,view.getLineCount());
            assertEquals(label,0,view.getLayout().getEllipsisCount(0));
            assertTrue(label,view.getLayout().getLineWidth(0)<=view.getWidth()-view.getPaddingLeft()-view.getPaddingRight()+1);
        }
    }
    @Test public void enlargedText()throws Exception{verify(1.45f);}
    @Test public void doubleSizeText()throws Exception{verify(2f);}
    @Test @Config(qualifiers="zh-rCN-w360dp-h720dp-notnight-hdpi")
    public void standardText()throws Exception{verify(1f);}

    private void verify(float scale)throws Exception{
        RuntimeEnvironment.setFontScale(scale);
        Application app=RuntimeEnvironment.getApplication();
        app.getSharedPreferences("app_updates",0).edit().putBoolean("enabled",false).commit();
        try(ActivityController<MainActivity> ctrl=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=ctrl.get();flush(a);
            LocalDate day=LocalDate.now(Schedule.CHINA);
            read(a,COURSES,Agenda.monday(day));
            View page=a.ui.panel;
            layout(page,"更新课表","写入日历",day.getMonthValue()+"月"+day.getDayOfMonth()+"日");
            for(int i=0;i<7;i++){
                String date=Integer.toString(Agenda.monday(day).plusDays(i).getDayOfMonth());
                TextView number=(TextView)find(page,date);
                assertNotNull(date,number);
                float padding=number.getWidth()-number.getPaint().measureText("88");
                assertTrue("dates crowded together",padding>=6*number.getResources().getDisplayMetrics().density);
            }
            tap(page,"写入日历");tap(page,"整学期");tap(page,"时间与提醒");
            layout(page,"选课后确认","剩余课程","整学期","选择课程","时间与提醒","08:00","09:35","导出日历文件","写入 2 次课");
            tap(page,"返回");tap(page,"提醒与闹钟");
            layout(page,"设系统闹钟","打开时钟");
        }
    }
}
