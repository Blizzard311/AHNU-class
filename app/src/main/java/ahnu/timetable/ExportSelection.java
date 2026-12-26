package ahnu.timetable;

import java.util.*;

/** Keep same-term export choices. Newly selectable courses retain the default opt-in. */
final class ExportSelection {
    private ExportSelection(){}
    static String key(Schedule.Row row){
        return row.course.code+"/"+row.lesson.week+"/"+row.lesson.date.getDayOfWeek().getValue()+"/"+row.lesson.first;
    }
    /** Old copies stored first-last; use the same identity as Schedule.Row. */
    static Set<String> migrate(Set<String> keys){
        Set<String> result=new HashSet<>();
        for(String key:keys)result.add(key.replaceFirst("^(\\d{8}/\\d{1,2}/[1-7]/\\d{1,2})-\\d{1,2}$","$1"));
        return result;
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
            Set<String> migrated=migrate(skipped);
            skipped.clear();skipped.addAll(migrated);
            Set<String> occurrences=new HashSet<>();
            for(Schedule.Row row:next.rows)if(row.course.selectable())occurrences.add(key(row));
            skipped.retainAll(occurrences);
        }else skipped.clear();
    }
}
