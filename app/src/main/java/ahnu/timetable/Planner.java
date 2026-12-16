package ahnu.timetable;

import java.time.*;
import java.util.*;
import ahnu.timetable.CourseCalendar.TimeRange;

/** The local timetable is independent of the Calendar Provider and of export filters. */
public final class Planner {
    public static final String CLASS="上课",MAKEUP="补课",ROOM="换教室",MID="期中考试",FINAL="期末考试",NOTE="其他提醒";
    public static final int FOLLOW=-2, OFF=-1;
    public static final class Edit {
        public final String id,type,title,room,note;
        public final long start,end;
        public final int minutes;
        public Edit(String id,String type,String title,String room,String note,long start,long end,int minutes){
            this.id=id;this.type=type;this.title=title;this.room=room;this.note=note;
            this.start=start;this.end=end;this.minutes=minutes;
        }
        public boolean manual(){return id.startsWith("manual:");}
    }
    public static final class Settings {
        public int before=OFF;
        // "off", whole minutes before class, or a fixed local time such as 07:00.
        public String morning="off", afternoon="off";
        public final Map<String,Edit> edits=new LinkedHashMap<>();
    }
    public static final class Entry {
        public final String key,type;
        public final Agenda.Item item;
        public final Schedule.Row row;
        public final Edit edit;
        public final int before;
        Entry(String key,String type,Agenda.Item item,Schedule.Row row,Edit edit,int before){
            this.key=key;this.type=type;this.item=item;this.row=row;this.edit=edit;this.before=before;
        }
        public int part(){
            if(row!=null)return row.lesson.first<=5?1:row.lesson.first<=10?2:0;
            if(type.equals(NOTE))return 0;
            LocalTime t=Instant.ofEpochMilli(item.start).atZone(Schedule.CHINA).toLocalTime();
            return t.isBefore(LocalTime.NOON)?1:t.isBefore(LocalTime.of(18,30))?2:0;
        }
        public long reminder(){return before<0?0:item.start-60000L*before;}
        public Schedule.Event calendarEvent(boolean includeNote,boolean alert){
            return new Schedule.Event(key,type,item,includeNote,alert?before:OFF);
        }
    }
    public static final class Signal {
        public final long at;
        public final Entry entry;
        public final boolean wake;
        Signal(long time,Entry row,boolean wake){at=time;entry=row;this.wake=wake;}
        public String label(){return wake?(entry.part()==1?"早起闹钟":"午休闹钟"):entry.type;}
    }
    public final List<Entry> entries=new ArrayList<>();
    public final List<Signal> notifications=new ArrayList<>(),wakes=new ArrayList<>();
    public final Map<Long,Entry> byId=new HashMap<>();
    public final Map<String,Entry> byKey=new HashMap<>();
    public final Agenda agenda;
    public Planner(Schedule term, BellSchedule bells, Map<String,TimeRange> times,Settings options){
        List<Agenda.Item> items=new ArrayList<>();
        long id=-1;
        if(term!=null)for(Schedule.Row r:term.rows){
            if(!r.course.selectable())continue;
            TimeRange range=times.get(bells.key(r));
            Schedule.Event base=new Schedule.Event(r,range==null?bells.at(r):range,-1);
            Edit change=options.edits.get(r.id);
            String room=change==null||change.room.isEmpty()?base.location:change.room;
            String desc=base.description+(change==null||change.note.isEmpty()?"":"\n"+change.note);
            String kind=room.equals(base.location)?CLASS:ROOM;
            int before=change==null||change.minutes==FOLLOW?options.before:change.minutes;
            Agenda.Item item=new Agenda.Item(id--,base.start,base.end,base.title,room,desc,term.monday);
            add(items,new Entry(r.id,kind,item,r,change,before));
        }
        for(Edit edit:options.edits.values())if(edit.manual()&&edit.end>edit.start){
            LocalDate first=term==null?Agenda.monday(Agenda.day(edit.start)):term.monday;
            Agenda.Item item=new Agenda.Item(id--,edit.start,edit.end,edit.title,edit.room,edit.note,first);
            add(items,new Entry(edit.id,edit.type,item,null,edit,edit.minutes));
        }
        agenda=new Agenda(items);
        Set<String> first=new HashSet<>();
        for(Agenda.Item item:agenda.all){
            Entry e=byId.get(item.id);entries.add(e);
            if(e.before>=0)notifications.add(new Signal(e.reminder(),e,false));
            int part=e.part();
            if(part==0||!first.add(item.date+"/"+part))continue;
            String mode=part==1?options.morning:options.afternoon;
            if(!mode.equals("off")){
                long at=mode.contains(":")?millis(item.date,LocalTime.parse(mode)):item.start-60000L*Integer.parseInt(mode);
                if(at<=item.start)wakes.add(new Signal(at,e,true));
            }
        }
        notifications.sort(Comparator.comparingLong(s->s.at));
        wakes.sort(Comparator.comparingLong(s->s.at));
    }
    private void add(List<Agenda.Item> items,Entry e){
        items.add(e.item);byId.put(e.item.id,e);byKey.put(e.key,e);
    }
    public Entry overlap(String key,long begin,long end){
        for(Entry e:entries){
            if(e.item.start>=end)break;
            if(!e.key.equals(key)&&e.item.end>begin&&!e.type.equals(NOTE))return e;
        }
        return null;
    }
    /** Match an occurrence by teaching week and slot; manual events keep their dates. */
    static Map<String,String> rebasedKeys(Schedule before,Schedule after){
        Map<String,String> changes=new LinkedHashMap<>();
        if(before.monday.equals(after.monday))return changes;
        Map<String,String> target=new HashMap<>();
        for(Schedule.Row row:after.rows)if(row.course.selectable())target.put(occurrence(row),row.id);
        for(Schedule.Row row:before.rows)if(row.course.selectable()){
            String id=target.get(occurrence(row));
            if(id!=null)changes.put(row.id,id);
        }
        return changes;
    }
    private static String occurrence(Schedule.Row row){
        return row.course.code+"/"+row.lesson.week+"/"+row.lesson.date.getDayOfWeek()+"/"+row.slot;
    }
    public static long millis(LocalDate d,LocalTime t){return d.atTime(t).atZone(Schedule.CHINA).toInstant().toEpochMilli();}
    /** ACTION_SET_ALARM accepts a local hour and minute, with no one-off date. */
    public static boolean nextClockOccurrence(long at,long now,ZoneId zone){
        if(at<=now||at%60000L!=0)return false;
        ZonedDateTime target=Instant.ofEpochMilli(at).atZone(zone);
        LocalDate today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDateTime candidate=today.atTime(target.toLocalTime());
        if(candidate.atZone(zone).toInstant().toEpochMilli()<=now)candidate=candidate.plusDays(1);
        return zone.getRules().getValidOffsets(candidate).size()==1&&candidate.atZone(zone).equals(target);
    }
    public static Signal next(List<Signal> list,long after){
        for(Signal s:list)if(s.at>after)return s;
        return null;
    }
    public static List<Signal> due(List<Signal> list,long at,long now){
        List<Signal> out=new ArrayList<>();
        if(at<=0||at>now)return out;
        for(Signal s:list)if(s.at>=at&&s.at<=now&&s.entry.item.end>now){
            boolean recent=now-s.at<30*60000L;
            // Ordinary reminders are still useful before the event, even after delayed delivery.
            if(s.wake?recent&&now<s.entry.item.start+60000L:recent||now<s.entry.item.start)out.add(s);
        }
        return out;
    }
}
