import ahnu.timetable.*;
import java.time.*;
import java.util.*;

public class BatchTest {
    static int n;
    static void check(boolean x){if(!x)throw new AssertionError("Batch check "+(n+1));n++;}
    public static void main(String[] args){
        String raw="我的课表\n学生(1234567890)\n2026-2027-1\n总学分 3\n"+ParserTest.SAMPLE+
            "\n备注：\n\n示例高数 B\n重修\n免听\n11212420 公共基础课程\n总课时(6)已安排课时(6)\n授课教师：丙老师\n班级1\t16~17周 周二 第三节~第五节 赭山校区 教学楼1202 丙老师";
        Schedule s=Schedule.parse(raw,ParserTest.MON);
        check(s.courses.size()==2 && s.rows.size()==19 && s.warnings.isEmpty());
        check(s.courses.get(1).exempt && !s.courses.get(0).exempt);
        check(s.courses.get(0).title.equals("概率论与数理统计"));
        Schedule flags=Schedule.parse(raw.replace("\n备注：\n","").replace("重修\n免听","[重修]\n[免听]"),ParserTest.MON);
        check(flags.courses.size()==2&&flags.courses.get(1).exempt&&flags.courses.get(1).retake);
        check(flags.courses.get(0).lessons.get(16).teacher.equals("乙老师"));
        check(flags.courses.get(0).lessons.get(16).room.equals("田楼8119"));
        check(!s.courses.get(1).title.contains("重修"));
        Set<String> all=new TreeSet<>(),selected=new TreeSet<>();
        for(Schedule.Row row:s.rows){
            all.add(row.id);
            if(!row.course.exempt && !row.lesson.date.isBefore(ParserTest.FIRST))selected.add(row.id);
        }
        check(all.size()==19 && selected.size()==2);
        List<Schedule.Event> events=s.choose(selected,ParserTest.HOURS,20);
        check(!Schedule.overlap(events));
        try{s.choose(all,ParserTest.HOURS,20);throw new AssertionError("exempt course accepted");}
        catch(IllegalArgumentException e){check(e.getMessage().contains("免听"));}
        Schedule conflict=Schedule.parse(raw.replace("免听",""),ParserTest.MON);
        check(Schedule.overlap(conflict.choose(all,ParserTest.HOURS,20)));
        String ics=CourseCalendar.ics(events);
        check(!ics.contains("1234567890") && !ics.contains("班级"));
        check(ics.contains("DTSTART:20261215T015000Z") && ics.contains("DTEND:20261222T041500Z"));
        check(ics.split("TRIGGER:-PT20M").length==3);
        check(events.get(0).location.endsWith("8119"));
        check(Schedule.parse(raw+"\n"+ParserTest.SAMPLE,ParserTest.MON).warnings.size()==1);
        check(Schedule.parse(raw.replace("总课时(6)已安排课时(6)","总课时(9)已安排课时(9)"),ParserTest.MON).warnings.size()==1);
        check(Schedule.parse(ParserTest.SAMPLE.replace("\n"," "),ParserTest.MON).rows.size()==17);
        try{s.choose(all,Collections.emptyMap(),20);throw new AssertionError();}catch(IllegalArgumentException ok){n++;}
        try{s.choose(Collections.singleton("broken"),ParserTest.HOURS,20);throw new AssertionError();}catch(IllegalArgumentException ok){n++;}
        System.out.println("Batch checks passed: "+n);
    }
}
