package ahnu.timetable;

import java.time.*;
import java.util.*;

public final class CalendarCollisionTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        LocalDate monday=LocalDate.of(2026,12,14);
        Schedule old=Schedule.parse("示例课\n12345678\n总课时(2)已安排课时(2)\n1~2周 周三 第一节 示例校区 教室101 示例老师",monday);
        Schedule revised=LocalTimetable.decode(LocalTimetable.encode(old),monday.plusWeeks(1));
        Schedule.Event before=new Schedule.Event(old.rows.get(1),new CourseCalendar.TimeRange("08:00","08:45"),-1);
        Schedule.Event next=new Schedule.Event(revised.rows.get(0),new CourseCalendar.TimeRange("08:30","09:15"),-1);
        CalendarCollisionIndex index=new CalendarCollisionIndex(List.of(next));
        check(!index.empty()&&before.start>=index.start()&&before.start<index.end());
        check(index.duplicate(before.id,before.start)==next);
        check(index.duplicate(next.id,next.start)==null);
        check(index.duplicate(before.id,before.start+86400000L)==null);
        check(index.duplicate(before.id.replace("12345678","12345679"),before.start)==null);
        check(index.duplicate(old.rows.get(0).id,before.start)==null);
        check(index.duplicate("manual:exam",before.start)==null);
        check(new CalendarCollisionIndex(List.of()).empty());
        System.out.println("Cross-term calendar checks passed: 8");
    }
}
