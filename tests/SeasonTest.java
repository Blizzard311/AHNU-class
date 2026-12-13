import ahnu.timetable.*;
import java.time.*;
import java.util.*;
import ahnu.timetable.CourseCalendar.TimeRange;
public class SeasonTest {
    static int checks;
    static void ok(boolean b){if(!b)throw new AssertionError("Season check "+(checks+1));checks++;}
    static void compare(String expected,TimeRange r){
        ok(expected.equals(r.start+"-"+r.end));
    }
    static void refuse(Runnable run){
        try{run.run();throw new AssertionError("invalid data accepted");}catch(IllegalArgumentException expected){checks++;}
    }
    static List<Schedule.Event> fromPage(LocalDate monday,String weeks,String weekday,BellSchedule bells){
        String page="测试课程\n90514180公共基础课程\n总课时(6)已安排课时(6)\n授课教师：示例教师\n一班 "+weeks+"周 周"+weekday+" 第六节~第八节 赭山校区 教学楼1502 示例教师";
        Schedule s=Schedule.parse(page,monday);
        Map<String,TimeRange> times=new HashMap<>();
        for(Schedule.Row r:s.rows)times.put(r.id,bells.at(r));
        ok(times.size()==2);
        refuse(()->s.chooseByDate(times.keySet(),Collections.singletonMap("6-8",new TimeRange("14:00","16:25")),20));
        return s.chooseByDate(times.keySet(),times,20);
    }
    public static void main(String[] args){
        LocalDate m=LocalDate.of(2026,8,31),s=LocalDate.of(2027,2,22);
        BellSchedule b=BellSchedule.suggested(m);
        ok(b.published() && BellSchedule.suggested(s).published());
        ok(!BellSchedule.suggested(m.plusYears(1)).published());
        ok(!b.winterOn(LocalDate.of(2026,10,25)));
        ok(b.winterOn(LocalDate.of(2026,10,26)));
        ok(b.winterOn(LocalDate.of(2027,4,5)));
        ok(!b.winterOn(LocalDate.of(2027,4,6)));
        String[] starts="08:00 08:50 09:50 10:40 11:30 14:30 15:20 16:10 17:10 18:00 19:30 20:20 21:10".split(" ");
        for(int i=1;i<=13;i++){
            TimeRange summer=BellSchedule.range(false,i,i),winter=BellSchedule.range(true,i,i);
            ok(summer.start.toString().equals(starts[i-1]));
            ok(winter.start.plusMinutes(i<=5?0:30).equals(summer.start));
            ok(summer.start.plusMinutes(45).equals(summer.end));
            ok(winter.start.plusMinutes(45).equals(winter.end));
        }
        compare("09:50-12:15",BellSchedule.range(true,3,5));
        compare("09:50-12:15",BellSchedule.range(false,3,5));
        compare("14:30-16:55",BellSchedule.range(false,6,8));
        compare("14:00-16:25",BellSchedule.range(true,6,8));
        compare("19:30-21:55",BellSchedule.range(false,11,13));
        compare("19:00-21:25",BellSchedule.range(true,11,13));
        refuse(()->BellSchedule.range(true,0,1));
        refuse(()->BellSchedule.range(false,11,14));
        refuse(()->BellSchedule.range(false,6,4));
        refuse(()->new BellSchedule(b.winter,b.summer.plusYears(1)));
        List<Schedule.Event> fall=fromPage(m,"8~9","一",b);
        String first=CourseCalendar.ics(fall);
        ok(first.contains("DTSTART:20261019T063000Z") && first.contains("DTEND:20261019T085500Z"));
        ok(first.contains("DTSTART:20261026T060000Z") && first.contains("DTEND:20261026T082500Z"));
        String spring=CourseCalendar.ics(fromPage(s,"6~7","二",b));
        ok(spring.contains("DTSTART:20270330T060000Z") && spring.contains("DTEND:20270330T082500Z"));
        ok(spring.contains("DTSTART:20270406T063000Z") && spring.contains("DTEND:20270406T085500Z"));
        BellSchedule moved=new BellSchedule(b.winter.plusDays(1),b.summer);
        List<Schedule.Event> adjust=fromPage(m,"8~9","一",moved);
        ok(adjust.get(0).start==fall.get(0).start);
        ok(adjust.get(1).id.equals(fall.get(1).id) && adjust.get(1).start-fall.get(1).start==1800000L);
        System.out.println("Season checks passed: "+checks);
    }
}
