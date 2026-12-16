import ahnu.timetable.*;
import java.time.*;
import java.util.*;

public final class PlannerTest {
    static int n;
    static final LocalDate MON=LocalDate.of(2026,10,19);
    static final BellSchedule bells=BellSchedule.suggested(MON);
    static long t(int days,String time){return Planner.millis(MON.plusDays(days),LocalTime.parse(time));}
    static void check(boolean b){if(!b)throw new AssertionError("planner check "+(n+1));n++;}
    static Planner plan(Schedule s,Planner.Settings o){return new Planner(s,bells,new HashMap<>(),o);}
    static String block(int code,String name,String place,String slots){
        return name+"\n"+code+"公共基础课程\n总课时(4)已安排课时(4)\n授课教师：王老师\n演示班 1~2周 周一 "+slots+" 赭山校区 "+place+" 王老师\n";
    }
    static void add(Planner.Settings opts,String id,String kind,int d,String time,int minutes){
        long start=t(d,time);String key="manual:"+id;
        opts.edits.put(key,new Planner.Edit(key,kind,"课程"+id,"教室","备注",start,start+3600000L,minutes));
    }
    public static void main(String[] ignored)throws Exception{
        Schedule s=Schedule.parse(block(97777770,"微积分","教学楼1234","第三节~第四节")+
                block(97777771,"英语","田楼8419","第六节~第七节")+
                block(97777772,"宏观经济学","教学楼401","第九节~第十节")+
                block(97777773,"会计学","田楼8110","第十一节~第十二节")+
                block(97777774,"大学物理重修免听","教学楼1402","第一节~第二节")+
                "线上课\n98765431公共基础课程\n总课时(10)\n授课教师：李老师\n",MON);
        check(s.courses.size()==6&&s.scheduledCount()==4&&s.rows.size()==10);
        Planner.Settings o=new Planner.Settings();
        Planner p=plan(s,o);
        check(p.entries.size()==8&&p.wakes.isEmpty()&&p.notifications.isEmpty());
        check(p.entries.get(0).item.title.equals("微积分"));
        o.morning="45";o.afternoon="30";o.before=15;
        p=plan(s,o);
        check(p.wakes.size()==4&&p.notifications.size()==8);
        check(p.wakes.get(0).at==t(0,"09:05"));check(p.wakes.get(1).at==t(0,"14:00"));
        check(p.wakes.get(2).at==t(7,"09:05"));check(p.wakes.get(3).at==t(7,"13:30"));
        check(Planner.next(p.wakes,t(0,"14:00")).at==t(7,"09:05"));
        check(Planner.next(p.wakes,t(7,"13:30"))==null);
        check(p.notifications.get(0).at==t(0,"09:35"));
        String id=p.entries.get(0).key;
        o.edits.put(id,new Planner.Edit(id,Planner.ROOM,"微积分","教学楼1538","带教材",0,0,-1));
        p=plan(s,o);
        check(p.notifications.size()==7&&p.wakes.size()==4);
        check(p.byKey.get(id).type.equals(Planner.ROOM)&&p.byKey.get(id).item.place.equals("教学楼1538"));
        check(p.byKey.get(id).item.description.contains("带教材"));
        check(p.entries.get(4).item.place.contains("1234"));
        check(p.agenda.on(MON).size()==4);
        o.morning="07:30";o.afternoon="14:15";
        p=plan(s,o);
        check(p.wakes.size()==3&&p.wakes.get(1).at==t(0,"14:15"));
        check(p.wakes.get(0).at==t(0,"07:30"));
        o.morning="off";
        check(plan(s,o).wakes.size()==1);
        o.edits.clear();o.morning="60";o.afternoon="15";
        add(o,"exam",Planner.FINAL,0,"08:30",60);
        add(o,"exam2",Planner.MID,1,"14:00",1440);
        add(o,"makeup",Planner.MAKEUP,1,"09:00",15);
        add(o,"evening",Planner.MAKEUP,1,"19:00",0);
        add(o,"memo",Planner.NOTE,0,"07:30",0);
        add(o,"memo2",Planner.NOTE,2,"09:30",10);
        p=plan(s,o);
        check(p.overlap("manual:exam",t(0,"08:30"),t(0,"09:50"))==null);
        check(p.overlap("manual:exam",t(0,"08:30"),t(0,"09:51")).item.title.equals("微积分"));
        check(p.overlap("new",t(0,"09:29"),t(0,"09:36")).key.equals("manual:exam"));
        check(p.overlap("new",t(2,"09:30"),t(2,"09:40"))==null);
        check(p.entries.size()==14&&p.notifications.size()==14);
        check(p.wakes.size()==6);
        check(p.wakes.get(0).at==t(0,"07:30")&&p.wakes.get(0).entry.type.equals(Planner.FINAL));
        check(p.wakes.get(2).at==t(1,"08:00")&&p.wakes.get(2).entry.type.equals(Planner.MAKEUP));
        check(p.wakes.get(3).at==t(1,"13:45")&&p.wakes.get(3).entry.type.equals(Planner.MID));
        check(p.wakes.get(4).at==t(7,"08:50"));
        check(Planner.due(p.notifications,t(0,"07:30"),t(0,"07:30")).size()==2);
        Planner.Entry first=p.notifications.get(0).entry;
        try {
            java.lang.reflect.Constructor<Planner.Signal> ctor=Planner.Signal.class.getDeclaredConstructor(long.class,Planner.Entry.class,boolean.class);
            ctor.setAccessible(true);
            long at=t(0,"07:30");
            List<Planner.Signal> near=Arrays.asList(ctor.newInstance(at,first,false),ctor.newInstance(at+1000,first,false));
            check(Planner.due(near,at,at).size()==1);
            check(Planner.due(near,at+1000,at).isEmpty());
            check(Planner.due(near,at,at+1000).size()==2);
        }catch(ReflectiveOperationException e){throw new AssertionError(e);}
        check(Planner.due(p.notifications,t(0,"07:30"),t(0,"08:01")).stream()
            .map(signal->signal.entry.key).toList().equals(List.of("manual:exam")));
        check(Planner.due(p.notifications,t(0,"07:30"),t(0,"08:31")).isEmpty());
        check(Planner.due(p.wakes,t(0,"07:30"),t(0,"08:01")).isEmpty());
        check(Planner.due(p.notifications,t(0,"07:30"),t(0,"07:00")).isEmpty());
        check(Planner.due(p.wakes,t(0,"07:30"),t(0,"07:31")).size()==1);
        check(Planner.due(p.wakes,t(1,"13:45"),t(1,"14:02")).isEmpty());
        check(Planner.due(p.wakes,0,t(1,"14:00")).isEmpty());
        check(p.byKey.get("manual:exam2").reminder()==t(0,"14:00"));
        Planner.Entry exam=p.byKey.get("manual:exam2");
        Schedule.Event safe=exam.calendarEvent(false,false),withNotes=exam.calendarEvent(true,true);
        check(safe.description.isEmpty()&&safe.reminder==-1&&safe.title.startsWith(Planner.MID));
        check(withNotes.description.equals("备注")&&withNotes.reminder==1440&&withNotes.id.equals(safe.id));
        String event=CourseCalendar.ics(Collections.singletonList(safe));
        check(!event.contains("VALARM")&&!event.contains("备注")&&event.contains("LOCATION:教室"));
        check(CourseCalendar.ics(Collections.singletonList(withNotes)).contains("TRIGGER:-PT1440M"));
        long target=t(1,"07:30");
        check(Planner.nextClockOccurrence(target,t(0,"19:00"),Schedule.CHINA));
        check(Planner.nextClockOccurrence(target,t(0,"19:00"),ZoneId.of("America/Los_Angeles")));
        check(!Planner.nextClockOccurrence(target,t(0,"07:29"),Schedule.CHINA));
        check(!Planner.nextClockOccurrence(target,target,Schedule.CHINA));
        check(!Planner.nextClockOccurrence(target,target+1000,Schedule.CHINA));
        p=plan(null,o);check(p.wakes.size()==3&&p.entries.size()==6&&p.notifications.size()==6);
        o.edits.remove("manual:exam");check(plan(null,o).wakes.size()==2);
        o.edits.clear();
        Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
        times.put("W/6-7",new CourseCalendar.TimeRange("14:20","16:00"));
        p=new Planner(s,bells,times,o);
        check(p.wakes.get(3).at==t(7,"14:05"));check(p.wakes.get(1).at==t(0,"14:15"));
        check(p.entries.stream().noneMatch(e->e.item.title.contains("物理")));
        for(Planner.Entry e:p.entries){
            check(e==p.byKey.get(e.key));check(e==p.byId.get(e.item.id));check(e.item.id<0);check(e.item.end>e.item.start);
        }
        System.out.println("Planner checks passed: "+n);
    }
}
