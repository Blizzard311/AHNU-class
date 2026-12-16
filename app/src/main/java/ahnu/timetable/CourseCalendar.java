package ahnu.timetable;

import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import ahnu.timetable.AhnuCourseParser.Course;
import ahnu.timetable.AhnuCourseParser.Lesson;

/** 将选中的日期导出为 UTF-8 iCalendar。调用者需要传入核对过的起止时间。 */
public final class CourseCalendar {
    private CourseCalendar() {}
    private static final DateTimeFormatter UTC=DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'",Locale.ROOT)
            .withZone(ZoneOffset.UTC);

    public static final class TimeRange {
        public final LocalTime start, end;
        public TimeRange(String from, String to) {
            start=LocalTime.parse(from); end=LocalTime.parse(to);
            if (!end.isAfter(start)) throw new IllegalArgumentException("结束时间应晚于开始时间");
        }
    }
    private static String escape(String s) {
        return s.replace("\\","\\\\").replace("\r\n","\n").replace("\r","\n")
                .replace("\n","\\n").replace(";","\\;").replace(",","\\,");
    }
    private static void line(StringBuilder out, String s) {
        int width=0;
        for (int i=0;i<s.length();) {
            int ch=s.codePointAt(i);
            int n=ch<128?1:ch<2048?2:ch<65536?3:4;
            if (width+n>75) { out.append("\r\n "); width=1; }
            out.appendCodePoint(ch); width+=n; i+=Character.charCount(ch);
        }
        out.append("\r\n");
    }

    public static String ics(List<Schedule.Event> events) {
        if(events.isEmpty()) throw new IllegalArgumentException("没有选中的课程");
        StringBuilder out=new StringBuilder();
        line(out,"BEGIN:VCALENDAR");
        line(out,"VERSION:2.0");
        line(out,"PRODID:-//Blizzard311//AHNU-class//ZH");
        line(out,"CALSCALE:GREGORIAN");
        String now=UTC.format(Instant.now());
        for (Schedule.Event e:events) {
            String uid=UUID.nameUUIDFromBytes(e.id.getBytes(StandardCharsets.UTF_8)).toString();
            line(out,"BEGIN:VEVENT");
            line(out,"UID:"+uid+"@kexu.invalid");
            line(out,"DTSTAMP:"+now);
            line(out,"DTSTART:"+UTC.format(Instant.ofEpochMilli(e.start)));
            line(out,"DTEND:"+UTC.format(Instant.ofEpochMilli(e.end)));
            line(out,"SUMMARY:"+escape(e.title));
            line(out,"LOCATION:"+escape(e.location));
            line(out,"DESCRIPTION:"+escape(e.description));
            line(out,"CLASS:PRIVATE");
            if(e.reminder>=0){
                line(out,"BEGIN:VALARM");
                line(out,"ACTION:DISPLAY");
                line(out,"TRIGGER:-PT"+e.reminder+"M");
                line(out,"DESCRIPTION:"+escape(e.title));
                line(out,"END:VALARM");
            }
            line(out,"END:VEVENT");
        }
        line(out,"END:VCALENDAR");
        return out.toString();
    }

    // Single course entry point retained for command line tests.
    public static String export(Course course, LocalDate from, LocalDate through,
                                Map<String,TimeRange> ranges, Set<LocalDate> skip,
                                boolean includeExempt) {
        if(course.exempt)throw new IllegalArgumentException("免听课不导出");
        List<Schedule.Event> events=new ArrayList<>();
        for(Lesson l:course.lessons) {
            if(l.date.isBefore(from)||l.date.isAfter(through)||skip.contains(l.date))continue;
            LocalDate mon=l.date.minusWeeks(l.week-1).minusDays(l.date.getDayOfWeek().getValue()-1);
            Schedule.Row r=new Schedule.Row(mon,course,l);
            TimeRange time=ranges.get(r.slot);
            if(time==null)throw new IllegalArgumentException("缺少第"+r.slot+"节的起止时间");
            events.add(new Schedule.Event(r,time,-1));
        }
        return ics(events);
    }
}
