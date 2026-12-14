package ahnu.timetable;

import java.util.*;

/** Keep same-term export choices. Newly selectable courses retain the default opt-in. */
final class ExportSelection {
    private ExportSelection(){}
    static String key(Schedule.Row row){
        return row.course.code+"/"+row.lesson.week+"/"+row.lesson.date.getDayOfWeek().getValue()+"/"+row.slot;
    }
    static void keep(Schedule previous,Schedule next,Set<String> enabled,Set<String> skipped){
        boolean same=previous!=null&&previous.monday.equals(next.monday);
        Set<String> previouslySelectable=new HashSet<>();
        if(same)for(AhnuCourseParser.Course course:previous.courses)
            if(course.selectable())previouslySelectable.add(course.code);
        Set<String> choices=new LinkedHashSet<>();
        for(AhnuCourseParser.Course course:next.courses)
            if(course.selectable()&&(!previouslySelectable.contains(course.code)||enabled.contains(course.code)))
                choices.add(course.code);
        enabled.clear();
        enabled.addAll(choices);
        if(same){
            Set<String> occurrences=new HashSet<>();
            for(Schedule.Row row:next.rows)if(row.course.selectable())occurrences.add(key(row));
            skipped.retainAll(occurrences);
        }else skipped.clear();
    }
}
