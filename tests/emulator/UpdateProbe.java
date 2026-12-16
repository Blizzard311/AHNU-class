package ahnu.timetable;

import android.app.*;
import android.content.*;
import android.os.*;
import java.time.*;
import java.util.*;
import java.util.function.*;

public final class UpdateProbe extends Instrumentation {
    @Override public void onCreate(Bundle b){super.onCreate(b);start();}
    private final LocalDate term=LocalDate.of(2028,8,28);
    private CalendarStore database;
    private int checks;
    private static String sample(int count){
        StringBuilder result=new StringBuilder();
        for(int i=0;i<count;i++){
            result.append("日历回归测试课").append(i+1).append("\n").append(92780510+i)
            .append("公共基础课程\n总课时(51)已安排课时(51)\n授课教师：测试教师\n一班 1~17周 周")
            .append("一二三四五".charAt(i%5)).append(" 第").append(1+3*(i/5)).append("节~第")
            .append(3+3*(i/5)).append("节 赭山校区 教学楼").append(1400+i).append(" 测试教师\n");
        }
        return result.toString();
    }
    private List<Schedule.Event> select(Schedule s,int reminder,Predicate<Schedule.Row> accept){
        Map<String,CourseCalendar.TimeRange> times=new HashMap<>();
        BellSchedule rules=BellSchedule.suggested(term);
        for(Schedule.Row r:s.rows)if(accept.test(r))times.put(r.id,rules.at(r));
        return s.chooseByDate(times.keySet(),times,reminder);
    }
    private void check(boolean ok,String stage){
        if(!ok)throw new AssertionError(stage);
        checks++;
    }
    private void status(String line){Bundle b=new Bundle();b.putString("step",line);sendStatus(1,b);}
    @Override public void onStart(){
        Bundle report=new Bundle();
        int result=Activity.RESULT_CANCELED;
        boolean authorized=false;
        try{
            if(!Build.FINGERPRINT.contains("sdk_"))throw new IllegalStateException("Dedicated SDK emulator required");
            database=new CalendarStore(getTargetContext());
            check(database.owned(term).isEmpty(),"start with empty test term");
            authorized=true;
            String src=sample(13);
            Schedule s=Schedule.parse(src,term);
            List<Schedule.Event> all=select(s,20,r->true);
            check(all.size()==221&&s.warnings.isEmpty(),"full term");
            check(database.inspect(s,all).added==221,"initial counts");
            long ms=SystemClock.elapsedRealtime();
            check(database.write(term,all).startsWith("新增 221 次"),"all inserted");
            status("inserted 221 including all reminders in "+(SystemClock.elapsedRealtime()-ms)+"ms");
            Map<String,Long> ids=database.owned(term);
            check(ids.size()==221,"stored size");
            CalendarStore.Plan plan=database.inspect(s,all);
            check(plan.same==221 && plan.missing==0 && plan.changed==0,"unchanged");
            List<Schedule.Event> partial=select(s,20,r->r.lesson.week==1&&r.course.code.equals("92780510"));
            CalendarStore.Plan partialPlan=database.inspect(s,partial);
            check(partialPlan.missing==0 && partialPlan.same==1,"deliberate exclusions not treated as removed");
            Schedule moved=Schedule.parse(sample(1).replace("周 周一","周 周日"),term);
            CalendarStore.Plan shifted=database.inspect(moved,select(moved,20,r->true));
            check(shifted.missing==17 && shifted.added==17,"shifted day detected");
            check(shifted.firstMissing!=null&&shifted.firstMissing.start==all.get(0).start
                &&shifted.details().contains("2028-08-28  08:00  日历回归测试课1"),"earliest old lesson for review");
            check(partialPlan.firstMissing==null&&partialPlan.missingDetails().isEmpty(),"no spurious review");
            check(database.owned(term).equals(ids),"no change before confirmation");
            Schedule room=Schedule.parse(sample(1).replace("教学楼1400","教学楼8101"),term);
            List<Schedule.Event> edit=select(room,10,r->r.lesson.week==1);
            CalendarStore.Plan editPlan=database.inspect(room,edit);
            check(editPlan.example.contains("8101")&&editPlan.changed==1&&editPlan.missing==0,"changed room");
            Agenda.Item before=database.agenda().on(term).stream().filter(e->e.place.endsWith("1400")).findFirst().get();
            database.write(term,edit,editPlan);
            check(database.inspect(s,all).changed==1&&database.inspect(s,all).same==220,"single change");
            check(ids.equals(database.owned(term)),"same IDs");
            try{database.write(term,partial,partialPlan);throw new AssertionError("stale confirmation accepted");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("变化"),"stale preview refused");}
            try{database.removeOne(before);throw new AssertionError("stale single removal");}
            catch(IllegalStateException expected){check(expected.getMessage().contains("变化"),"stale removal refused");}
            Agenda.Item after=database.agenda().on(term).stream().filter(e->e.id==before.id).findFirst().get();
            check(after.place.endsWith("8101"),"actual new room");
            database.removeOne(after);
            check(database.owned(term).size()==220&&!database.owned(term).containsValue(after.id),"remove one only");
            try{database.remove(term,ids);throw new AssertionError("stale batch removal");}
            catch(IllegalStateException expected){check(database.owned(term).size()==220,"canceled stale removal");}
            CalendarStore.Plan restore=database.inspect(s,all);
            check(restore.added==1&&restore.same==220,"restore missing only");
            database.write(term,all,restore);
            check(database.inspect(s,all).same==221,"round trip");
            List<Agenda.Item> original=new ArrayList<>();
            for(Agenda.Item item:database.agenda().all)if(term.equals(item.term))original.add(item);
            long cutoff=original.get(2).start;
            int changed=database.updateAlerts(term,database.alertChanges(term,10,cutoff),10,cutoff);
            int futureCount=(int)original.stream().filter(item->item.start>cutoff).count();
            check(changed==futureCount && changed>0,"only future alerts");
            check(database.alertChanges(term,20,cutoff).size()==futureCount,"future alerts changed");
            check(database.updateAlerts(term,database.alertChanges(term,10,cutoff),10,cutoff)==0,"unchanged alerts");
            check(database.updateAlerts(term,database.alertChanges(term,-1,cutoff),-1,cutoff)==futureCount,"turn off future alerts");
            check(database.alertChanges(term,20,0).size()==futureCount,"past preserved");
            check(database.updateAlerts(term,database.alertChanges(term,20,cutoff),20,cutoff)==futureCount,"restore alerts");
            check(database.inspect(s,all).same==221,"only reminders touched");
            status("retained other entries, stale previews rejected, future alerts round trip");
            result=Activity.RESULT_OK;
        }catch(Throwable t){report.putString("error",android.util.Log.getStackTraceString(t));}
        finally{
            if(authorized)try{
                Map<String,Long> owned=database.owned(term);
                for(String key:owned.keySet())if(!key.startsWith(CalendarStore.PREFIX+term+"/927805"))
                    throw new IllegalStateException("unexpected non-test record");
                if(!owned.isEmpty())database.remove(term,owned);
                check(database.owned(term).isEmpty(),"cleanup");
            }catch(Throwable t){result=Activity.RESULT_CANCELED;report.putString("cleanup",t.toString());}
        }
        if(result==Activity.RESULT_OK)report.putString("status","PASS "+checks+" checks, 221 events and cleanup");
        finish(result,report);
    }
}
