import ahnu.timetable.*;
import java.time.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

public final class ImportTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("import check "+(checks+1));checks++;}
    static final LocalDate FIRST=LocalDate.of(2026,8,31);
    static final String sample="示例物流课\n90111082专业基础课程经济管理学院\n学分(2)总课时(34)已安排课时(36)已选学生数(68)\n"+
       "必修 考试（闭卷）\n授课教师：周老师(987654)\n示例班 1~9周 周三 第一节~第二节 赭山校区 教学楼1703 周老师;\n"+
       "1~9周 周五 第三节~第四节 赭山校区 教学楼1703 周老师";
    static void verify(String input,String teacher){
        Schedule s=Schedule.parse(input,FIRST);
        check(s.courses.size()==1&&s.scheduledCount()==1);
        check(s.rows.size()==18&&s.warnings.isEmpty());
        AhnuCourseParser.Course c=s.courses.get(0);
        check(c.totalHours==34&&c.scheduledHours==36&&c.segments==2);
        check(c.title.equals("示例物流课")&&!c.exempt&&!c.online&&!c.retake);
        Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
        for(int i=0;i<18;i++){
            Schedule.Row r=s.rows.get(i);
            AhnuCourseParser.Lesson l=r.lesson;
            check(l.date.equals(FIRST.plusWeeks(i/2).plusDays(i%2==0?2:4)));
            check(l.campus.equals("赭山校区")&&l.room.equals("教学楼1703")&&l.teacher.equals(teacher));
            check(l.first==(i%2==0?1:3)&&l.last==l.first+1);
            times.put(r.id,BellSchedule.suggested(FIRST).at(r));
        }
        List<Schedule.Event> list=s.chooseByDate(times.keySet(),times,20);
        check(list.size()==18&&!Schedule.overlap(list));
        check(Agenda.clock(list.get(0).start).equals("08:00")&&Agenda.clock(list.get(0).end).equals("09:35"));
        check(Agenda.clock(list.get(17).start).equals("09:50")&&Agenda.clock(list.get(17).end).equals("11:25"));
        check(Agenda.day(list.get(17).start).equals(LocalDate.of(2026,10,30)));
        String ics=CourseCalendar.ics(list);
        check(ics.split("BEGIN:VEVENT").length==19&&ics.split("教学楼1703").length==19);
        check(!ics.contains("(987654)")&&!ics.contains("示例班"));
    }
    public static void main(String[] args)throws Exception{
        if(args.length>0){
            verify(new String(System.in.readAllBytes(),StandardCharsets.UTF_8),args[0]);
        }else{
            verify(sample,"周老师");
            verify(sample.replace("周老师","周一凡"),"周一凡");
            verify(sample.replace("校区 教学楼","校区教学楼").replace(" 周老师;"," 周老师(123456);"),"周老师");
            String web="时代音画\n93000111网络课程\n总课时(16)已安排课时(0)\n授课教师：周老师\n";
            String another="创新思维训练\n93000112公共选修\n总课时(18)\n授课教师：示例教师\n";
            Schedule only=Schedule.parse(web+another,FIRST);
            check(only.scheduledCount()==0&&only.courses.size()==2&&only.rows.isEmpty()&&only.warnings.isEmpty());
            String repeat=sample.replace("90111082","98118083").replace("示例物流课","高等数学B(I)重修免听");
            String retake=sample.replace("90111082","98118084").replace("示例物流课","微积分\n重修");
            Schedule mix=Schedule.parse(web+another+sample+"\n"+repeat+"\n"+retake,FIRST);
            check(mix.courses.size()==5&&mix.scheduledCount()==2&&mix.rows.size()==54);
            check(mix.courses.get(0).online&&!mix.courses.get(1).online&&!mix.courses.get(2).online);
            check(mix.courses.get(0).unscheduled()&&mix.courses.get(1).unscheduled());
            check(!mix.courses.get(0).selectable()&&!mix.courses.get(1).selectable());
            check(Schedule.parse(another.replace("公共选修","公共选修\n授课方式：线上教学"),FIRST).courses.get(0).online);
            check(!Schedule.parse(another.replace("公共选修","公共选修\n授课方式：线下"),FIRST).courses.get(0).online);
            check(!Schedule.parse(another.replace("创新思维训练","网络课程设计"),FIRST).courses.get(0).online);
            check(mix.courses.get(3).title.equals("高等数学B(I)")&&mix.courses.get(3).exempt&&mix.courses.get(3).retake);
            check(!mix.courses.get(4).exempt&&mix.courses.get(4).retake);
            check(Schedule.parse(sample.replace("已安排课时(36)",""),FIRST).rows.size()==18);
            try{Schedule.parse(sample.replace("已安排课时(36)","已安排课时(30)"),FIRST);throw new AssertionError("mismatch");}
            catch(IllegalArgumentException e){check(e.getMessage().contains("课时"));}
            try{Schedule.parse(sample.replace("教学楼1703 周老师;","教学楼1703;"),FIRST);throw new AssertionError("invalid location");}
            catch(IllegalArgumentException e){check(e.getMessage().contains("周三")&&!e.getMessage().contains("第1段"));}
        }
        System.out.println("Import checks passed: "+checks);
    }
}
