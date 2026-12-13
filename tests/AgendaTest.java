import ahnu.timetable.*;
import java.time.*;
import java.util.*;

public class AgendaTest {
    private static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("agenda check "+(n+1));n++;}
    private static long at(String when){
        return LocalDateTime.parse(when).atZone(Schedule.CHINA).toInstant().toEpochMilli();
    }
    static Agenda.Item lesson(int id,long start,long end){
        return new Agenda.Item(id,start,end,"测试课"+id,"教室","测试",LocalDate.of(2026,8,31));
    }
    public static void main(String[] args){
        long minute=60000L;
        long start=at("2026-12-13T09:50"),end=start+45*minute,second=end+5*minute;
        long tomorrow=at("2026-12-14T00:00");
        Agenda.Item a=lesson(1,start,end),b=lesson(2,second,second+45*minute),later=lesson(3,tomorrow+480*minute,tomorrow+525*minute);
        Agenda agenda=new Agenda(Arrays.asList(later,b,a,lesson(4,end,start)));
        check(agenda.all.size()==3);
        check(agenda.all.get(0)==a);
        check(agenda.next(start-1)==a);
        check(agenda.next(start)==a);
        check(!a.active(start-1)&&a.active(start)&&a.active(end-1)&&!a.active(end));
        check(agenda.next(end-1)==a&&agenda.next(end)==b);
        check(agenda.next(second)==b);
        check(agenda.next(later.end)==null);
        check(a.badge(start-60*minute-1).isEmpty());
        check(a.badge(start-60*minute).equals("60 分钟后"));
        check(a.badge(start-1).equals("1 分钟后"));
        check(a.badge(start).equals("上课中"));
        check(a.badge(end).equals("已结束"));
        check(b.badge(end).equals("5 分钟后"));
        check(agenda.nextChange(start-60*minute-10)==start-60*minute);
        check(agenda.nextChange(start-1)==start);
        check(agenda.nextChange(start)==start+minute);
        check(agenda.nextChange(end-1)==end);
        check(agenda.nextChange(second-1)==second);
        check(agenda.nextChange(second)==b.end);
        check(agenda.nextChange(b.end)==tomorrow);
        check(Agenda.EMPTY.nextChange(start)==tomorrow);
        check(Agenda.monday(a.date).equals(LocalDate.of(2026,12,7)));
        check(agenda.weekCount(a.date)==2);
        check(agenda.weekCount(a.date.plusDays(1))==1);
        check(agenda.on(a.date).get(0)==a&&agenda.on(a.date).get(1)==b);
        check(agenda.on(a.date.minusDays(1)).isEmpty());
        check(Agenda.clock(start).equals("09:50"));
        check(Agenda.clock(second).equals("10:40"));
        check(Agenda.day(tomorrow-1).equals(a.date));
        check(Agenda.day(tomorrow).equals(later.date));
        check(Agenda.monday(LocalDate.of(2027,1,1)).equals(LocalDate.of(2026,12,28)));
        Agenda overlap=new Agenda(Arrays.asList(a,lesson(6,start+minute,start+24*minute)));
        check(overlap.nextChange(start)==start+minute&&overlap.nextChange(start+minute)==start+24*minute);
        check(overlap.next(start+2*minute)==a);
        check(!a.equals(null)&&a.equals(lesson(1,start,end))&&!a.equals(lesson(1,start,end-1)));
        try{agenda.on(a.date).clear();throw new AssertionError("immutable days");}catch(UnsupportedOperationException correct){n++;}
        try{agenda.all.clear();throw new AssertionError("immutable list");}catch(UnsupportedOperationException correct){n++;}
        // Compare the real alarm sequence with minute-by-minute observable state changes.
        for(long t=start-90*minute;t<b.end;t+=minute){
            long next=t+minute;
            while(next<tomorrow && a.badge(t).equals(a.badge(next)) && b.badge(t).equals(b.badge(next)))next+=minute;
            check(agenda.nextChange(t)==next);
        }
        System.out.println("Agenda checks passed: "+n);
    }
}
