import ahnu.timetable.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;

/** Input comes directly from the offline browser fixture. No live site credentials. */
public final class OfflineFlowTest {
    private static int checked;
    private static void test(boolean ok){
        if(!ok)throw new AssertionError("offline flow assertion "+(checked+1));
        checked++;
    }
    public static void main(String[] args)throws Exception{
        LocalDate term=LocalDate.parse(args[0]);
        String source=new String(System.in.readAllBytes(),StandardCharsets.UTF_8);
        test(term.equals(LocalDate.of(2026,8,31)));
        test(source.startsWith("概率论与数理统计")&&!source.contains("入口顶部"));
        Schedule schedule=Schedule.parse(source,term);
        test(schedule.courses.size()==3&&schedule.warnings.isEmpty());
        test(schedule.rows.size()==51);
        test(schedule.courses.get(2).exempt);
        BellSchedule rules=BellSchedule.suggested(term);
        Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
        for(Schedule.Row r:schedule.rows)if(!r.course.exempt)times.put(r.id,rules.at(r));
        List<Schedule.Event> events=schedule.chooseByDate(times.keySet(),times,20);
        test(events.size()==34&&!Schedule.overlap(events));
        for(int i=0;i<17;i++){
            Schedule.Event tuesday=events.get(i*2),thursday=events.get(i*2+1);
            test(tuesday.title.equals("概率论与数理统计")&&thursday.title.equals("管理信息系统"));
            test(tuesday.location.equals(i<2?"赭山校区 教学楼1410":"赭山校区 田楼8119"));
            test(Agenda.day(tuesday.start).equals(term.plusWeeks(i).plusDays(1)));
            test(Agenda.clock(tuesday.start).equals("09:50")&&Agenda.clock(tuesday.end).equals("12:15"));
            test(Agenda.day(thursday.start).equals(term.plusWeeks(i).plusDays(3)));
            test(Agenda.clock(thursday.start).equals(i<8?"14:30":"14:00"));
            test(Agenda.clock(thursday.end).equals(i<8?"16:55":"16:25"));
        }
        String file=CourseCalendar.ics(events);
        test(file.split("BEGIN:VEVENT").length==35&&file.split("END:VEVENT").length==35);
        test(file.split("TRIGGER:-PT20M").length==35);
        test(file.split("教学楼1410").length==3&&file.split("田楼8119").length==16);
        test(!file.contains("高等数学示例")&&!file.contains("示例班级")&&!file.contains("入口顶部"));
        test(file.contains("DTSTART:20260901T015000Z")&&file.contains("DTEND:20261222T041500Z"));
        test(file.contains("DTSTART:20261022T063000Z")&&file.contains("DTSTART:20261029T060000Z"));
        System.out.println("Browser to Java to ICS checks passed: "+checked);
    }
}
