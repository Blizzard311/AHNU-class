package ahnu.timetable;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.CalendarContract.*;
import java.time.*;
import java.util.*;

public class CalendarProbe extends Instrumentation {
    static void check(boolean b, String msg){if(!b)throw new AssertionError(msg);}
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    void step(String s){android.util.Log.i("AHNU-class",s);}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            CalendarStore db=new CalendarStore(getTargetContext());
            String sample="测试课\n90514180公共基础课程\n总课时(6)已安排课时(6)\n授课教师：甲老师\n一班;二班\t1~2周 周二 第三节~第五节 赭山校区 教学楼1410 甲老师";
            LocalDate monday=LocalDate.of(2027,8,30);
            Schedule model=Schedule.parse(sample,monday);
            Set<String> ids=new HashSet<>();for(Schedule.Row r:model.rows)ids.add(r.id);
            Map<String,CourseCalendar.TimeRange> times=Collections.singletonMap("3-5",new CourseCalendar.TimeRange("09:50","12:15"));
            check(db.owned(monday).isEmpty(),"unexpected baseline");
            String first=db.write(monday,model.choose(ids,times,20));step(first);check(first.startsWith("新增 2"),first);
            Map<String,Long> existing=db.owned(monday);check(existing.size()==2,"expected two");
            String second=db.write(monday,model.choose(ids,times,20));step(second);check(second.endsWith("未变 2 次"),second);
            long one=existing.values().iterator().next();
            long cid;
            try(Cursor c=db.resolver.query(ContentUris.withAppendedId(Events.CONTENT_URI,one),new String[]{Events.CALENDAR_ID,Events.TITLE,Events.EVENT_LOCATION},null,null,null)){
                check(c.moveToFirst()&&c.getString(1).equals("测试课")&&c.getString(2).contains("1410"),"bad inserted row");cid=c.getLong(0);
            }
            try(Cursor c=db.resolver.query(Reminders.CONTENT_URI,new String[]{Reminders.MINUTES},Reminders.EVENT_ID+"=?",new String[]{""+one},null)){
                check(c.moveToFirst()&&c.getInt(0)==20&&c.getCount()==1,"wrong reminder");
            }
            ContentValues manual=new ContentValues();manual.put(Events.CALENDAR_ID,cid);manual.put(Events.TITLE,"独立测试");manual.put(Events.EVENT_TIMEZONE,"Asia/Shanghai");
            manual.put(Events.DTSTART,1820000000000L);manual.put(Events.DTEND,1820003600000L);
            Uri independent=db.resolver.insert(Events.CONTENT_URI,manual);
            Schedule changed=Schedule.parse(sample.replace("1410","1502"),monday);
            String third=db.write(monday,changed.choose(ids,times,-1));step(third);
            check(third.contains("更新 2 次") && existing.equals(db.owned(monday)),"changed IDs");
            try(Cursor c=db.resolver.query(Reminders.CONTENT_URI,new String[]{Reminders.MINUTES},Reminders.EVENT_ID+"=?",new String[]{""+one},null)){
                check(c.getCount()==1&&c.moveToFirst()&&c.getInt(0)==20,"ordinary room sync must preserve the existing alarm");
            }
            String fourth=db.write(monday,changed.choose(ids,times,-1));step(fourth);check(fourth.endsWith("未变 2 次"),fourth);
            db.remove(monday,existing);
            check(db.owned(monday).isEmpty(),"removal");
            try(Cursor c=db.resolver.query(independent,new String[]{Events.TITLE},null,null,null)){check(c.moveToNext()&&c.getString(0).equals("独立测试"),"manual event absent");}
            db.resolver.delete(independent,null,null);
            step("COMPLETE");result.putString("status","PASS");finish(Activity.RESULT_OK,result);
        }catch(Throwable t){android.util.Log.e("AHNU-class","error",t);result.putString("status",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);}
    }
}
