package ahnu.timetable;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Reminders;
import java.util.*;
import java.time.LocalDate;

/** Access only our local calendar. No writes to an existing user account. */
final class CalendarStore {
    final ContentResolver resolver;
    final String owner, app, calendarKey;
    // The two release packages share the original local calendar namespace.
    // Debug builds are deliberately isolated. New event markers use the actual package.
    private static final String ORIGINAL="io.github.blizzard311.kexu";
    static final String LOCAL=CalendarContract.ACCOUNT_TYPE_LOCAL;
    static final String TZ="Asia/Shanghai";
    static final String LABEL="课序 · 安师大";
    static final String PREFIX="kexu://lesson/";
    static final String FILTER=Events.CALENDAR_ID+"=? AND "+Events.CUSTOM_APP_PACKAGE+" IN (?,?) AND "+
            Events.CUSTOM_APP_URI+"=? AND "+Events._ID+"=? AND "+Events.DELETED+"=0";
    CalendarStore(Context context) {
        app=context.getPackageName();
        calendarKey=app.equals(ORIGINAL+".mobile")?ORIGINAL:app;
        owner=calendarKey+".local"; resolver=context.getContentResolver();
    }
    private long calendar(boolean create) {
        try(Cursor c=resolver.query(Calendars.CONTENT_URI,new String[]{Calendars._ID},
                Calendars.ACCOUNT_NAME+"=? AND "+Calendars.ACCOUNT_TYPE+"=? AND "+Calendars.NAME+"=?",
                new String[]{owner,LOCAL,calendarKey},null)) {
            if(c==null)throw new IllegalStateException("本机日历尚未就绪，请稍后重试或导出 ICS");
            if(c.getCount()>1)throw new IllegalStateException("出现多个课序日历，请先检查系统日历");
            if(c.moveToFirst())return c.getLong(0);
        }
        if(!create)return -1;
        Uri u=Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER,"true")
                .appendQueryParameter(Calendars.ACCOUNT_NAME,owner)
                .appendQueryParameter(Calendars.ACCOUNT_TYPE,LOCAL).build();
        ContentValues v=new ContentValues();
        v.put(Calendars.ACCOUNT_NAME,owner); v.put(Calendars.ACCOUNT_TYPE,LOCAL);
        v.put(Calendars.NAME,calendarKey); v.put(Calendars.CALENDAR_DISPLAY_NAME,LABEL);
        v.put(Calendars.CALENDAR_COLOR,0xff1a51ad);
        v.put(Calendars.CALENDAR_ACCESS_LEVEL,Calendars.CAL_ACCESS_OWNER);
        v.put(Calendars.OWNER_ACCOUNT,owner); v.put(Calendars.SYNC_EVENTS,1);
        v.put(Calendars.VISIBLE,1); v.put(Calendars.CALENDAR_TIME_ZONE,TZ);
        v.put(Calendars.ALLOWED_REMINDERS,"1");v.put(Calendars.MAX_REMINDERS,5);
        v.put(Calendars.ALLOWED_AVAILABILITY,"0,1");v.put(Calendars.ALLOWED_ATTENDEE_TYPES,"0");
        Uri saved=resolver.insert(u,v);
        if(saved==null)throw new IllegalStateException("无法创建本地日历，可改用导出 ICS");
        return ContentUris.parseId(saved);
    }
    static final class Entry {
        long id, start,end; String title,place,description;
        int minutes=-1,alarms;
        boolean unchanged(Entry other){
            return other!=null && id==other.id && start==other.start && end==other.end &&
                Objects.equals(title,other.title) && Objects.equals(place,other.place) &&
                Objects.equals(description,other.description) && minutes==other.minutes && alarms==other.alarms;
        }
        boolean sameDetails(Schedule.Event e){
            return start==e.start && end==e.end && e.title.equals(title) && e.location.equals(place)
                    && e.description.equals(description);
        }
        boolean matches(Schedule.Event e){
            return sameDetails(e) && minutes==e.reminder && alarms==(e.reminder<0?0:1);
        }
    }
    /** A projection of this app's marked local events only. Never query other calendars for the week view. */
    Agenda agenda(){
        long cal=calendar(false);
        if(cal<0)return Agenda.EMPTY;
        String selection=Events.CALENDAR_ID+"=? AND "+Events.CUSTOM_APP_PACKAGE+" IN (?,?) AND "
                +Events.CUSTOM_APP_URI+" LIKE ? AND "+Events.DELETED+"=0";
        ArrayList<Agenda.Item> items=new ArrayList<>();
        try(Cursor c=resolver.query(Events.CONTENT_URI,new String[]{Events.TITLE,Events.EVENT_LOCATION,
                Events.DTSTART,Events.DTEND,Events.CUSTOM_APP_URI,Events.DESCRIPTION,Events._ID},selection,
                new String[]{Long.toString(cal),app,calendarKey,PREFIX+"%"},null)){
            if(c==null)throw new IllegalStateException("无法读取课序日历");
            while(c.moveToNext()){
                String tag=c.getString(4);
                if(tag==null || !tag.startsWith(PREFIX) ||
                   !tag.substring(PREFIX.length()).matches("[0-9]{4}-[0-9]{2}-[0-9]{2}/[0-9]{8}/[0-9]{4}-[0-9]{2}-[0-9]{2}/[0-9]{1,2}"))continue;
                try{
                    LocalDate term=LocalDate.parse(tag.substring(PREFIX.length(),PREFIX.length()+10));
                    if(term.getDayOfWeek()!=java.time.DayOfWeek.MONDAY)continue;
                    items.add(new Agenda.Item(c.getLong(6),c.getLong(2),c.getLong(3),
                            c.getString(0),c.getString(1),c.getString(5),term));
                }catch(java.time.DateTimeException ignored){}
            }
        }
        return new Agenda(items);
    }
    /** Explicit export of one manual item. Kept separate from lesson synchronization. */
    void writeManual(Agenda.Item item,String type,String key){
        if(!key.startsWith("manual:")||item.end<=item.start)throw new IllegalArgumentException("无效的手动日程");
        long cal=calendar(true);
        String tag="kexu://manual/"+Uri.encode(key);
        String selector=Events.CALENDAR_ID+"=? AND "+Events.CUSTOM_APP_PACKAGE+"=? AND "
            +Events.CUSTOM_APP_URI+"=? AND "+Events.DELETED+"=0";
        String[] selection={Long.toString(cal),app,tag};
        long existing=-1;
        try(Cursor c=resolver.query(Events.CONTENT_URI,new String[]{Events._ID},selector,selection,null)){
            if(c==null)throw new IllegalStateException("无法读取手机日历");
            if(c.moveToFirst()){
                existing=c.getLong(0);
                if(c.moveToNext())throw new IllegalStateException("手机日历已有重复日程，请先核对");
            }
        }
        ContentValues v=new ContentValues();
        v.put(Events.CALENDAR_ID,cal);v.put(Events.CUSTOM_APP_PACKAGE,app);v.put(Events.CUSTOM_APP_URI,tag);
        v.put(Events.TITLE,type+" · "+item.title);v.put(Events.EVENT_LOCATION,item.place);
        v.put(Events.DESCRIPTION,item.description);
        v.put(Events.DTSTART,item.start);v.put(Events.DTEND,item.end);v.put(Events.EVENT_TIMEZONE,TZ);
        if(existing<0){
            v.put(Events.HAS_ALARM,0); // The app's own reminder is independent.
            if(resolver.insert(Events.CONTENT_URI,v)==null)throw new IllegalStateException("手机日历未接受此日程");
        }else if(resolver.update(Events.CONTENT_URI,v,selector+" AND "+Events._ID+"=?",
            new String[]{selection[0],selection[1],selection[2],Long.toString(existing)})!=1){
            throw new IllegalStateException("手机日历已变化，请重新添加");
        }
    }
    Entry upcoming(long now){
        Agenda.Item first=agenda().next(now);
        if(first==null)return null;
        Entry next=new Entry();
        next.id=first.id;next.title=first.title;next.place=first.place;next.start=first.start;next.end=first.end;
        return next;
    }
    private Map<String,Entry> read(long cal,LocalDate monday,boolean includeReminders){
        Map<String,Entry> all=new HashMap<>();
        if(cal<0)return all;
        String base=PREFIX+monday+"/";
        Map<Long,Entry> alerted=new HashMap<>();
        String[] fields={Events._ID,Events.CUSTOM_APP_URI,Events.DTSTART,Events.DTEND,
                Events.TITLE,Events.EVENT_LOCATION,Events.DESCRIPTION,Events.HAS_ALARM};
        try(Cursor c=resolver.query(Events.CONTENT_URI,fields,Events.CALENDAR_ID+"=? AND "+Events.DELETED+
                "=0 AND "+Events.CUSTOM_APP_PACKAGE+" IN (?,?) AND "+Events.CUSTOM_APP_URI+" LIKE ?",new String[]{String.valueOf(cal),app,calendarKey,base+"%"},null)){
            if(c==null)throw new IllegalStateException("未能读取课序日历");
            while(c.moveToNext()){
                String tag=c.getString(1);
                if(tag==null || !tag.startsWith(base) || !tag.substring(base.length()).matches("[0-9]{8}/[0-9]{4}-[0-9]{2}-[0-9]{2}/[0-9]{1,2}"))continue;
                Entry row=new Entry(); row.id=c.getLong(0); row.start=c.getLong(2); row.end=c.getLong(3);
                row.title=c.getString(4); row.place=c.getString(5); row.description=c.getString(6);
                if(all.put(tag,row)!=null) throw new IllegalStateException("课序日历中有重复标记，请先在系统日历检查");
                if(includeReminders && c.getInt(7)!=0)alerted.put(row.id,row);
            }
        }
        // Query only our own event IDs. A large term needs a few round trips, not one per lesson.
        List<Long> ids=new ArrayList<>(alerted.keySet());
        for(int begin=0;begin<ids.size();begin+=200){
            int count=Math.min(200,ids.size()-begin);
            String marks=String.join(",",Collections.nCopies(count,"?"));
            String[] args=new String[count+1];
            for(int i=0;i<count;i++)args[i]=ids.get(begin+i).toString();
            args[count]=Integer.toString(Reminders.METHOD_ALERT);
            try(Cursor alarms=resolver.query(Reminders.CONTENT_URI,new String[]{Reminders.EVENT_ID,Reminders.MINUTES},
                    Reminders.EVENT_ID+" IN ("+marks+") AND "+Reminders.METHOD+"=?",args,null)){
                if(alarms==null)throw new IllegalStateException("未能读取课程提醒，请稍后重试");
                while(alarms.moveToNext()){
                    Entry row=alerted.get(alarms.getLong(0));
                    if(row!=null){row.minutes=alarms.getInt(1);row.alarms++;}
                }
            }
        }
        return all;
    }
    static final class Plan {
        final Map<String,Entry> before;
        int added,changed,same,missing;
        long firstChange;
        Entry firstMissing;
        String example="";
        Plan(Map<String,Entry> old,List<Schedule.Event> events,Schedule schedule,long now){
            before=old;
            Set<String> codes=new HashSet<>();
            for(Schedule.Event e:events){
                codes.add(e.id.split("/")[1]);
                Entry prior=old.get(PREFIX+e.id);
                if(prior==null)added++;
                else if(prior.sameDetails(e)){same++;continue;}
                else {
                    changed++;
                    if(example.isEmpty()){
                        String change;
                        if(!e.location.equals(prior.place))change="地点改为 "+e.location;
                        else if(e.start!=prior.start||e.end!=prior.end)change="时间改为 "+Agenda.clock(e.start)+"–"+Agenda.clock(e.end);
                        else if(!e.title.equals(prior.title))change="课程名称已更新";
                        else if(!e.description.equals(prior.description))change="课程信息已更新";
                        else change=e.reminder<0?"取消课前提醒":"改为提前 "+e.reminder+" 分钟提醒";
                        example=Agenda.day(e.start)+"  "+e.title+"·"+change;
                    }
                }
                if(firstChange==0)firstChange=e.start;
            }
            // Compare against all parsed occurrences, including the ones explicitly unselected.
            // Absence is a review hint only. Never infer a cancellation from partial page data.
            if(schedule==null)return;
            Set<String> known=new HashSet<>();
            for(Schedule.Row row:schedule.rows)known.add(PREFIX+row.id);
            for(Map.Entry<String,Entry> record:old.entrySet()){
                String tag=record.getKey();
                Entry item=record.getValue();
                if(item.end>now && !known.contains(tag) && codes.contains(tag.substring(PREFIX.length()).split("/")[1])){
                    missing++;
                    if(firstMissing==null || item.start<firstMissing.start ||
                        (item.start==firstMissing.start && item.id<firstMissing.id))firstMissing=item;
                }
            }
        }
        String counts(){return "新增 "+added+" 次，更新 "+changed+" 次，未变 "+same+" 次";}
        String details(){
            return counts()+(example.isEmpty()?"":"\n\n"+example)+(firstMissing==null?"":"\n\n"+missingDetails());
        }
        String missingDetails(){
            if(firstMissing==null)return "";
            return "本次课表中找不到 "+missing+" 次未结束的旧课，已保留。\n"+
                (missing==1?"":"最早一次  ")+Agenda.day(firstMissing.start)+"  "+Agenda.clock(firstMissing.start)+
                "  "+(firstMissing.title==null?"未命名课程":firstMissing.title)+"\n如已调课，请核对后单独移除。";
        }
        void validate(Map<String,Entry> actual,List<Schedule.Event> events){
            for(Schedule.Event event:events){
                String key=PREFIX+event.id;
                Entry was=before.get(key),is=actual.get(key);
                if(was==null?is!=null:!was.unchanged(is))
                    throw new IllegalStateException("核对期间日历已变化，请重新确认本次更新");
            }
        }
    }
    /** Different first-Monday keys must not silently create a second copy of the same lesson. */
    private void checkOtherTermDuplicates(long cal,List<Schedule.Event> events){
        if(cal<0||events.isEmpty())return;
        CalendarCollisionIndex index=new CalendarCollisionIndex(events);
        if(index.empty())return;
        String selection=Events.CALENDAR_ID+"=? AND "+Events.DELETED+"=0 AND "+Events.CUSTOM_APP_PACKAGE+
            " IN (?,?) AND "+Events.CUSTOM_APP_URI+" LIKE ? AND "+Events.DTSTART+">=? AND "+Events.DTSTART+"<?";
        try(Cursor old=resolver.query(Events.CONTENT_URI,new String[]{Events.CUSTOM_APP_URI,Events.DTSTART},
                selection,new String[]{Long.toString(cal),app,calendarKey,PREFIX+"%",
                    Long.toString(index.start()),Long.toString(index.end())},null)){
            if(old==null)throw new IllegalStateException("未能核对旧课次，请稍后再试");
            while(old.moveToNext()){
                String tag=old.getString(0);
                if(tag==null||!tag.startsWith(PREFIX))continue;
                Schedule.Event duplicate=index.duplicate(tag.substring(PREFIX.length()),old.getLong(1));
                if(duplicate!=null)throw new IllegalStateException("没有写入日历。旧首周下已有「"+duplicate.title+"」"+
                    Agenda.day(duplicate.start)+" "+Agenda.clock(duplicate.start)+" 的课次。请去「已写入的课次」核对旧记录，或取消勾选这次课后再同步。");
            }
        }
    }
    Plan inspect(Schedule schedule,List<Schedule.Event> events){
        long cal=calendar(false);
        checkOtherTermDuplicates(cal,events);
        return new Plan(read(cal,schedule.monday,true),events,schedule,System.currentTimeMillis());
    }
    private void commit(ArrayList<ContentProviderOperation> batch)throws Exception{
        if(batch.isEmpty())return;
        resolver.applyBatch(CalendarContract.AUTHORITY,batch);batch.clear();
    }
    private String[] args(long cal,String tag,long id) {
        return new String[]{String.valueOf(cal),app,calendarKey,tag,String.valueOf(id)};
    }
    String write(LocalDate monday,List<Schedule.Event> events)throws Exception{
        return write(monday,events,null);
    }
    String write(LocalDate monday,List<Schedule.Event> events,Plan expected)throws Exception{
        if(events.isEmpty())throw new IllegalArgumentException("请选择课次");
        long cal=calendar(true);
        checkOtherTermDuplicates(cal,events);
        Map<String,Entry> all=read(cal,monday,true);
        if(expected!=null)expected.validate(all,events);
        ArrayList<ContentProviderOperation> ops=new ArrayList<>();
        int added=0,changed=0,same=0;
        for(Schedule.Event e:events){
            String tag=PREFIX+e.id;
            Entry old=all.get(tag);
            if(old!=null && old.sameDetails(e)){same++;continue;}
            ContentValues v=new ContentValues();
            v.put(Events.CALENDAR_ID,cal); v.put(Events.CUSTOM_APP_PACKAGE,app);v.put(Events.CUSTOM_APP_URI,tag);
            v.put(Events.TITLE,e.title); v.put(Events.EVENT_LOCATION,e.location);
            v.put(Events.DESCRIPTION,e.description); v.put(Events.DTSTART,e.start); v.put(Events.DTEND,e.end);
            v.put(Events.EVENT_TIMEZONE,TZ);
            int idx=ops.size();
            if(old==null){
                v.put(Events.HAS_ALARM,e.reminder<0?0:1);
                ops.add(ContentProviderOperation.newInsert(Events.CONTENT_URI).withValues(v).build());added++;
            }else{
                ops.add(ContentProviderOperation.newUpdate(Events.CONTENT_URI).withSelection(FILTER,args(cal,tag,old.id))
                        .withValues(v).withExpectedCount(1).build());
                changed++;
            }
            if(e.reminder>=0 && old==null){
                ContentProviderOperation.Builder op=ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                        .withValue(Reminders.METHOD,Reminders.METHOD_ALERT).withValue(Reminders.MINUTES,e.reminder);
                op.withValueBackReference(Reminders.EVENT_ID,idx);
                ops.add(op.build());
            }
            if(ops.size()>=100)commit(ops);
        }
        commit(ops);
        Map<String,Entry> check=read(cal,monday,true);
        for(Schedule.Event e:events){
            Entry entry=check.get(PREFIX+e.id);
            if(entry==null || (all.containsKey(PREFIX+e.id)?!entry.sameDetails(e):!entry.matches(e)))
                throw new IllegalStateException("写入后未能核对全部日程，请先检查系统日历，避免再次添加");
        }
        return "新增 "+added+" 次，更新 "+changed+" 次，未变 "+same+" 次";
    }
    // Scope this operation to the explicitly confirmed, not-yet-started items.
    // Skip entries with more than one custom alert and preserve every other event field.
    int updateAlerts(LocalDate term, List<Agenda.Item> expected, int minutes, long now)throws Exception{
        if(!Arrays.asList(-1,5,10,15,20,30,60).contains(minutes))throw new IllegalArgumentException("提醒时间无效");
        long cal=calendar(false);
        Map<String,Entry> entries=read(cal,term,true);
        Map<Long,Agenda.Item> wanted=new HashMap<>();
        for(Agenda.Item item:expected)if(item.start>now && term.equals(item.term))wanted.put(item.id,item);
        Map<String,Entry> change=new LinkedHashMap<>();
        for(Map.Entry<String,Entry> row:entries.entrySet()){
            Entry e=row.getValue();
            Agenda.Item target=wanted.remove(e.id);
            if(target==null)continue;
            if(!new Agenda.Item(e.id,e.start,e.end,e.title,e.place,e.description,term).equals(target))
                throw new IllegalStateException("课次已变化，请返回首页后重试");
            if(e.alarms>1)continue;
            if(e.minutes!=minutes || (minutes<0&&e.alarms>0))change.put(row.getKey(),e);
        }
        if(!wanted.isEmpty())throw new IllegalStateException("日历已变化，请重新确认");
        ArrayList<ContentProviderOperation> ops=new ArrayList<>();
        for(Map.Entry<String,Entry> row:change.entrySet()){
            Entry e=row.getValue();
            ops.add(ContentProviderOperation.newUpdate(Events.CONTENT_URI)
                    .withSelection(FILTER,args(cal,row.getKey(),e.id))
                    .withValue(Events.HAS_ALARM,minutes<0?0:1).withExpectedCount(1).build());
            if(e.alarms>0)ops.add(ContentProviderOperation.newDelete(Reminders.CONTENT_URI)
                    .withSelection(Reminders.EVENT_ID+"=? AND "+Reminders.METHOD+"=?",
                        new String[]{Long.toString(e.id),Integer.toString(Reminders.METHOD_ALERT)}).withExpectedCount(1).build());
            if(minutes>=0)ops.add(ContentProviderOperation.newInsert(Reminders.CONTENT_URI)
                    .withValue(Reminders.EVENT_ID,e.id).withValue(Reminders.METHOD,Reminders.METHOD_ALERT)
                    .withValue(Reminders.MINUTES,minutes).build());
            if(ops.size()>=100)commit(ops);
        }
        commit(ops);
        if(!change.isEmpty()){
            Map<String,Entry> actual=read(cal,term,true);
            for(String key:change.keySet()){
                Entry e=actual.get(key);
                if(e==null || e.minutes!=minutes || e.alarms!=(minutes<0?0:1))
                    throw new IllegalStateException("部分提醒未能核对，请检查系统日历");
            }
        }
        return change.size();
    }
    void removeOne(Agenda.Item selected)throws Exception{
        long cal=calendar(false);
        Map<String,Entry> entries=read(cal,selected.term,false);
        for(Map.Entry<String,Entry> match:entries.entrySet()){
            Entry e=match.getValue();
            if(e.id!=selected.id)continue;
            Agenda.Item actual=new Agenda.Item(e.id,e.start,e.end,e.title,e.place,e.description,selected.term);
            if(!actual.equals(selected))break;
            ArrayList<ContentProviderOperation> batch=new ArrayList<>();
            batch.add(ContentProviderOperation.newDelete(Events.CONTENT_URI)
                    .withSelection(FILTER,args(cal,match.getKey(),e.id)).withExpectedCount(1).build());
            commit(batch);
            if(!owned(selected.term).containsValue(e.id))return;
            break;
        }
        throw new IllegalStateException("该课次已发生变化，请返回首页重新核对");
    }
    Map<String,Long> owned(LocalDate monday){
        Map<String,Long> result=new HashMap<>();
        for(Map.Entry<String,Entry> e:read(calendar(false),monday,false).entrySet())result.put(e.getKey(),e.getValue().id);
        return result;
    }
    void remove(LocalDate monday,Map<String,Long> expected)throws Exception{
        long cal=calendar(false);
        if(cal<0 || !expected.equals(owned(monday)))throw new IllegalStateException("日历内容已变化，请重新确认");
        ArrayList<ContentProviderOperation> ops=new ArrayList<>();
        for(Map.Entry<String,Long> e:expected.entrySet()){
            ops.add(ContentProviderOperation.newDelete(Events.CONTENT_URI)
                 .withSelection(FILTER,args(cal,e.getKey(),e.getValue())).withExpectedCount(1).build());
            if(ops.size()>=100)commit(ops);
        }
        commit(ops);
        if(!owned(monday).isEmpty())throw new IllegalStateException("仍有日程未移除，请检查课序日历");
    }
}
