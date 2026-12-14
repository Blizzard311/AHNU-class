package ahnu.timetable;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.*;
import java.util.*;

public final class RefreshAndIcsTest {
    private static int checks;
    private static void check(boolean ok){if(!ok)throw new AssertionError("check "+(checks+1));checks++;}
    public static void main(String[] args)throws Exception{
        LocalDate monday=LocalDate.of(2026,12,14);
        String row="示例课程\n12345678\n总课时(%d)已安排课时(%d)\n%s周 周三 %s 示例校区 %s 示例老师";
        Schedule old=Schedule.parse(String.format(row,4,4,"1~2","第一节~第二节","教室101"),monday);
        Schedule one=Schedule.parse(String.format(row,4,2,"1","第一节~第二节","教室101"),monday);
        check(one.needsReplacementConfirmation(old));
        check(one.missingMeetings(old).size()==1&&one.replacementDetails(old).contains("示例课程 · 1 次"));
        Schedule shortRows=Schedule.parse(String.format(row,4,2,"1~2","第一节","教室101"),monday);
        check(shortRows.missingMeetings(old).size()==2&&shortRows.needsReplacementConfirmation(old));
        Schedule movedRoom=Schedule.parse(String.format(row,4,4,"1~2","第一节~第二节","教室102"),monday);
        check(!movedRoom.needsReplacementConfirmation(old));
        Schedule longer=Schedule.parse(String.format(row,6,6,"1~2","第一节~第三节","教室101"),monday);
        check(!longer.needsReplacementConfirmation(old));
        Schedule newTerm=Schedule.parse(String.format(row,4,2,"1","第一节~第二节","教室101"),monday.plusWeeks(12));
        check(!newTerm.needsReplacementConfirmation(old));
        check(old.rows.size()==2&&LocalTimetable.decode(LocalTimetable.encode(old),null).rows.size()==2);

        Path dir=Files.createTempDirectory("ahnu-ics-test-");
        try{
            String text="BEGIN:VCALENDAR\r\nSUMMARY:示例课\r\nEND:VCALENDAR\r\n";
            String id=new PendingIcs(dir.toFile()).stage(text);
            PendingIcs restored=new PendingIcs(dir.toFile());
            check(Arrays.equals(restored.read(id), text.getBytes(StandardCharsets.UTF_8)));
            String other=restored.stage("独立草稿");
            restored.discard(id);
            try{restored.read(id);throw new AssertionError("discarded draft exists");}
            catch(IllegalStateException expected){check(true);}
            check(new String(restored.read(other),StandardCharsets.UTF_8).equals("独立草稿"));
            try{restored.read("../outside");throw new AssertionError("unsafe token accepted");}
            catch(IllegalStateException expected){check(true);}
            Files.setLastModifiedTime(dir.resolve(other+".ics"),FileTime.from(Instant.now().minus(Duration.ofDays(2))));
            String fresh=restored.stage(text);
            check(!Files.exists(dir.resolve(other+".ics")));
            restored.discard(fresh);
            try(var remaining=Files.list(dir)){check(remaining.findAny().isEmpty());}
        }finally{
            try(var files=Files.list(dir)){for(Path f:files.toList())Files.deleteIfExists(f);}
            Files.deleteIfExists(dir);
        }
        System.out.println("Refresh and ICS recovery checks passed: "+checks);
    }
}
