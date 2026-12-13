package ahnu.timetable;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Read-only projection of marked calendar events. Dates always use the campus clock. */
public final class Agenda {
    public static final Agenda EMPTY=new Agenda(Collections.emptyList());
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("HH:mm",Locale.ROOT).withZone(Schedule.CHINA);
    public static LocalDate day(long time){return Instant.ofEpochMilli(time).atZone(Schedule.CHINA).toLocalDate();}
    public static String clock(long time){return CLOCK.format(Instant.ofEpochMilli(time));}
    public static LocalDate monday(LocalDate day){return day.minusDays(day.getDayOfWeek().getValue()-1L);}
    public static final class Item {
        public final long id,start,end;
        public final String title,place,description;
        public final LocalDate date,term;
        public Item(long id,long start,long end,String title,String place,String description,LocalDate term){
            this.id=id;this.start=start;this.end=end;this.term=term;date=day(start);
            this.title=title==null||title.trim().isEmpty()?"未命名课程":title;
            this.place=place==null?"":place;
            this.description=description==null?"":description;
        }
        public boolean active(long now){return start<=now && now<end;}
        public String badge(long now){
            if(end<=now)return "已结束";
            if(active(now))return "上课中";
            if(!day(now).equals(date))return "";
            long remaining=1+(start-now-1)/60000L;
            return remaining<=60?remaining+" 分钟后":"";
        }
        @Override public boolean equals(Object other){
            if(!(other instanceof Item))return false;
            Item x=(Item)other;
            return id==x.id && start==x.start && end==x.end && term.equals(x.term) &&
                    title.equals(x.title) && place.equals(x.place) && description.equals(x.description);
        }
        @Override public int hashCode(){return Long.hashCode(id);}
    }
    public final List<Item> all;
    private final Map<LocalDate,List<Item>> days=new HashMap<>();
    public Agenda(Collection<Item> entries){
        ArrayList<Item> sorted=new ArrayList<>();
        for(Item item:entries)if(item.end>item.start)sorted.add(item);
        sorted.sort(Comparator.comparingLong((Item item)->item.start).thenComparingLong(item->item.id));
        all=Collections.unmodifiableList(sorted);
        for(Item item:all)days.computeIfAbsent(item.date,d->new ArrayList<>()).add(item);
        days.replaceAll((d,list)->Collections.unmodifiableList(list));
    }
    public List<Item> on(LocalDate day){return days.getOrDefault(day,Collections.emptyList());}
    public Item next(long now){
        for(Item item:all)if(item.end>now)return item;
        return null;
    }
    public int weekCount(LocalDate inWeek){
        int total=0;
        LocalDate first=monday(inWeek);
        for(int i=0;i<7;i++)total+=on(first.plusDays(i)).size();
        return total;
    }
    /** No periodic database refresh. Only wake the visible UI at meaningful transitions. */
    public long nextChange(long now){
        LocalDate today=day(now);
        long next=today.plusDays(1).atStartOfDay(Schedule.CHINA).toInstant().toEpochMilli();
        for(Item item:all){
            if(item.date.isAfter(today))break;
            if(item.end<=now)continue;
            if(item.start<=now)next=Math.min(next,item.end);
            else{
                long delta=item.start-now;
                long left=delta>3600000L?delta-3600000L:1+(delta-1)%60000L;
                next=Math.min(next,now+left);
            }
        }
        return next;
    }
}
