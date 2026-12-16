"""Replay AHNU-class's actual foreground timer and summary code on the JVM.

Requires Python 3.9+ and a JDK with the jdk.compiler module. No Android
runtime or user data. The Android handler is replaced by a virtual queue.
The real scheduling, redraw condition, event index and summary are preserved.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
from subprocess import run

SRC = Path(__file__).resolve().parents[1] / 'app/src/main/java/ahnu/timetable'
activity = (SRC / 'MainActivity.java').read_text(encoding='utf-8')
native = (SRC / 'NativeScreen.java').read_text(encoding='utf-8')


def between(source, begin, end):
    if source.count(begin) != 1:
        raise RuntimeError("Review source selection after refactor: " + begin)
    i = source.index(begin)
    return source[i:source.index(end, i)]


clock = between(activity, 'private final Runnable nextUpdate=', 'final CampusArt.Photos')
refresh = between(native, 'void advanceClock(){', 'NativeScreen(MainActivity')
summary = between(native, 'List<Agenda.Item> rows=book.on(day);', 'if(!rows.isEmpty()){')
badge = between(native, 'String badge=item.badge(shownAt);', 'if(active&&entry!=null')

template = r"""
package ahnu.timetable;
import java.time.*;
import java.util.*;
public final class ClockReplay {
    static final long MIN=60000L;
    // Only this fixture sees the fake clock. Other classes use java.lang.System.
    private static class System {
        static long now;
        static long currentTimeMillis(){return now;}
    }
    private final class Queue {
        Runnable pending;
        long due;
        void removeCallbacks(Runnable action){if(pending==action)pending=null;}
        void postDelayed(Runnable action,long delay){
            require(delay>0&&pending==null,"only one future refresh");
            due=System.now+delay;
            pending=action;
        }
    }
    final Queue root=new Queue();
    final ClockReplay ui=this;
    boolean foreground=true;
    boolean isFinishing(){return false;}
    boolean isDestroyed(){return false;}
    Agenda book;
    int stage;
    LocalDate displayed;
    long shownAt,nextRefresh;
    Planner plan;
    String header;
    ArrayList<String> labels=new ArrayList<>();
    void redraw(){
        trackTime();
        LocalDate day=displayed;
        /*SUMMARY*/
        header=right;
        labels.clear();
        for(Agenda.Item item:rows){
            /*BADGE*/
            labels.add(badge);
        }
    }
    /*REFRESH*/
    /*CLOCK*/
    void advance(long now){
        while(root.pending!=null && root.due<=now){
            require(root.due>System.now,"strictly increasing timer");
            System.now=root.due;
            Runnable callback=root.pending;
            root.pending=null;
            callback.run();
        }
        System.now=now;
    }
    static void require(boolean ok,String msg){
        if(!ok)throw new AssertionError(msg+" at "+Instant.ofEpochMilli(System.now).atZone(Schedule.CHINA));
    }
    static String expected(long now,long start,long end){
        if(now>=end)return "已结束";
        if(now>=start)return "上课中";
        if(start-now>60*MIN)return "";
        return (int)Math.ceil((start-now)/60000.0)+" 分钟后";
    }
    void pair(String startText,int length,int rest){
        long one=LocalDateTime.parse(startText).atZone(Schedule.CHINA).toInstant().toEpochMilli();
        long firstEnd=one+length*MIN,two=firstEnd+rest*MIN,last=two+length*MIN;
        LocalDate term=Agenda.monday(Agenda.day(one));
        Agenda.Item a=new Agenda.Item(1,one,firstEnd,"第一节","甲","",term);
        Agenda.Item b=new Agenda.Item(2,two,last,"第二节","乙","",term);
        book=new Agenda(Arrays.asList(b,a));
        System.now=one-61*MIN+200;
        redraw();armClock();
        int samples=0;
        // 0.5s after each successive second, including every lesson boundary.
        for(long t=one-61*MIN+500;t<=last+MIN+500;t+=1000){
            advance(t);
            String summary=t>=last?"已全部结束":t>=firstEnd?"还剩 1 项":"还剩 2 项";
            require(header.equals(summary),"summary "+header+" != "+summary);
            require(labels.equals(Arrays.asList(expected(t,one,firstEnd),expected(t,two,last))),"badges "+labels);
            samples++;
        }
        // No active events left. The next scheduled transition should be midnight.
        long midnight=Agenda.day(last).plusDays(1).atStartOfDay(Schedule.CHINA).toInstant().toEpochMilli();
        require(root.due>=midnight&&root.due<midnight+500,"next midnight");
        advance(midnight+500);
        require(header.isEmpty()&&labels.isEmpty(),"midnight reset");
        // Resume after a paused interval that spans both a break and a lesson.
        System.now=firstEnd-30000;
        redraw();armClock();
        foreground=false;root.removeCallbacks(nextUpdate);
        advance(two+MIN/2);
        foreground=true;advanceClock();armClock();
        require(labels.equals(Arrays.asList("已结束","上课中"))&&header.equals("还剩 1 项"),"resume in second lesson");
        advance(last+500);
        require(header.equals("已全部结束"),"last lesson ends after resume");
        java.lang.System.out.println("PASS "+startText+" "+length+"+"+rest+"+"+length+" minutes, "+samples+" samples + midnight + resume");
    }
    void boundary(int page){
        stage=page;
        LocalDate date=LocalDate.of(2026,12,13);
        long start=Planner.millis(date,LocalTime.of(9,0));
        Planner.Settings options=new Planner.Settings();
        options.morning="45";
        String key="manual:test";
        options.edits.put(key,new Planner.Edit(key,Planner.MID,"英语","","",start,start+60*MIN,15));
        plan=new Planner(null,BellSchedule.suggested(date),Collections.emptyMap(),options);
        book=plan.agenda;
        System.now=start-61*MIN;
        redraw();armClock();
        if(page==4||page==5){
            require(nextRefresh==start-45*MIN,"wake boundary");
            advance(start-45*MIN+500);
            require(nextRefresh==start-15*MIN,"last notification boundary");
            advance(start-15*MIN+500);
            require(Planner.next(plan.notifications,shownAt)==null,"expired reminder hidden");
        }
        require(nextRefresh==start+60*MIN,"event end boundary");
        advance(start+60*MIN+500);
        require(labels.equals(Collections.singletonList("已结束")),"end after refresh");
        java.lang.System.out.println("PASS page "+page+" refresh boundaries");
    }
    public static void main(String[] args){
        for(int page:new int[]{1,4,5})new ClockReplay().boundary(page);
        new ClockReplay().pair("2026-12-13T09:32",45,5);
        new ClockReplay().pair("2026-12-13T10:08",5,5);
        new ClockReplay().pair("2026-10-22T14:30",45,5);
        new ClockReplay().pair("2026-10-29T14:00",45,5);
        new ClockReplay().pair("2026-12-31T19:00",45,15);
    }
}
"""
source = (template.replace('/*CLOCK*/', clock).replace('/*REFRESH*/', refresh)
          .replace('/*SUMMARY*/', summary).replace('/*BADGE*/', badge))
with TemporaryDirectory(prefix='ahnu_clock_') as work:
    test = Path(work) / 'ClockReplay.java'
    test.write_text(source, encoding='utf-8')
    actual = [str(SRC / (name+'.java')) for name in
              ['Agenda', 'Schedule', 'AhnuCourseParser', 'CourseCalendar', 'Planner', 'BellSchedule']]
    run(['java','-m','jdk.compiler/com.sun.tools.javac.Main','-encoding','UTF-8',
         '-d',work,*actual,str(test)],check=True)
    for zone in ['Asia/Shanghai','Asia/Tokyo','America/Los_Angeles']:
        print('System timezone:', zone, flush=True)
        run(['java','-Duser.timezone='+zone,'-cp',work,'ahnu.timetable.ClockReplay'],check=True)
