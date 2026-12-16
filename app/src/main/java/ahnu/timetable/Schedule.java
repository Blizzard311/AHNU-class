package ahnu.timetable;

import java.time.*;
import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;
import ahnu.timetable.AhnuCourseParser.Course;
import ahnu.timetable.AhnuCourseParser.Lesson;
import ahnu.timetable.CourseCalendar.TimeRange;

/** One preview is immutable until the next import. Date, times and course identities are
 * reconstructed here from validated lesson records before handing them to the provider. */
public final class Schedule {
    public static final ZoneId CHINA=ZoneId.of("Asia/Shanghai");
    private static final Pattern CODE_LINE=Pattern.compile("^(?:课程代码[ :]*|课程编号[ :]*)?[0-9]{8}(?![0-9]).*");
    public final LocalDate monday;
    public final List<Course> courses=new ArrayList<>();
    public final List<String> warnings=new ArrayList<>();
    private int rejectedCourses;

    /** Detect failed parsing or an apparently filtered refresh of the same term. */
    public boolean needsReplacementConfirmation(Schedule previous){
        if(previous==null) return false;
        if(rejectedCourses>0||previous.scheduledCount()>0&&scheduledCount()==0) return true;
        if(!monday.equals(previous.monday)) return false;
        Set<String> received=new HashSet<>();
        for(Course c:courses) received.add(c.code);
        for(Course c:previous.courses) if(!received.contains(c.code)) return true;
        return !missingMeetings(previous).isEmpty();
    }
    /** Each lost dated occurrence is counted once, even if its duration has shortened. */
    List<Row> missingMeetings(Schedule previous){
        if(previous==null||!monday.equals(previous.monday))return Collections.emptyList();
        Map<String,Integer> latest=new HashMap<>();
        for(Row row:rows)if(row.course.selectable())latest.merge(row.id,row.lesson.last,Math::max);
        Map<String,Row> missing=new LinkedHashMap<>();
        for(Row old:previous.rows)if(old.course.selectable()&&latest.getOrDefault(old.id,0)<old.lesson.last)
            missing.put(old.id,old);
        return new ArrayList<>(missing.values());
    }
    String replacementDetails(Schedule previous){
        if(previous.scheduledCount()>0&&scheduledCount()==0)
            return "\n\n本次没有可排入日程的课次。请检查网页是否加载完整，替换后原课程提醒将取消。";
        List<Row> lost=missingMeetings(previous);
        if(lost.isEmpty())return "";
        Map<String,Integer> counts=new LinkedHashMap<>();
        for(Row old:lost)counts.merge(old.course.title,1,Integer::sum);
        StringBuilder out=new StringBuilder("\n\n和上次相比，少了或缩短了 "+lost.size()+" 次课：");
        int shown=0;
        for(Map.Entry<String,Integer> group:counts.entrySet()){
            if(shown==5){out.append("\n另有 ").append(counts.size()-shown).append(" 门受影响");break;}
            shown++;
            out.append("\n").append(group.getKey()).append(" · ").append(group.getValue()).append(" 次");
        }
        return out.toString();
    }
    public final List<Row> rows=new ArrayList<>();
    public int scheduledCount(){
        int count=0;
        for(Course c:courses)if(c.selectable())count++;
        return count;
    }
    public static final class Row {
        public final Course course;
        public final Lesson lesson;
        public final String slot,id;
        Row(LocalDate monday,Course c,Lesson l) {
            course=c;lesson=l;slot=l.first+"-"+l.last;
            id=monday+"/"+c.code+"/"+l.date+"/"+l.first;
        }
    }
    public static final class Event {
        public final String id,title,location,description;
        public final long start,end;
        public final int reminder;
        Event(String key,String type,Agenda.Item item,boolean includeNote,int minutes){
            if(!key.startsWith("manual:")||key.length()<=7||item.end<=item.start)
                throw new IllegalArgumentException("无效的手动日程");
            id=key;title=type+" · "+item.title;location=item.place;
            description=includeNote?item.description:"";
            start=item.start;end=item.end;reminder=minutes;
        }
        Event(Event base,String room) {
            id=base.id; title=base.title; location=room; description=base.description;
            start=base.start; end=base.end; reminder=base.reminder;
        }
        Event(Row r,TimeRange time,int minutes) {
            Lesson l=r.lesson;
            id=r.id; title=r.course.title; location=l.campus+" "+l.room;
            description="第"+l.week+"教学周 · 第"+r.slot+"节 · "+l.teacher;
            start=l.date.atTime(time.start).atZone(CHINA).toInstant().toEpochMilli();
            end=l.date.atTime(time.end).atZone(CHINA).toInstant().toEpochMilli();
            reminder=minutes;
        }
    }
    Schedule(LocalDate monday) {this.monday=monday;}
    static boolean plausibleTitle(String line){
        return !line.isEmpty() && line.length()<=80 && !line.matches(".*(?:[0-9]{9,}|授课教师|已安排课时|选课人数|总学分|^[0-9]{4}-[0-9]{4}|校区 |^备注).*");
    }
    public static Schedule parse(String raw,LocalDate monday){
        if(monday.getDayOfWeek()!=DayOfWeek.MONDAY || monday.getYear()<2000 || monday.getYear()>2100)
            throw new IllegalArgumentException("请选择第一教学周的周一");
        if(raw.length()>200000) throw new IllegalArgumentException("课程内容过长，请筛选部分课程后再读取");
        String text=Normalizer.normalize(raw,Normalizer.Form.NFKC).replace('\r','\n')
                .replaceAll("[\\p{Z}\\u200B\\uFEFF\\t]+"," ").trim();
        Schedule result=new Schedule(monday);
        List<String> lines=new ArrayList<>();
        for(String l:text.split("\n+")) if(!l.trim().isEmpty()) lines.add(l.trim());
        List<Integer> starts=new ArrayList<>();
        // A course name directly precedes its 8-digit course code. Special tags may be separate lines.
        for(int i=1;i<lines.size();i++) if(CODE_LINE.matcher(lines.get(i)).matches()){
            int j=i-1;
            while(j>0 && AhnuCourseParser.flagLine(lines.get(j))) j--;
            starts.add(j);
        }
        if(starts.isEmpty()) starts.add(0);
        if(starts.size()>120) throw new IllegalArgumentException("页面内容过多，请按课程筛选后读取");
        Set<String> seen=new HashSet<>();
        for(int i=0;i<starts.size();i++){
            int a=starts.get(i), b=i+1==starts.size()?lines.size():starts.get(i+1);
            String name=a<lines.size()?lines.get(a):"";
            String label=plausibleTitle(name)&&name.length()<=30?name:"第 "+(i+1)+" 门";
            try{
                String block=String.join("\n",lines.subList(a,b)).replaceFirst("(?s)\\s*备注 *:.*$","").trim();
                block=block.replaceFirst("课程(?:代码|编号) *:? *([0-9]{8})","$1");
                Course course=AhnuCourseParser.parse(block,monday);
                if(!plausibleTitle(course.title)) throw new IllegalArgumentException("未找到完整课程名，请打开「全部课程」再读取");
                if(!seen.add(course.code)) throw new IllegalArgumentException("课程编号重复，已保留第一份");
                result.courses.add(course);
                for(Lesson lesson:course.lessons) result.rows.add(new Row(monday,course,lesson));
                if(course.selectable() && course.totalHours>course.scheduledHours)
                    result.warnings.add(course.title+" · 教务总课时 "+course.totalHours+"，已排 "+course.scheduledHours+"。本次只导入已排的课。");
            }catch(IllegalArgumentException e){
                result.rejectedCourses++;
                result.warnings.add(label+" · "+e.getMessage());
            }
        }
        if(result.courses.isEmpty()) throw new IllegalArgumentException(result.warnings.isEmpty()?"未读到完整课程，请检查「全部课程」页面":result.warnings.get(0));
        result.sortRows();
        return result;
    }
    void sortRows(){
        rows.sort(Comparator.comparing((Row r)->r.lesson.date).thenComparingInt(r->r.lesson.first));
    }
    public List<Event> choose(Set<String> selected,Map<String,TimeRange> times,int reminder) {
        return select(selected,times,reminder,false);
    }
    /** A time is tied to a specific dated occurrence. A legacy slot cannot silently replace it. */
    public List<Event> chooseByDate(Set<String> selected,Map<String,TimeRange> times,int reminder) {
        return select(selected,times,reminder,true);
    }
    private List<Event> select(Set<String> selected,Map<String,TimeRange> times,int reminder,boolean byDate){
        if(selected.isEmpty()) throw new IllegalArgumentException("请至少选一次课");
        if(selected.size()>500) throw new IllegalArgumentException("请选择不超过 500 次课，按课程分批导入");
        if(!Arrays.asList(-1,5,10,15,20,30,60).contains(reminder))throw new IllegalArgumentException("请选择提醒时间");
        List<Event> events=new ArrayList<>();
        for(Row r:rows) if(selected.contains(r.id)){
            if(!r.course.selectable())throw new IllegalArgumentException("免听和网课不写入日历");
            TimeRange range=times.get(byDate?r.id:r.slot);
            if(range==null)throw new IllegalArgumentException("请补全第 "+r.slot+" 节的时间");
            events.add(new Event(r,range,reminder));
        }
        if(events.size()!=selected.size())throw new IllegalArgumentException("课表已变化，请重新预览");
        events.sort(Comparator.comparingLong(e->e.start));
        return events;
    }
    public static boolean overlap(List<Event> events){
        long end=0;
        for(Event ev:events){if(ev.start<end)return true;end=Math.max(end,ev.end);}
        return false;
    }
}
