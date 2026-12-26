package ahnu.timetable;

import java.time.*;

/** Accumulate date hints from the grid and course list without changing the saved term. */
final class ImportDate {
    private LocalDate pending;
    private boolean explicit, uncertain;

    void observe(String raw, boolean isExplicit, boolean review) {
        uncertain |= review;
        if(raw.isEmpty())return;
        LocalDate date;
        try {
            date=LocalDate.parse(raw);
            if(!valid(date)){uncertain=true;return;}
        }catch(DateTimeException invalid){uncertain=true;return;}
        if(pending!=null&&!pending.equals(date))uncertain=true;
        if(pending==null||!explicit||isExplicit){
            pending=date;
            explicit=isExplicit;
        }
    }

    LocalDate suggested(LocalDate saved){return pending==null?saved:pending;}
    boolean requiresConfirmation(){return pending==null||uncertain;}
    static boolean valid(LocalDate date){
        return date.getDayOfWeek()==DayOfWeek.MONDAY && date.getYear()>=2000 && date.getYear()<=2100;
    }
    void reset(){pending=null;explicit=false;uncertain=false;}
}
