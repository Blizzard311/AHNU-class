package ahnu.timetable;

import java.time.*;
import java.util.*;

public final class ExportSelectionTest {
    static String course(String name,int code,String room){
        return name+"\n"+code+"\n总课时(2)已安排课时(2)\n1~2周 周三 第一节 示例校区 "+room+" 示例老师";
    }
    static void check(boolean yes){if(!yes)throw new AssertionError();}
    public static void main(String[] args){
        LocalDate monday=LocalDate.of(2026,12,14);
        String one=course("示例甲",12345678,"教室101");
        String two=course("示例乙",12345679,"教室102");
        String three=course("示例丙",12345680,"教室103");
        Schedule previous=Schedule.parse(one+"\n"+two,monday);
        Schedule next=Schedule.parse(one.replace("教室101","教室105")+"\n"+two+"\n"+three,monday);
        Set<String> enabled=new LinkedHashSet<>(Set.of("12345678"));
        String skippedKey=ExportSelection.key(previous.rows.stream().filter(r->r.course.code.equals("12345678")).findFirst().orElseThrow());
        Set<String> skipped=new LinkedHashSet<>(Set.of(skippedKey,"removed"));
        ExportSelection.keep(previous,next,enabled,skipped);
        check(enabled.equals(Set.of("12345678","12345680")));
        check(skipped.equals(Set.of(skippedKey)));
        Schedule extended=Schedule.parse(one.replace("已安排课时(2)","已安排课时(4)")
            .replace("第一节 ","第一节~第二节 ")+"\n"+two+"\n"+three,monday);
        check(next.rows.get(0).id.equals(extended.rows.get(0).id));
        String legacy=skippedKey+"-1";
        check(ExportSelection.migrate(Set.of(legacy,skippedKey)).equals(Set.of(skippedKey)));
        skipped.add(legacy);
        ExportSelection.keep(next,extended,enabled,skipped);
        check(skipped.equals(Set.of(skippedKey)));
        check(ExportSelection.key(extended.rows.stream().filter(r->r.course.code.equals("12345678")&&r.lesson.week==1).findFirst().orElseThrow()).equals(skippedKey));
        ExportSelection.keep(extended,next,enabled,skipped);
        check(skipped.equals(Set.of(skippedKey)));
        enabled.clear();ExportSelection.keep(next,next,enabled,skipped);
        check(enabled.isEmpty()&&skipped.contains(skippedKey));
        ExportSelection.keep(next,Schedule.parse(two,monday.plusWeeks(12)),enabled,skipped);
        check(enabled.equals(Set.of("12345679"))&&skipped.isEmpty());
        System.out.println("Same-term export selection checks passed: 9");
    }
}
