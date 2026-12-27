import ahnu.timetable.AhnuCourseParser;
import ahnu.timetable.AhnuCourseParser.Course;
import ahnu.timetable.CourseCalendar;
import java.time.LocalDate;
import java.util.*;

public class ParserTest {
    static final LocalDate MON=LocalDate.of(2026,8,31);
    static final String BLOCK1="1~2周 周二 第三节~第五节 赭山校区 教学楼1410 甲老师;";
    static final String BLOCK2="3~17周 周二 第三节~第五节 赭山校区 田楼8119 乙老师";
    static final String SAMPLE="概率论与数理统计\n\n90514180公共基础课程数学与统计学院\n\n"+
            "学分(3)总课时(51)已安排课时(51)已选学生数(100)\n\n必修  考试（闭卷）\n\n"+
            "授课教师：甲老师(000000)\n\n示例班级1;示例班级2\t"+BLOCK1+"\n"+BLOCK2;
    static final Map<String,CourseCalendar.TimeRange> HOURS=Collections.singletonMap("3-5",
            new CourseCalendar.TimeRange("09:50","12:15"));
    static final LocalDate FIRST=LocalDate.of(2026,12,12), LAST=LocalDate.of(2026,12,31);
    static int checks=0;
    static void check(boolean b){ if (!b) throw new AssertionError("check "+(checks+1)); checks++; }
    static void fails(Runnable f,String message) {
        try { f.run(); } catch (IllegalArgumentException e) {check(e.getMessage().contains(message));return;}
        throw new AssertionError("Expected rejection: "+message);
    }
    static Course parse(String s){return AhnuCourseParser.parse(s,MON);}
    public static void main(String[] args) {
        Course c=parse(SAMPLE);
        check(c.title.equals("概率论与数理统计") && c.code.equals("90514180"));
        check(c.scheduledHours==51 && c.totalHours==51 && c.segments==2 && !c.exempt);
        check(c.lessons.size()==17);
        for (int i=0;i<17;i++) {
            AhnuCourseParser.Lesson l=c.lessons.get(i);
            check(l.week==i+1 && l.first==3 && l.last==5 && l.date.equals(MON.plusDays(1).plusWeeks(i)));
            check(l.room.equals(i<2?"教学楼1410":"田楼8119") && l.teacher.equals(i<2?"甲老师":"乙老师"));
        }
        check(parse(SAMPLE.replace("~","～").replace(";","；").replace("\n","\r\n")
                .replace("第三节","第3节").replace("\t","　")).lessons.size()==17);
        check(parse(SAMPLE.replace("\n"," ").replace(BLOCK2,"3-17周 星期二 第3节-第5节 赭山校区 田楼8119 乙老师")).segments==2);
        check(parse(SAMPLE.replace("(51)","(3)").replace(BLOCK1,"").replace("3~17周","17周")).lessons.size()==1);
        check(parse(SAMPLE.replace("(51)","(27)").replace(BLOCK1,"").replace("3~17周","1~17周(单)")).lessons.size()==9);
        check(parse(SAMPLE.replace("(51)","(24)").replace(BLOCK1,"").replace("3~17周","1~17周(双)")).lessons.size()==8);
        check(parse(SAMPLE.replace("总课时(51)","总课时(54)")).scheduledHours==51);
        check(parse(SAMPLE.replace("已安排课时(51)","")).scheduledHours==51);
        String enumerated=SAMPLE.replace(BLOCK1,"").replace("3~17周","1,3,5周").replace("已安排课时(51)","");
        Course listed=parse(enumerated);
        check(listed.lessons.stream().map(l->l.week).collect(java.util.stream.Collectors.toList()).equals(Arrays.asList(1,3,5)));
        check(listed.scheduledHours==9);
        check(parse(enumerated.replace("1,3,5周","1周、3周、5周")).scheduledHours==9);
        check(parse(SAMPLE.replace("示例班级2\t","财管一班，")).scheduledHours==51);
        check(parse(SAMPLE.replace("示例班级2\t","财管一班、")).scheduledHours==51);
        check(parse(enumerated.replace("1,3,5周","财管一班，1 周 ，3 、 5周")).scheduledHours==9);
        check(parse(enumerated.replace("1,3,5周","1，3、5~7周")).scheduledHours==15);
        check(parse(enumerated.replace("1,3,5周","1~4、6~8周(双)")).scheduledHours==12);
        check(parse(enumerated.replace("1,3,5周","1~4、6~8周(单)")).scheduledHours==9);
        check(parse(enumerated.replace("总课时(51)","总课时(9)已安排课时(9)")).scheduledHours==9);
        fails(()->parse(enumerated.replace("总课时(51)","总课时(9)已安排课时(6)")),"课时");
        fails(()->parse(enumerated.replace("1,3,5周","1,3,, 5周")),"周次");
        fails(()->parse(enumerated.replace("1,3,5周","1,3,,5周")),"周次");
        fails(()->parse(enumerated.replace("1,3,5周","1周、 / 5周")),"周次");
        fails(()->parse(enumerated.replace("1,3,5周","1/5周")),"周次");
        fails(()->parse(enumerated.replace("1,3,5周","1,1~3周")),"重叠");
        fails(()->parse(enumerated.replace("1,3,5周","1,54周")),"超出范围");
        fails(()->parse(enumerated.replace("1,3,5周","2,4周(单)")),"单双周");
        fails(()->parse(SAMPLE.replace("已安排课时(51)","已安排课时(0)")),"已安排0课时");
        fails(()->parse(SAMPLE.replace("1~2周","2周(单)").replace("已安排课时(51)","已安排课时(45)")),"单双周");
        check(parse(SAMPLE.replace("学分(3)","免听\n学分(3)")).exempt);
        fails(()->parse(SAMPLE.replace(BLOCK2,"")),"课时");
        fails(()->parse(SAMPLE+";"+BLOCK2),"重叠");
        fails(()->parse(SAMPLE.replace("3~17周","2~17周")),"重叠");
        fails(()->parse(SAMPLE.replace("3~17周","17~3周")),"超出范围");
        fails(()->parse(SAMPLE.replace("乙老师","")),"教室或教师");
        fails(()->parse(SAMPLE+"\n"+SAMPLE),"一门课");
        fails(()->AhnuCourseParser.parse(SAMPLE,MON.plusDays(1)),"周一");
        Course exempt=parse(SAMPLE.replace("统计\n","统计\n重修 免听\n"));
        check(exempt.exempt && exempt.title.equals(c.title));
        fails(()->CourseCalendar.export(exempt,FIRST,LAST,HOURS,Collections.emptySet(),false),"免听");
        fails(()->CourseCalendar.export(c,FIRST,LAST,Collections.emptyMap(),Collections.emptySet(),false),"起止时间");
        String ics=CourseCalendar.export(c,FIRST,LAST,HOURS,Collections.emptySet(),false);
        check(ics.split("BEGIN:VEVENT").length==3 && ics.contains("DTSTART:20261215T015000Z") && ics.contains("DTEND:20261222T041500Z"));
        check(!ics.contains("000000") && !ics.contains("班级") && !ics.contains("甲老师"));
        check(CourseCalendar.export(c,FIRST,LAST,HOURS,Collections.singleton(LocalDate.of(2026,12,15)),false).split("BEGIN:VEVENT").length==2);
        System.out.println("Checks passed: "+checks);
    }
}
