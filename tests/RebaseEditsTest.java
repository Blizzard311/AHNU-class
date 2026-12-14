package ahnu.timetable;
import java.time.*;
import java.util.*;
public final class RebaseEditsTest {
    private static void check(boolean result){if(!result)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        LocalDate monday=LocalDate.of(2026,12,14);
        Schedule old=Schedule.parse("测试课程\n12345678\n总课时(2)已安排课时(2)\n1~2周 周三 第一节 示例校区 教室101 测试老师",monday);
        Schedule moved=LocalTimetable.decode(LocalTimetable.encode(old),monday.plusWeeks(1));
        String oldKey=old.rows.get(0).id, newKey=moved.rows.get(0).id;
        Map<String,String> keys=Planner.rebasedKeys(old,moved);
        check(keys.size()==2 && newKey.equals(keys.get(oldKey)));
        check(!newKey.equals(old.rows.get(1).id)); // different academic-week anchor
        check(oldKey.equals(Planner.rebasedKeys(moved,old).get(newKey)));
        check(Planner.rebasedKeys(old,old).isEmpty());
        check(!keys.containsKey("manual:exam"));
        Planner.Settings settings=new Planner.Settings();
        settings.edits.put(newKey,new Planner.Edit(newKey,Planner.ROOM,"测试课程","新教室","带书",0,0,5));
        Planner p=new Planner(moved,BellSchedule.suggested(moved.monday),Map.of(),settings);
        Planner.Entry row=p.byKey.get(newKey);
        check(row.item.place.equals("新教室") && row.edit.note.equals("带书") && row.before==5);
        check(p.byKey.get(moved.rows.get(1).id).edit==null);
        System.out.println("Rebase edit checks passed: 7");
    }
}
