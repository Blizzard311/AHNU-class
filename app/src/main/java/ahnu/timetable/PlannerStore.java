package ahnu.timetable;

import android.content.*;
import org.json.*;
import java.time.*;
import java.util.*;

final class PlannerStore {
    private static SharedPreferences file(Context c){return c.getSharedPreferences("local_planner",Context.MODE_PRIVATE);}
    static Planner.Settings settings(Context c){
        SharedPreferences f=file(c);
        Planner.Settings o=new Planner.Settings();
        o.before=f.getInt("before",-1);
        o.morning=f.getString("morning","off");
        o.afternoon=f.getString("afternoon","off");
        for(Map.Entry<String,?> pair:f.getAll().entrySet())if(pair.getKey().startsWith("edit:")){
            try{
                JSONObject v=new JSONObject((String)pair.getValue());
                String id=pair.getKey().substring(5);
                o.edits.put(id,new Planner.Edit(id,v.getString("kind"),v.getString("name"),v.optString("place"),
                    v.optString("note"),v.getLong("start"),v.getLong("end"),v.getInt("minutes")));
            }catch(JSONException|ClassCastException ignored){}
        }
        return o;
    }
    static void save(Context c,Planner.Edit e){
        String v=MainActivity.json("kind",e.type,"name",e.title,"place",e.room,"note",e.note,"start",e.start,"end",e.end,"minutes",e.minutes).toString();
        file(c).edit().putString("edit:"+e.id,v).apply();Alerts.refresh(c);
    }
    static void remove(Context c,String key){file(c).edit().remove("edit:"+key).apply();Alerts.refresh(c);}
    static void rebase(Context c,Schedule before,Schedule after){
        SharedPreferences f=file(c);
        Map<String,?> snapshot=f.getAll();
        SharedPreferences.Editor move=f.edit();
        for(Map.Entry<String,String> key:Planner.rebasedKeys(before,after).entrySet()){
            String old="edit:"+key.getKey();
            Object value=snapshot.get(old);
            if(value instanceof String)move.remove(old).putString("edit:"+key.getValue(),(String)value);
        }
        // Saving the rebased timetable refreshes alarms after both snapshots are ready.
        move.apply();
    }
    static void clearBound(Context c){
        SharedPreferences.Editor out=file(c).edit();
        for(String k:file(c).getAll().keySet())if(k.startsWith("edit:")&&!k.startsWith("edit:manual:"))out.remove(k);
        out.apply();Alerts.refresh(c);
    }
    static void before(Context c,int minutes){file(c).edit().putInt("before",minutes).apply();Alerts.refresh(c);}
    static boolean systemClock(Context c){return file(c).getBoolean("systemClock",false);}
    static boolean hasExplicitClockChoice(Context c){return file(c).contains("systemClock");}
    static boolean hasClockChoice(Context c){
        SharedPreferences f=file(c);
        // Preserve automatic wake-ups already enabled before the clock picker existed.
        return f.contains("systemClock")||!"off".equals(f.getString("morning","off"))
            ||!"off".equals(f.getString("afternoon","off"));
    }
    static void systemClock(Context c,boolean useSystem){
        file(c).edit().putBoolean("systemClock",useSystem).apply();
        if(useSystem)c.stopService(new Intent(c,WakeService.class));
        Alerts.refresh(c);
    }
    // The Clock app has no portable save result. Remember only that a request
    // for this instant was launched, never that an alarm was created or enabled.
    static boolean clockRequestWasSent(Context c,long at){
        return file(c).getStringSet("clockRequests",Collections.emptySet()).contains(Long.toString(at));
    }
    static void clockRequestSent(Context c,long at,long now){
        Set<String> recent=new HashSet<>(file(c).getStringSet("clockRequests",Collections.emptySet()));
        recent.removeIf(value->{
            try{return Long.parseLong(value)<=now;}catch(NumberFormatException invalid){return true;}
        });
        recent.add(Long.toString(at));
        file(c).edit().putStringSet("clockRequests",recent).apply();
    }
    static void wake(Context c,boolean morning,String value){
        file(c).edit().putString(morning?"morning":"afternoon",value).apply();Alerts.refresh(c);
    }
    static Planner make(Schedule s,BellSchedule bells,JSONObject clocks,Planner.Settings options){
        Map<String,CourseCalendar.TimeRange> ranges=new HashMap<>();
        for(Iterator<String> it=clocks.keys();it.hasNext();){
            String key=it.next();JSONArray t=clocks.optJSONArray(key);
            if(t!=null)try{ranges.put(key,new CourseCalendar.TimeRange(t.optString(0),t.optString(1)));}catch(RuntimeException ignored){}
        }
        return new Planner(s,bells,ranges,options);
    }
    static Planner read(Context c){
        Schedule s=null;
        String copy=c.getSharedPreferences("local_course",Context.MODE_PRIVATE).getString("copy",null);
        if(copy!=null)try{s=LocalTimetable.decode(copy,null);}catch(java.io.IOException ignored){}
        BellSchedule bells=BellSchedule.suggested(s==null?LocalDate.now(Schedule.CHINA):s.monday);
        JSONObject clocks=null;
        try{
            JSONObject opts=new JSONObject(c.getSharedPreferences("options",Context.MODE_PRIVATE).getString("options","{}"));
            clocks=opts.optJSONObject("overrides");
            JSONObject y=opts.optJSONObject("years");
            if(y!=null)y=y.optJSONObject(Integer.toString(bells.year));
            if(y!=null)bells=new BellSchedule(LocalDate.parse(y.getString("winter")),LocalDate.parse(y.getString("summer")));
        }catch(JSONException|RuntimeException ignored){}
        return make(s,bells,clocks==null?new JSONObject():clocks,settings(c));
    }
}
