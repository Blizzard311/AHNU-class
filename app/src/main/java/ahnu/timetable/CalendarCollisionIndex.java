package ahnu.timetable;

import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;

/** Only compare tagged lessons in the app's own calendar, not external or manual events. */
final class CalendarCollisionIndex {
    private static final Pattern LESSON=Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}/[0-9]{8}/[0-9]{4}-[0-9]{2}-[0-9]{2}/[0-9]{1,2}");
    private final Map<String,Schedule.Event> keys=new HashMap<>();
    private LocalDate first,last;
    CalendarCollisionIndex(List<Schedule.Event> events){
        for(Schedule.Event event:events)if(LESSON.matcher(event.id).matches()){
            LocalDate date=Agenda.day(event.start);
            if(first==null||date.isBefore(first))first=date;
            if(last==null||date.isAfter(last))last=date;
            keys.put(event.id.substring(11),event);
        }
    }
    boolean empty(){return first==null;}
    long start(){return first.atStartOfDay(Schedule.CHINA).toInstant().toEpochMilli();}
    long end(){return last.plusDays(1).atStartOfDay(Schedule.CHINA).toInstant().toEpochMilli();}
    Schedule.Event duplicate(String oldId,long oldStart){
        if(oldId==null||!LESSON.matcher(oldId).matches())return null;
        Schedule.Event proposed=keys.get(oldId.substring(11));
        return proposed!=null&&!oldId.equals(proposed.id)&&Agenda.day(oldStart).equals(Agenda.day(proposed.start))?proposed:null;
    }
}
