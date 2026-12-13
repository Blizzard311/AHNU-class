package ahnu.timetable;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import ahnu.timetable.CourseCalendar.TimeRange;

/** Beijing wall times. Only the campus bell schedule changes, never the zone offset. */
public final class BellSchedule {
    // AHNU undergraduate 2026–2027 calendar. Reconfirm boundaries in other years.
    private static final String[] START={"08:00","08:50","09:50","10:40","11:30",
        "14:00","14:50","15:40","16:40","17:30","19:00","19:50","20:40"};
    public final LocalDate winter,summer;
    public final int year;
    public static int schoolYear(LocalDate date){
        return date.getYear()-(date.getMonthValue()<8?1:0);
    }
    public BellSchedule(LocalDate winter,LocalDate summer){
        year=schoolYear(winter);
        if(schoolYear(summer)!=year || winter.getYear()!=year || summer.getYear()!=year+1
                || winter.getMonthValue()<8 || summer.getMonthValue()>7)
            throw new IllegalArgumentException("请在本学年秋季和次年春季分别选择日期");
        this.winter=winter;this.summer=summer;
    }
    public static BellSchedule suggested(LocalDate monday){
        int y=schoolYear(monday);
        return new BellSchedule(LocalDate.of(y,10,26),LocalDate.of(y+1,4,6));
    }
    public boolean published(){
        return winter.equals(LocalDate.of(2026,10,26)) && summer.equals(LocalDate.of(2027,4,6));
    }
    public boolean winterOn(LocalDate day){
        int y=schoolYear(day);
        return !day.isBefore(MonthDay.from(winter).atYear(y)) && day.isBefore(MonthDay.from(summer).atYear(y+1));
    }
    public String key(Schedule.Row row){
        return (winterOn(row.lesson.date)?"W/":"S/")+row.slot;
    }
    private static LocalTime start(int period,boolean winter){
        if(period<1||period>13)throw new IllegalArgumentException("节次不在 1 至 13 之间");
        return LocalTime.parse(START[period-1]).plusMinutes(!winter && period>=6?30:0);
    }
    public static TimeRange range(boolean winter,int first,int last){
        if(first>last)throw new IllegalArgumentException("起止节次颠倒");
        return new TimeRange(start(first,winter).toString(),start(last,winter).plusMinutes(45).toString());
    }
    public TimeRange at(Schedule.Row row){
        return range(winterOn(row.lesson.date),row.lesson.first,row.lesson.last);
    }
}
