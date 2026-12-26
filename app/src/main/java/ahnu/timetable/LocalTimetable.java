package ahnu.timetable;

import java.io.*;
import java.time.*;
import java.util.*;
import java.util.zip.CRC32;
import ahnu.timetable.AhnuCourseParser.Course;
import ahnu.timetable.AhnuCourseParser.Lesson;

/** A versioned copy of parsed fields only. Never serialize HTML, class lists or identity headers. */
public final class LocalTimetable {
    private LocalTimetable(){}
    private static final int LEGACY=0x4b580001, FORMAT=0x4b580002;
    private static final int MAX_BYTES=8*1024*1024;
    private static final String INVALID="本机课表无法读取，请重新导入";
    private static void require(boolean ok) throws IOException {
        if(!ok) throw new IOException(INVALID);
    }

    public static String encode(Schedule s) throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            require(!s.courses.isEmpty()&&s.courses.size()<=120&&s.warnings.size()<=240);
            out.writeInt(FORMAT);
            out.writeLong(s.monday.toEpochDay());
            out.writeInt(s.courses.size());
            for(Course c:s.courses){
                require(!c.online||c.lessons.isEmpty());
                out.writeUTF(c.title);out.writeUTF(c.code);
                out.writeInt(c.totalHours);out.writeInt(c.scheduledHours);out.writeInt(c.segments);
                out.writeBoolean(c.exempt);out.writeBoolean(c.retake);out.writeBoolean(c.online);
                out.writeInt(c.lessons.size());
                for(Lesson l:c.lessons){
                    out.writeByte(l.week);out.writeByte(l.date.getDayOfWeek().getValue());
                    out.writeByte(l.first);out.writeByte(l.last);
                    out.writeUTF(l.campus);out.writeUTF(l.room);out.writeUTF(l.teacher);
                    require(bytes.size()<MAX_BYTES);
                }
            }
            out.writeInt(s.warnings.size());
            for(String w:s.warnings)out.writeUTF(w);
            CRC32 crc=new CRC32();crc.update(bytes.toByteArray());
            out.writeInt((int)crc.getValue());
        }
        require(bytes.size()<=MAX_BYTES);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
    public static Schedule decode(String encoded,LocalDate rebase) throws IOException {
        try{
            require(encoded!=null&&encoded.length()<MAX_BYTES*2);
            byte[] b=Base64.getDecoder().decode(encoded);
            require(b.length>16&&b.length<=MAX_BYTES);
            CRC32 crc=new CRC32();crc.update(b,0,b.length-4);
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(b));
            int format=in.readInt();require(format==LEGACY||format==FORMAT);
            LocalDate original=LocalDate.ofEpochDay(in.readLong());
            LocalDate monday=rebase==null?original:rebase;
            require(monday.getDayOfWeek()==DayOfWeek.MONDAY&&monday.getYear()>=2000&&monday.getYear()<=2100);
            Schedule s=new Schedule(monday);
            Set<String> codes=new HashSet<>();
            int n=in.readInt();require(n>0&&n<=120);
            for(int i=0;i<n;i++){
                String title=in.readUTF(),code=in.readUTF();
                require(Schedule.plausibleTitle(title)&&code.matches("[0-9]{8}")&&codes.add(code));
                int total=in.readInt(),hours=in.readInt(),segments=in.readInt();
                boolean exempt=in.readBoolean(),retake=in.readBoolean(),online=in.readBoolean();
                int count=in.readInt(),sum=0;
                // 0.6.0 could save an empty, non-online course after parity filtering.
                // Recover only that shape. The enclosing checksum must still match.
                if(format==LEGACY&&count==0&&!online&&hours==0&&segments>0&&total>=0){
                    s.warnings.add(title+" · 旧版排课没有匹配的教学周，已跳过，请重新读取课表。");
                    continue;
                }
                require(count>=0&&count<=53*7*13&&(format==LEGACY?online==(count==0):!online||count==0));
                // V1 guessed "online" from an empty course. The actual mode was never
                // saved, so keep the course but mark its delivery status unknown.
                if(format==LEGACY)online=false;
                else if(count==0)require(segments==0);
                List<Lesson> lessons=new ArrayList<>();
                for(int j=0;j<count;j++){
                    int w=in.readUnsignedByte(),day=in.readUnsignedByte(),first=in.readUnsignedByte(),last=in.readUnsignedByte();
                    require(w>=1&&w<=53&&day>=1&&day<=7&&first>=1&&last>=first&&last<=13);
                    sum+=last-first+1;
                    lessons.add(new Lesson(w,monday.plusWeeks(w-1).plusDays(day-1),first,last,in.readUTF(),in.readUTF(),in.readUTF()));
                }
                require(hours==sum&&total>=0&&segments>=0);
                Course c=new Course(title,code,total,hours,segments,exempt,retake,online,lessons);
                s.courses.add(c);
                for(Lesson l:lessons)s.rows.add(new Schedule.Row(monday,c,l));
            }
            int count=in.readInt();require(count>=0&&count<=240);
            for(int j=0;j<count;j++)s.warnings.add(in.readUTF());
            require(in.readInt()==(int)crc.getValue()&&in.available()==0&&!s.courses.isEmpty());
            s.sortRows();
            return s;
        }catch(RuntimeException | IOException e){throw new IOException(INVALID,e);}
    }
}
