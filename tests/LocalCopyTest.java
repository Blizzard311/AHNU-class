import ahnu.timetable.*;
import java.time.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class LocalCopyTest {
    private static int n;
    private static void check(boolean ok){if(!ok)throw new AssertionError("cache assertion "+(n+1));n++;}
    private static void invalid(String data,LocalDate first){
        try{LocalTimetable.decode(data,first);throw new AssertionError("invalid copy accepted");}
        catch(IOException expected){check(true);}
    }
    // An actual v1 layout with one valid course followed by the former parity bug.
    private static String legacyCopy(LocalDate monday,int hours,int segments,boolean oldOnline)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(0x4b580001);out.writeLong(monday.toEpochDay());out.writeInt(2);
        out.writeUTF("英语");out.writeUTF("91234567");
        out.writeInt(2);out.writeInt(2);out.writeInt(1);
        out.writeBoolean(false);out.writeBoolean(false);out.writeBoolean(false);
        out.writeInt(1);out.writeByte(1);out.writeByte(3);out.writeByte(1);out.writeByte(2);
        out.writeUTF("赭山校区");out.writeUTF("教学楼1206");out.writeUTF("陈老师");
        out.writeUTF("数学");out.writeUTF("91234568");
        out.writeInt(2);out.writeInt(hours);out.writeInt(segments);
        out.writeBoolean(false);out.writeBoolean(false);out.writeBoolean(oldOnline);
        out.writeInt(0);out.writeInt(0);
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();crc.update(bytes.toByteArray());
        out.writeInt((int)crc.getValue());
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
    public static void main(String[] args)throws Exception{
        String math="高等数学B(I)\n重修\n免听\n11212420公共基础课程\n总课时(85)已安排课时(78)\n授课教师：周老师(987654)\n示例班 5~17周 周一 第六节~第八节 赭山校区 教学楼1206 周老师;\n5~17周 周四 第三节~第五节 赭山校区 教学楼1201 周老师";
        String web="时代音画\n93000111网络课程\n总课时(16)\n授课教师：王老师";
        String raw="林知夏(1000000001)\n"+ImportTest.sample+"\n"+math+"\n"+web;
        LocalDate date=LocalDate.of(2026,8,31);
        String legacy=legacyCopy(date,0,1,false);
        Schedule recovered=LocalTimetable.decode(legacy,null);
        check(recovered.rows.size()==1&&recovered.rows.get(0).course.title.equals("英语"));
        check(recovered.warnings.size()==1&&recovered.warnings.get(0).contains("数学"));
        check(LocalTimetable.decode(LocalTimetable.encode(recovered),null).warnings.equals(recovered.warnings));
        Planner.Settings reminders=new Planner.Settings();reminders.before=15;
        check(new Planner(recovered,BellSchedule.suggested(date),Collections.emptyMap(),reminders).notifications.size()==1);
        invalid(legacyCopy(date,1,1,false),null);
        invalid(legacyCopy(date,0,0,false),null);
        byte[] damaged=Base64.getDecoder().decode(legacy);
        damaged[damaged.length-1]^=1;invalid(Base64.getEncoder().encodeToString(damaged),null);
        Schedule all=Schedule.parse(raw,date);
        check(all.courses.size()==3&&all.scheduledCount()==1&&all.warnings.isEmpty());
        check(all.courses.get(1).exempt&&all.courses.get(1).retake&&!all.courses.get(1).selectable());
        check(all.courses.get(1).totalHours==85&&all.courses.get(1).scheduledHours==78);
        check(all.courses.get(2).online&&!all.courses.get(2).selectable());
        Schedule oldNet=LocalTimetable.decode(legacyCopy(date,0,0,true),null);
        check(oldNet.courses.size()==2&&oldNet.rows.size()==1);
        check(oldNet.courses.get(1).unscheduled()&&!oldNet.courses.get(1).online&&!oldNet.courses.get(1).selectable());
        Schedule pending=Schedule.parse(web.replace("网络课程","公共选修"),date);
        Schedule restoredPending=LocalTimetable.decode(LocalTimetable.encode(pending),null);
        check(restoredPending.courses.get(0).unscheduled()&&!restoredPending.courses.get(0).online);
        check(LocalTimetable.decode(LocalTimetable.encode(all),null).courses.get(2).online);
        check(all.courses.get(0).selectable());
        Schedule free=Schedule.parse(math+"\n"+web,date);
        check(free.scheduledCount()==0&&free.warnings.isEmpty());
        Schedule repeat=Schedule.parse(math.replace("免听",""),date);
        check(repeat.scheduledCount()==1&&repeat.courses.get(0).retake&&repeat.courses.get(0).selectable());
        check(repeat.warnings.size()==1&&repeat.warnings.get(0).contains("总课时 85，已排 78"));
        Schedule partial=Schedule.parse(raw.replace("已安排课时(78)","已安排课时(79)"),date);
        check(partial.courses.size()==2 && partial.needsReplacementConfirmation(all));
        check(!partial.needsReplacementConfirmation(null));
        check(free.needsReplacementConfirmation(all));
        check(!all.needsReplacementConfirmation(all));
        check(!repeat.needsReplacementConfirmation(repeat)); // valid load-hours warning
        check(Schedule.parse(web,date.plusMonths(6).with(DayOfWeek.MONDAY))
            .needsReplacementConfirmation(all)); // even a different term must confirm dropping all classes
        String zero="异常示例\n84321111\n总课时(1)已安排课时(0)\n2周(单) 周三 第一节 示例校区 教室101 示例老师";
        Schedule withoutZero = Schedule.parse(raw+"\n"+zero,date);
        check(withoutZero.courses.size()==all.courses.size()&&withoutZero.needsReplacementConfirmation(all));
        check(LocalTimetable.decode(LocalTimetable.encode(withoutZero),null).courses.size()==all.courses.size());
        String flagged="高等数学B(I)\n课程标签：【免听/重修】\n11212420 公共基础课程\n总课时(1)已安排课时(1)\n授课教师：周老师\n1周 周三 第一节 赭山校区 教学楼1201 周老师【免听】";
        Schedule labels=Schedule.parse(ImportTest.sample+"\n"+flagged+"\n"+web,date);
        check(labels.courses.size()==3 && labels.warnings.isEmpty());
        check(labels.courses.get(1).title.equals("高等数学B(I)") && labels.courses.get(1).exempt && labels.courses.get(1).retake);
        check(labels.courses.get(1).lessons.get(0).teacher.equals("周老师"));
        check(labels.courses.get(1).lessons.get(0).room.equals("教学楼1201"));
        check(!labels.courses.get(2).exempt);
        String blob=LocalTimetable.encode(all);
        byte[] bytes=Base64.getDecoder().decode(blob);
        String plain=new String(bytes,StandardCharsets.UTF_8);
        for(String absent:new String[]{"林知夏","1000000001","987654","授课教师","示例班"})check(!plain.contains(absent));
        Schedule restored=LocalTimetable.decode(blob,null);
        check(restored.monday.equals(date)&&restored.courses.size()==3&&restored.scheduledCount()==1);
        check(restored.rows.size()==44&&restored.warnings.isEmpty());
        check(LocalTimetable.encode(restored).equals(blob));
        Schedule shifted=LocalTimetable.decode(blob,date.plusWeeks(1));
        Map<String,CourseCalendar.TimeRange> selected=new HashMap<>();
        Map<String,CourseCalendar.TimeRange> unsafe=new HashMap<>();
        BellSchedule bell=BellSchedule.suggested(date);
        for(int i=0;i<all.rows.size();i++){
            Schedule.Row original=all.rows.get(i), now=restored.rows.get(i), changed=shifted.rows.get(i);
            check(original.id.equals(now.id)&&original.slot.equals(now.slot));
            check(now.lesson.room.equals(original.lesson.room)&&now.lesson.campus.equals(original.lesson.campus));
            check(now.lesson.teacher.equals(original.lesson.teacher)&&now.course.title.equals(original.course.title));
            check(changed.lesson.date.equals(now.lesson.date.plusDays(7))&&!changed.id.equals(now.id));
            unsafe.put(now.id,bell.at(now));
            if(now.course.selectable())selected.put(now.id,bell.at(now));
        }
        check(restored.chooseByDate(selected.keySet(),selected,20).size()==18);
        try{restored.chooseByDate(unsafe.keySet(),unsafe,20);throw new AssertionError("exempt");}
        catch(IllegalArgumentException expected){check(expected.getMessage().contains("免听"));}
        invalid(null,null);invalid("bad string!",null);invalid(blob.substring(0,blob.length()-4),null);
        invalid(blob,date.plusDays(1));
        bytes[bytes.length/2]^=2;invalid(Base64.getEncoder().encodeToString(bytes),null);
        check(LocalTimetable.decode(LocalTimetable.encode(repeat),null).warnings.equals(repeat.warnings));
        check(LocalTimetable.decode(LocalTimetable.encode(free),null).scheduledCount()==0);
        System.out.println("Local copy checks passed: "+n);
    }
}
