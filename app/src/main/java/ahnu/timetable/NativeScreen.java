package ahnu.timetable;

import android.app.*;
import android.content.DialogInterface;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.*;
import org.json.*;
import static ahnu.timetable.MainActivity.json;

/** All interaction with calendar data stays in Android views, independent of the web renderer. */
final class NativeScreen {
    final MainActivity a;
    final LinearLayout panel;
    private ScrollView scroll;
    private LinearLayout body;
    private Schedule archived;
    private boolean restoring,usingLocal;
    private Agenda device=Agenda.EMPTY;
    private boolean future=true;
    private final Set<String> previewed=new HashSet<>();
    boolean dark;
    int bg,ink,card,muted,accent,soft,red,line;
    static final int PRIMARY=0xff345caa,WHITE=0xffffffff;
    private int stage=0,minutes=20,limit=24;
    private LocalDate monday=LocalDate.of(2026,8,31);
    private JSONObject clocks=new JSONObject(),years=new JSONObject();
    private BellSchedule bells=BellSchedule.suggested(monday);
    private boolean checked;
    private final Set<String> enabled=new HashSet<>(), skipped=new HashSet<>();
    Schedule data;

    private boolean busy,choosing,adjusting,showFinished;
    Agenda book=Agenda.EMPTY;
    private LocalDate viewing,ruleDate;
    private long shownAt;
    long nextRefresh;
    private boolean calendarError;
    private static final class Page {
        final int index,y;
        final LocalDate day;
        Page(int index,int y,LocalDate day){this.index=index;this.y=y;this.day=day;}
    }
    private final Deque<Page> history=new ArrayDeque<>();
    private LocalDate displayed;
    private final ImportDate importDate=new ImportDate();
    private int subtext,divider,clay,apricot,sage,leaf;
    private int mainButton(){return dark?0xff3e62aa:PRIMARY;}
    void agenda(Agenda snapshot,boolean error){
        boolean changed=!device.all.equals(snapshot.all)||calendarError!=error;
        calendarError=error;device=snapshot;
        updateBook();
        if(book.all.isEmpty()&&stage!=6)viewing=null;
        if(changed&&(stage==0||stage==6))redraw();
        else advanceClock();
    }
    void advanceClock(){
        long now=System.currentTimeMillis();
        if(now<shownAt||now>=nextRefresh)redraw();
    }
    private void trackTime(){
        shownAt=System.currentTimeMillis();
        displayed=Agenda.day(shownAt);
        if(stage==0||stage==6){
            nextRefresh=book.nextChange(shownAt);
            return;
        }
        nextRefresh=displayed.plusDays(1).atStartOfDay(Schedule.CHINA).toInstant().toEpochMilli();
        if(stage==1||stage==4||stage==5){
            for(Agenda.Item item:book.all)if(item.end>shownAt)nextRefresh=Math.min(nextRefresh,item.end);
        }
        if(stage==4||stage==5){
            Planner.Signal notice=Planner.next(plan.notifications,shownAt);
            if(notice!=null)nextRefresh=Math.min(nextRefresh,notice.at);
            Planner.Signal wake=Planner.next(plan.wakes,shownAt);
            if(wake!=null)nextRefresh=Math.min(nextRefresh,wake.at);
        }
    }
    NativeScreen(MainActivity a,FrameLayout root){
        this.a=a;
        panel=new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);root.addView(panel);
        theme();
    }
    static JSONArray pair(String a,String b){return new JSONArray().put(a).put(b);}
    void theme(){
        dark=(a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        bg=dark?0xff19191e:0xfff8f5f0;ink=dark?0xfffff6ec:0xff253144;
        card=dark?0xff26262d:WHITE;muted=dark?0xffc3bdb5:0xff686775;
        accent=dark?0xffaecbff:0xff345caa;soft=dark?0xff303e59:0xffeaf0fc;
        line=dark?0xff403c40:0xffeee8df;red=dark?0xffffb2ab:0xffaf4135;
        subtext=dark?0xffb2a89f:0xff807c79;divider=dark?0xff5a5555:0xffcdc7c1;
        clay=dark?0xffffbc96:0xffa44823;apricot=dark?0xff4e332b:0xffffeadb;
        sage=dark?0xffa5d7c3:0xff23644f;leaf=dark?0xff244239:0xffe1f2e9;
        panel.setBackgroundColor(bg);
    }
    void start(String opts){
        try{
            JSONObject saved=new JSONObject(opts);
            monday=LocalDate.parse(saved.optString("monday",monday.toString()));
            minutes=saved.optInt("reminder",20);
            if(saved.optJSONObject("overrides")!=null)clocks=saved.optJSONObject("overrides");
            if(saved.optJSONObject("years")!=null)years=saved.optJSONObject("years");
        }catch(Exception ignored){}
        loadRules();draw();
    }
    void restoring(){restoring=true;busy=true;draw();}
    private void dateNotes(Schedule s,boolean guessed,boolean check){
        if(guessed)s.warnings.add(0,"网页未显示首周，请在「时间与提醒」核对 "+s.monday+"。");
        if(check)s.warnings.add(0,"学期和起始日期不一致，请在「时间与提醒」核对 "+s.monday+"。");
    }
    void restore(Schedule s,android.content.SharedPreferences file){
        restoring=false;busy=false;
        if(s!=null){
            dateNotes(s,file.getBoolean("guessed",false),file.getBoolean("reviewDate",false));
            boolean pending=file.getBoolean("pending",true);
            monday=s.monday;loadRules();if(pending)data=s;else archived=s;
            future=file.getBoolean("future",true);
            Set<String> codes=file.getStringSet("enabled",Collections.emptySet());
            Set<String> exclusions=ExportSelection.migrate(file.getStringSet("skipped",Collections.emptySet()));
            for(AhnuCourseParser.Course c:s.courses)if(c.selectable()&&codes.contains(c.code))enabled.add(c.code);
            for(Schedule.Row r:s.rows)if(r.course.selectable()&&exclusions.contains(selectionKey(r)))skipped.add(selectionKey(r));
        }
        draw();
    }
    private void remember(){
        if(data!=null||archived!=null)a.remember(null,enabled,skipped,future,data!=null&&archived==null,false,false);
    }
    private void finishReview(){
        archived=data;data=null;remember();importDate.reset();previewed.clear();
        choosing=adjusting=showFinished=false;limit=24;
    }
    private void reopen(){
        if(archived==null)return;
        data=archived;monday=data.monday;loadRules();save();go(1);
    }
    private void loadRules(){
        bells=BellSchedule.suggested(monday);checked=bells.published();
        JSONObject y=years.optJSONObject(String.valueOf(bells.year));
        if(y!=null)try{
            BellSchedule saved=new BellSchedule(LocalDate.parse(y.getString("winter")),LocalDate.parse(y.getString("summer")));
            if(saved.year==bells.year){bells=saved;checked=saved.published()||y.optBoolean("checked");}
        }catch(Exception ignored){}
    }
    private void save(){
        try{
            years.put(String.valueOf(bells.year),json("winter",bells.winter.toString(),"summer",bells.summer.toString(),"checked",checked));
        }catch(JSONException ignored){}
        a.action(json("action","prefs","value",json("monday",monday.toString(),"reminder",minutes,"years",years,"overrides",clocks)));
    }
    // Keep the old preview until its replacement is fully parsed. A change to the
    // first Monday shifts dates, but course, teaching week, weekday and slot remain stable.
    void setMonday(LocalDate date){
        if(busy||date.equals(monday))return;
        if(date.getDayOfWeek()!=DayOfWeek.MONDAY||date.getYear()<2000||date.getYear()>2100){
            say("请选择 2000 至 2100 年间第一教学周的周一");return;
        }
        if(catalog()!=null){
            if(data==null)data=archived;
            busy=true;
            a.action(json("action","parse","monday",date.toString(),"rebase",true));
            return;
        }
        monday=date;loadRules();save();draw();
    }
    private String selectionKey(Schedule.Row r){
        return ExportSelection.key(r);
    }
    void receive(String type,JSONObject o,Schedule current){
        if(busy && type.equals("collected"))return;
        busy=false;
        switch(type){
            case "parsed":{
                Schedule previous=catalog();
                monday=current.monday;loadRules();save();importDate.reset();
                data=current;archived=null;
                if(o.optBoolean("rebase")){
                    a.remember(o.optString("copy"),enabled,skipped,future,true,false,false);
                    if(stage==1)redraw();else go(0);
                    break;
                }
                dateNotes(data,o.optBoolean("guessed"),o.optBoolean("reviewDate"));
                boolean sameTerm=previous!=null&&previous.monday.equals(current.monday);
                ExportSelection.keep(previous,current,enabled,skipped);
                limit=24;
                choosing=false;adjusting=false;showFinished=false;
                if(!sameTerm)future=true;
                a.remember(o.optString("copy"),enabled,skipped,future,true,o.optBoolean("guessed"),o.optBoolean("reviewDate"));
                viewing=null;go(0);say("已保存到 AHNU-class · 共 "+current.courses.size()+" 门课");break;
            }
            case "collected":{
                importDate.observe(o.optString("monday"),o.optBoolean("explicitMonday"),o.optBoolean("reviewDate"));
                if(!o.optString("text").isEmpty()){
                    LocalDate date=importDate.suggested(monday);
                    boolean review=importDate.requiresConfirmation();
                    importDate.reset();
                    int ticket=a.importReadId();
                    if(review){
                        // Require an explicit first Monday before replacing the local term or alarms.
                        DatePickerDialog dialog=new DatePickerDialog(a,null,date.getYear(),date.getMonthValue()-1,date.getDayOfMonth());
                        dialog.setTitle("核对第一教学周的周一");
                        dialog.setMessage("网页首周日期缺失或有冲突。请对照本学期校历选择周一，确认后才读取课表。取消保留原课表和提醒。");
                        dialog.setButton(DialogInterface.BUTTON_NEGATIVE,"取消",(d,w)->a.cancelImportRead(ticket));
                        dialog.setOnCancelListener(d->a.cancelImportRead(ticket));
                        dialog.show();
                        // A mistaken weekday must not force the student to re-read the webpage.
                        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setText("确认周一");
                        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
                            DatePicker picker=dialog.getDatePicker();
                            picker.clearFocus();
                            LocalDate chosen=LocalDate.of(picker.getYear(),picker.getMonth()+1,picker.getDayOfMonth());
                            if(!ImportDate.valid(chosen)){
                                say("请选择 2000 至 2100 年间第一教学周的周一");return;
                            }
                            dialog.dismiss();
                            if(!a.isImportReadCurrent(ticket)){
                                say("教务页面已变化，请重新读取课表");return;
                            }
                            parseCollected(o,chosen,ticket);
                        });
                    }else parseCollected(o,date,ticket);
                }
                break;
            }
            case "unchanged":
                finishReview();viewing=null;go(0);
                if(o.optLong("oldStart")>0)calendarView(Agenda.day(o.optLong("oldStart")));break;
            case "synced":
                String summary=o.optString("message");finishReview();viewing=null;
                go(0);
                if(!a.isFinishing()){
                    long oldStart=o.optLong("oldStart");
                    AlertDialog.Builder result=new AlertDialog.Builder(a).setTitle("日历已更新")
                        .setMessage(summary+"。"+(oldStart>0?"\n\n"+o.optString("oldText"):"\n在系统日历中查看「"+CalendarStore.LABEL+"」。"))
                        .setNegativeButton("完成",null)
                        .setPositiveButton("查看日历",(d,w)->a.action(json("action","calendar","time",o.optLong("time"))));
                    if(oldStart>0)result.setNeutralButton("查看旧课程",(d,w)->calendarView(Agenda.day(oldStart)));
                    result.show();
                }
                break;
            case "info":say(o.optString("message"));break;
            case "error":
                if(!a.isFinishing())new AlertDialog.Builder(a).setTitle("请检查后重试")
                        .setMessage(o.optString("message","操作未完成")).setPositiveButton("知道了",null).show();
                break;
        }
    }
    private void parseCollected(JSONObject o,LocalDate date,int ticket){
        if(!a.isImportReadCurrent(ticket))return;
        busy=true;
        a.action(json("action","parse","text",o.optString("text"),"monday",date.toString(),
            "guessed",false,"reviewDate",false,"student",o.optString("student")));
    }
    private void say(String msg){Toast.makeText(a,msg,Toast.LENGTH_LONG).show();}
    private int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private LinearLayout row(){LinearLayout v=new LinearLayout(a);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private LinearLayout col(){LinearLayout v=new LinearLayout(a);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private void grow(LinearLayout parent,View v){parent.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private TextView text(String label,int size,int color,boolean bold){
        TextView v=new TextView(a);v.setText(label);v.setTextSize(size);v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));
        v.setGravity(Gravity.CENTER_VERTICAL);v.setIncludeFontPadding(false);v.setLineSpacing(dp(2),1);
        return v;
    }
    private int contentWidth(){
        return a.getResources().getDisplayMetrics().widthPixels-body.getPaddingLeft()-body.getPaddingRight();
    }
    // Keep dates, times and labels intact when the system font is enlarged.
    private void labelAndValue(LinearLayout row,TextView label,View value,int available){
        if(value==null){grow(row,label);return;}
        int unbounded=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
        value.measure(unbounded,unbounded);
        if(label.getPaint().measureText(label.getText().toString())+dp(16)+value.getMeasuredWidth()>available){
            LinearLayout lines=col();
            lines.addView(label);space(lines,4);lines.addView(value);grow(row,lines);
        }else{
            grow(row,label);gap(row,10);row.addView(value);
        }
    }
    private TextView fitTitle(TextView t){
        t.setMaxLines(1);t.setHorizontallyScrolling(false);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setAutoSizeTextTypeUniformWithConfiguration(dp(13),Math.max(dp(13)+1,Math.round(t.getTextSize())),1,
            android.util.TypedValue.COMPLEX_UNIT_PX);
        return t;
    }
    TextView button(String label,int size,int color,int fill,Runnable onClick){
        TextView t=text(label,size,color,true);t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12),dp(10),dp(12),dp(10));t.setMinHeight(dp(48));
        t.setBackground(shape(fill,17));tap(t,onClick);return t;
    }
    View iconAction(String name,String description,Runnable action){
        FrameLayout area=new FrameLayout(a);area.setContentDescription(description);
        Glyph mark=new Glyph(a,name,ink);
        area.addView(mark,new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER));
        tap(area,action);return area;
    }
    void resetRead(){importDate.reset();}
    private void tap(View v,Runnable onClick){
        v.setFocusable(true);
        if(v instanceof LinearLayout || v instanceof FrameLayout){
            v.setForeground(new android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(dark?0x25ffffff:0x191a51ad),null,shape(WHITE,15)));
        }
        v.setOnClickListener(b->{
            if(busy){say("正在处理，请稍候");return;}
            b.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            b.setAlpha(.68f);b.animate().alpha(1f).setDuration(135).start();onClick.run();
        });
    }
    private void space(LinearLayout v,int size){v.addView(new View(a),-1,dp(size));}
    private void gap(LinearLayout v,int size){v.addView(new View(a),dp(size),1);}
    private void divide(LinearLayout v){View d=new View(a);d.setBackgroundColor(line);v.addView(d,-1,1);}
    private LinearLayout surface(){
        LinearLayout box=col();box.setBackground(shape(card,21));box.setElevation(dp(1)*.55f);
        box.setOutlineAmbientShadowColor(0x33624425);box.setOutlineSpotShadowColor(0x33624425);
        box.setPadding(dp(15),0,dp(15),0);body.addView(box);return box;
    }
    private void hint(String s){
        TextView v=text(s,12,muted,false);v.setPadding(dp(3),dp(10),dp(3),dp(15));body.addView(v);
    }
    private void warning(String s){
        TextView v=text(s,13,dark?0xffffdb9c:0xff8b4b22,false);
        v.setPadding(dp(14),dp(12),dp(14),dp(12));v.setBackground(shape(dark?0xff49381f:0xfffff1d5,15));
        body.addView(v);space(body,10);
    }
    private void title(String s,String action,Runnable fn){
        space(body,10);LinearLayout r=row();
        TextView name=text(s,17,ink,true);
        TextView side=fn!=null?button(action,14,accent,0,fn):action==null?null:text(action,12,muted,false);
        if(side!=null&&name.getPaint().measureText(s)+dp(12)+side.getPaint().measureText(action)
                +side.getPaddingLeft()+side.getPaddingRight()>contentWidth()){
            r.setOrientation(LinearLayout.VERTICAL);
            r.setPadding(0,dp(6),0,fn==null?dp(10):0);
            r.addView(name);
            if(fn==null)space(r,3);
            r.addView(side);
        }else{
            name.setMinHeight(dp(48));grow(r,name);
            if(side!=null)r.addView(side);
        }
        body.addView(r);
    }
    private void go(int target){go(target,viewing);}
    private void go(int target,LocalDate day){
        if(target==0)history.clear();
        else if(target!=stage)history.push(new Page(stage,scroll.getScrollY(),viewing));
        if(target!=3)ruleDate=null;
        viewing=day;stage=target;draw();
    }
    boolean back(){
        if(busy)return true;
        if(stage==0)return false;
        if(stage==1&&archived!=null&&archived==data){
            data=null;choosing=adjusting=showFinished=false;limit=24;
        }
        boolean leavingCalendar=stage==6;
        Page previous=history.poll();
        if(previous==null){go(0);return true;}
        stage=previous.index;viewing=previous.day;ruleDate=null;draw();
        ScrollView current=scroll;
        current.post(()->current.scrollTo(0,previous.y));
        if(leavingCalendar)a.refreshHome();
        return true;
    }
    void redraw(){
        int y=scroll.getScrollY();draw();ScrollView view=scroll;view.post(()->view.scrollTo(0,y));
    }
    void draw(){
        panel.removeAllViews();
        if(restoring){
            TextView loading=text("正在打开本机课表…",15,muted,false);
            loading.setGravity(Gravity.CENTER);panel.addView(loading,-1,-1);return;
        }
        rebuild();trackTime();
        scroll=new ScrollView(a);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(true);
        body=col();int side=Math.max(dp(16),(a.getResources().getDisplayMetrics().widthPixels-dp(560))/2);
        body.setPadding(side,stage>=2?dp(4):dp(8),side,dp(24));scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout top=row();
        if(stage==1){
            CampusArt cover=new CampusArt(a,a.photos,false,dark,true);
            top.setMinimumHeight(dp(82));top.setPadding(dp(1),dp(10),dp(10),dp(10));
            cover.addView(top,-1,-2);body.addView(cover,-1,-2);
        }else if(stage>=2){
            // Keep navigation reachable even after scrolling a long term or reminder list.
            top.setPadding(side-dp(7),dp(4),side-dp(7),dp(4));
            panel.addView(top,0,new LinearLayout.LayoutParams(-1,-2));
        }else body.addView(top);
        String name=a.greetingName();
        if(stage==0){
            ImageView icon=new ImageView(a);icon.setImageResource(a.getApplicationInfo().icon);
            if(name.isEmpty()){
                top.addView(icon,dp(32),dp(32));gap(top,10);
                grow(top,fitTitle(text(a.getString(R.string.app_name),23,ink,true)));
            }else grow(top,greeting(name,21));
            top.addView(iconAction("help","导入说明",this::help),dp(46),dp(48));
        }else{
            top.addView(iconAction("back","返回",this::back),dp(46),dp(48));
            if(stage==1){
                LinearLayout titles=col();
                titles.addView(fitTitle(text(a.getString(R.string.write_calendar),19,ink,true)));
                space(titles,5);
                LinearLayout status=row();status.addView(new Glyph(a,"check",clay),dp(15),dp(15));gap(status,3);
                grow(status,text("选课后确认",12,clay,false));titles.addView(status);
                grow(top,titles);
            }else{
                TextView center=text(stage==3?"作息时间":stage==4?"全部课程":stage==5?"提醒与闹钟":stage==6?"已写入的课程":"设置",18,ink,true);
                center.setGravity(Gravity.CENTER);grow(top,fitTitle(center));
            }
        }
        if(stage<2){
            View settings=iconAction("settings","设置",()->go(2));
            if(stage==1){
                GradientDrawable disk=shape(dark?0xe62b2524:0xeffffaf2,20);
                settings.setBackground(new android.graphics.drawable.InsetDrawable(disk,dp(5)));
            }
            top.addView(settings,dp(46),dp(48));
        }
        else if(stage==5)top.addView(iconAction("add","添加提醒",this::addItem),dp(46),dp(48));
        else gap(top,46);
        if(stage<2)space(body,10);
        if(stage==0)home();else if(stage==1)preview(side);else if(stage==3)seasons();else if(stage==4)courses();else if(stage==5)reminderPage();else if(stage==6)calendarWeek();else settings();
        // The phone clock card can bring the next refresh forward while rendering.
        a.rearm();
        if(canPrompt())panel.post(a.updates::showPending);
    }
    private TextView greeting(String name,int size){
        TextView t=text(name+"，欢迎回来",size,ink,true);
        fitTitle(t);
        t.setMinHeight(dp(size>18?44:24));return t;
    }
    private void help(){guide(false);}
    private void step(LinearLayout box,int number,String title,String subtitle){
        LinearLayout r=row();r.setPadding(0,dp(10),0,dp(10));
        TextView badge=text(Integer.toString(number),15,accent,true);
        badge.setGravity(Gravity.CENTER);badge.setBackground(shape(soft,16));r.addView(badge,dp(32),dp(32));
        gap(r,13);LinearLayout lines=col();grow(r,lines);
        lines.addView(text(title,16,ink,true));space(lines,4);
        lines.addView(text(subtitle,13,muted,false));box.addView(r);
    }
    void guide(boolean inSchool){
        LinearLayout steps=col();steps.setPadding(dp(23),dp(10),dp(23),dp(6));
        step(steps,1,"课程与教材","登录后，点左上角菜单找到这一项。");
        step(steps,2,"我的课表","打开课表，确认页面上选中的学期。");
        step(steps,3,"全部课程","点右上角，等课程列表显示完整。");
        step(steps,4,"读取课表","点底部按钮，课表会保存在 AHNU-class 里。");
        ScrollView page=new ScrollView(a);page.addView(steps);
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle("怎样导入课表？").setView(page);
        if(inSchool)dialog.setPositiveButton("继续操作",null);
        else dialog.setNegativeButton("关闭",null).setPositiveButton("去导入",(d,w)->openPortal(false));
        dialog.show();
    }
    private void openPortal(boolean direct){
        a.action(json("action","portal","direct",direct));
    }
    private String md(LocalDate d){return d.getMonthValue()+"月"+d.getDayOfMonth()+"日";}
    private String weekday(LocalDate d){return "星期"+"一二三四五六日".charAt(d.getDayOfWeek().getValue()-1);}
    private String semester(){
        int m=monday.getMonthValue();
        return bells.year+"–"+(bells.year+1)+"  ·  "+(m>=8||m==1?"第一学期":"第二学期");
    }
    private String weekText(LocalDate today){
        if(catalog()==null&&usingLocal)return "我的日程";
        List<Agenda.Item> dateItems=book.on(today);
        LocalDate first=dateItems.isEmpty()?monday:dateItems.get(0).term;
        long day=today.toEpochDay()-first.toEpochDay();
        if(day<0)return "距开学 "+(-day)+" 天";
        if(day>=140)return "请核对学期";
        return "第 "+(day/7+1)+" 教学周";
    }
    private LocalDate ruleDay(){return ruleDate==null?LocalDate.now(Schedule.CHINA):ruleDate;}
    private void openRules(LocalDate day){ruleDate=day;go(3);}
    private void photo(boolean stone){
        boolean compact=!stone&&!book.all.isEmpty();
        LocalDate today=compact?chosenDay():stone?ruleDay():LocalDate.now(Schedule.CHINA);
        boolean winter=bells.winterOn(today);
        CampusArt hero=new CampusArt(a,a.photos,stone,dark);
        int width=Math.min(dp(560),a.getResources().getDisplayMetrics().widthPixels-2*dp(20));
        int height=Math.max(dp(stone?160:190),Math.min(dp(stone?235:285),Math.round(width*(stone?.49f:.62f))));
        if(compact)height=Math.min(dp(178),Math.max(dp(132),Math.round(width*.405f)));
        if(a.getResources().getConfiguration().fontScale>1.18f)height+=dp(40);
        if(a.getResources().getConfiguration().fontScale>1.55f)height+=dp(48);
        if(!stone){
            LinearLayout pin=row();pin.setBackground(shape(0xa3303038,18));
            pin.setPadding(dp(10),dp(6),dp(11),dp(6));
            pin.addView(new Glyph(a,"pin",WHITE),dp(15),dp(15));gap(pin,5);
            pin.addView(text("安徽师范大学",12,WHITE,true));
            FrameLayout.LayoutParams pos=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.START);
            pos.setMargins(dp(16),dp(15),0,0);hero.addView(pin,pos);
        }
        LinearLayout lower=row();lower.setGravity(Gravity.BOTTOM);lower.setPadding(dp(19),0,dp(17),dp(17));
        LinearLayout labels=col();
        String title=stone?seasonName(winter):md(today);
        String sub=stone?(ruleDate==null?"":md(ruleDate)+"  ·  ")+"第 6 节 "+BellSchedule.range(winter,6,6).start+" 开始":weekday(today)+"   ·   "+weekText(today);
        if(!stone && width<dp(260)*a.getResources().getConfiguration().fontScale){
            sub=weekday(today).replace("星期","周")+" · "+weekText(today).replace("教学周","周");
        }
        TextView heroTitle=text(title,stone?23:compact?26:29,WHITE,true);
        heroTitle.setShadowLayer(dp(5),0,dp(1),0x66001329);
        // SingleLine enables horizontal scrolling, which defeats width-based auto-sizing.
        labels.addView(fitTitle(heroTitle));space(labels,5);
        TextView subline=text(sub,13,0xfff3f8ff,false);
        subline.setShadowLayer(dp(4),0,dp(1),0x65001329);
        labels.addView(stone?subline:fitTitle(subline));grow(lower,labels);
        if(!stone){
            LinearLayout season=row();season.setGravity(Gravity.CENTER);season.setPadding(dp(10),dp(8),dp(10),dp(8));
            season.setBackground(shape(0xba3d3542,20));
            season.addView(new Glyph(a,winter?"snow":"sun",winter?0xffe0edff:0xffffc78c),dp(16),dp(16));gap(season,5);
            season.addView(text(seasonName(winter),13,WHITE,true));
            gap(lower,6);lower.addView(season);tap(hero,()->openRules(compact?viewing:null));hero.setContentDescription("查看作息时间，"+md(today)+" "+sub+" "+seasonName(winter));
        }else lower.addView(new Glyph(a,winter?"snow":"sun",WHITE),dp(28),dp(28));
        hero.addView(lower,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        body.addView(hero,-1,height);
    }
    private void primary(String label,String symbol,Runnable fn){
        LinearLayout r=row();r.setGravity(Gravity.CENTER);
        r.setMinimumHeight(dp(56));r.setPadding(dp(12),dp(9),dp(12),dp(9));r.setBackground(shape(mainButton(),19));
        r.addView(new Glyph(a,symbol,WHITE),dp(21),dp(21));gap(r,10);r.addView(text(label,16,WHITE,true));
        tap(r,fn);body.addView(r);
    }
    private Planner plan;
    private Planner.Settings preferences;
    private Schedule catalog(){return data==null?archived:data;}
    private void rebuild(){
        preferences=PlannerStore.settings(a);
        plan=PlannerStore.make(catalog(),bells,clocks,preferences);
        updateBook();
    }
    private void updateBook(){
        usingLocal=stage!=6&&(catalog()!=null||!plan.entries.isEmpty());
        if(usingLocal&&catalog()==null&&!device.all.isEmpty()){
            List<Agenda.Item> combined=new ArrayList<>(device.all);
            combined.addAll(plan.agenda.all);book=new Agenda(combined);
        }else book=usingLocal?plan.agenda:device;
    }
    private void tile(LinearLayout parent,String glyph,String label,int color,int fill,Runnable action){
        if(parent.getChildCount()>0)gap(parent,8);
        LinearLayout button=col();button.setBackground(shape(fill,18));button.setGravity(Gravity.CENTER);
        button.setPadding(dp(2),dp(12),dp(2),dp(12));
        button.addView(new Glyph(a,glyph,color),dp(23),dp(23));space(button,6);
        TextView t=text(label,13,color,true);t.setGravity(Gravity.CENTER);
        // Size all three captions against the longest one so their baselines stay aligned.
        float available=(contentWidth()-dp(16))/3f-dp(7);
        float longest=t.getPaint().measureText("提醒与闹钟");
        if(longest>available&&available>0)t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                Math.max(dp(12),t.getTextSize()*available/longest));
        button.addView(t);
        tap(button,action);grow(parent,button);
    }
    private void review(){
        if(data==null)reopen();else go(1);
    }
    boolean readingCalendar(){return stage==6;}
    void calendarView(LocalDate day){
        if(!a.calendarAccess()){say("请先允许读取手机日历");return;}
        go(6,day);a.refreshHome();
    }
    private void calendarWeek(){
        if(!a.calendarAccess()){hint("请在系统设置中允许 AHNU-class 访问日历");return;}
        if(calendarError){warning("暂时无法读取手机日历");return;}
        week();
        hint("这里仅显示 AHNU-class 直接写入手机日历的课次。移除日历记录不影响本机课表。");
        body.addView(button("打开手机日历",14,accent,soft,()->a.action(json("action","calendar"))));
    }
    private void home(){
        if(displayed.equals(viewing))viewing=null;
        photo(false);
        space(body,13);
        if(catalog()==null){
            primary("从教务系统导入","import",()->openPortal(false));
            space(body,12);
        }
        LinearLayout tiles=row();body.addView(tiles);
        tile(tiles,"book","全部课程",accent,soft,()->go(4));
        tile(tiles,"add","添加提醒",clay,apricot,this::addItem);
        tile(tiles,"bell","提醒与闹钟",sage,leaf,()->go(5));
        if(calendarError&&catalog()==null){
            space(body,12);warning("暂时读不到之前写入的日程，请重新读取课表。");
        }
        if(catalog()!=null&&!catalog().warnings.isEmpty()){
            space(body,12);body.addView(button("有 "+catalog().warnings.size()+" 项排课信息待核对",14,clay,apricot,()->go(4)));
        }
        if(!book.all.isEmpty()||catalog()!=null)week();
        if(catalog()!=null){
            LinearLayout actions=row();
            actions.setPadding(body.getPaddingLeft(),dp(8),body.getPaddingRight(),dp(10));
            grow(actions,fitTitle(button("更新课表",15,accent,card,()->openPortal(false))));
            gap(actions,10);grow(actions,fitTitle(button(a.getString(R.string.write_calendar),15,WHITE,mainButton(),this::review)));
            panel.addView(actions,-1,-2);
        }else if(!a.calendarAccess()){
            space(body,12);
            body.addView(button("查看日历里的课程",14,accent,card,()->{busy=true;a.action(json("action","readCalendar"));}));
        }
        title("学期与作息",semester(),null);
        LinearLayout term=surface();
        option(term,"首周周一",monday.toString(),ink,this::pickDate);
        option(term,"作息时间",checked?seasonName(bells.winterOn(displayed))+" · 自动":"核对切换日",ink,()->openRules(null));
        space(body,8);
        LinearLayout shortcuts=row();shortcuts.setGravity(Gravity.CENTER);body.addView(shortcuts);
        shortcuts.addView(button("教务登录",14,accent,0,()->openPortal(true)));
        gap(shortcuts,6);View stem=new View(a);stem.setBackgroundColor(divider);shortcuts.addView(stem,1,dp(15));gap(shortcuts,6);
        shortcuts.addView(button("导入说明",14,accent,0,this::help));
    }
    private void clearDraft(){
        data=null;archived=null;viewing=null;usingLocal=false;book=device;enabled.clear();skipped.clear();previewed.clear();importDate.reset();
        device=Agenda.EMPTY;a.action(json("action","clear"));
    }
    private String seasonName(boolean winter){return winter?"冬令时":"夏令时";}
    private LocalDate chosenDay(){return viewing==null?displayed:viewing;}
    void pickDay(LocalDate day){
        viewing=day.equals(displayed)?null:day;
        redraw();
    }
    private void shiftWeek(int delta){
        LocalDate target=chosenDay().plusWeeks(delta);
        // Moving back to this week returns to today. Otherwise land on the first class day.
        LocalDate first=Agenda.monday(target);
        if(first.equals(Agenda.monday(displayed))){pickDay(displayed);return;}
        for(int i=0;i<7;i++)if(!book.on(first.plusDays(i)).isEmpty()){
            pickDay(first.plusDays(i));return;
        }
        pickDay(first);
    }
    private void week(){
        LocalDate day=chosenDay(),first=Agenda.monday(day);
        space(body,8);
        LinearLayout heading=row();body.addView(heading);
        String month=day.getYear()==displayed.getYear()?day.getMonthValue()+" 月":day.getYear()+" 年 "+day.getMonthValue()+" 月";
        if(usingLocal&&catalog()!=null){
            LinearLayout label=row();TextView caption=fitTitle(text(month,17,ink,true));
            if(a.getResources().getConfiguration().fontScale<1.3f&&a.getResources().getConfiguration().screenWidthDp>=360&&
                day.getYear()==displayed.getYear()){
                label.addView(caption);gap(label,8);
                label.addView(tag("本机课表",clay,apricot));
            }else grow(label,caption);
            grow(heading,label);
        }else grow(heading,fitTitle(text(month,17,ink,true)));
        if(viewing!=null)heading.addView(button("回今天",13,accent,0,()->pickDay(displayed)));
        else heading.addView(text(book.weekCount(day)==0?"本周暂无记录":"本周 "+book.weekCount(day)+" 项",13,muted,false));
        gap(heading,4);
        heading.addView(iconAction("back","上一周",()->shiftWeek(-1)),dp(45),dp(48));
        heading.addView(iconAction("next","下一周",()->shiftWeek(1)),dp(45),dp(48));
        LinearLayout strip=row();strip.setBackground(shape(card,20));strip.setPadding(dp(4),dp(5),dp(4),dp(5));
        body.addView(strip);
        for(int i=0;i<7;i++){
            LocalDate d=first.plusDays(i);
            boolean selected=d.equals(day),today=d.equals(displayed);
            int count=book.on(d).size();
            LinearLayout cell=col();cell.setGravity(Gravity.CENTER);cell.setPadding(0,dp(8),0,dp(6));
            cell.setBackground(shape(selected?mainButton():today?soft:0,16));
            TextView label=text(today?"今":"一二三四五六日".substring(i,i+1),12,selected?WHITE:today?accent:muted,today);
            label.setGravity(Gravity.CENTER);cell.addView(label);
            space(cell,4);
            TextView num=text(Integer.toString(d.getDayOfMonth()),16,selected?WHITE:today?accent:ink,true);
            num.setGravity(Gravity.CENTER);
            // Size every date against two digits so adjacent days stay distinct and aligned.
            float available=(contentWidth()-strip.getPaddingLeft()-strip.getPaddingRight())/7f-dp(8);
            float pair=num.getPaint().measureText("88");
            if(pair>available&&available>0)num.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,
                Math.max(dp(12),num.getTextSize()*available/pair));
            cell.addView(num);
            space(cell,5);
            View dot=new View(a);dot.setBackground(shape(count==0?0:selected?0xffffdc92:accent,3));
            cell.addView(dot,dp(5),dp(5));
            cell.setContentDescription(md(d)+" "+weekday(d)+"，"+count+" 项"+(today?"，今天":"")+(selected?"，已选":""));
            cell.setSelected(selected);tap(cell,()->pickDay(d));grow(strip,cell);
        }
        List<Agenda.Item> rows=book.on(day);
        Agenda.Item next=book.next(shownAt);
        boolean today=day.equals(displayed);
        int ended=0;
        for(Agenda.Item entry:rows)if(entry.end<=shownAt)ended++;
        boolean done=ended==rows.size();
        String right=rows.isEmpty()?"":today&&done?"已全部结束":rows.size()+" 项";
        if(today&&!done)right="还剩 "+(rows.size()-ended)+" 项";
        if(!rows.isEmpty()){
            title(today?"今天的安排":md(day)+"  "+weekday(day),right,null);
            LinearLayout box=surface();
            for(Agenda.Item item:rows)lesson(box,item,false);
        }else if(!today||next==null){
            space(body,12);
            LinearLayout empty=surface();
            TextView t=text((today?"今天":md(day))+"暂无安排",14,muted,false);
            t.setPadding(0,dp(21),0,dp(21));t.setGravity(Gravity.CENTER);empty.addView(t);
        }
        if(today&&done&&next!=null){
            String date=next.date.equals(displayed.plusDays(1))?"明天":md(next.date);
            title("接下来",date+"  "+weekday(next.date),null);
            lesson(surface(),next,true);
        }
    }
    Agenda.Item overlap(String key,long start,long end){
        Planner.Entry current=plan.overlap(key,start,end);
        if(current!=null)return current.item;
        if(catalog()==null)for(Agenda.Item item:device.all){
            if(item.start>=end)break;
            if(item.end>start)return item;
        }
        return null;
    }
    private void lesson(LinearLayout box,Agenda.Item item,boolean jump){
        if(box.getChildCount()>0)divide(box);
        boolean past=item.end<=shownAt,active=item.active(shownAt);
        LinearLayout r=row();r.setPadding(0,dp(14),0,dp(14));box.addView(r);
        clockColumn(r,Agenda.clock(item.start),Agenda.clock(item.end),past,active);
        LinearLayout info=col();info.addView(text(item.title,16,past?muted:ink,true));
        if(!item.place.isEmpty()){space(info,5);info.addView(text(item.place,13,muted,false));}
        Planner.Entry entry=plan.byId.get(item.id);
        if(entry!=null){
            if(!past&&!entry.type.equals(Planner.NOTE)&&overlap(entry.key,item.start,item.end)!=null){
                space(info,4);info.addView(text("时间重叠",12,red,true));
            }
            boolean special=!entry.type.equals(Planner.CLASS);
            if(special||entry.before>=0&&!past){
                space(info,6);LinearLayout meta=row();info.addView(meta);
                if(special){meta.addView(tag(entry.type,clay,apricot));gap(meta,5);}
                if(entry.before>=0&&!past){
                    meta.addView(new Glyph(a,"bell",sage),dp(14),dp(14));gap(meta,4);
                    grow(meta,text(PlanEditor.lead(entry.before),11,sage,false));
                }
            }
        }
        grow(r,info);
        String badge=item.badge(shownAt);
        if(active&&entry!=null&&entry.row==null)badge="进行中";
        if(!badge.isEmpty()){
            gap(r,4);TextView t=text(badge,11,past?muted:accent,true);
            t.setBackground(shape(past?bg:soft,10));t.setPadding(dp(7),dp(5),dp(7),dp(5));r.addView(t);
        }else r.addView(new Glyph(a,"next",subtext),dp(16),dp(16));
        tap(r,()->{if(jump)pickDay(item.date);else details(item);});
    }
    private void details(Agenda.Item item){
        String day=md(item.date)+"  "+weekday(item.date);
        String message=day+"   "+Agenda.clock(item.start)+"–"+Agenda.clock(item.end);
        if(!item.place.isEmpty())message+="\n"+item.place;
        if(!item.description.isEmpty())message+="\n\n"+item.description;
        if(item.id<0){
            Planner.Entry entry=plan.byId.get(item.id);
            if(entry!=null)showEntry(entry);
            return;
        }
        AlertDialog.Builder info=new AlertDialog.Builder(a).setTitle(item.title).setMessage(message)
                .setNegativeButton("关闭",null)
                .setNeutralButton("从日历移除",(d,w)->{busy=true;a.removeOne(item);})
                .setPositiveButton("在日历中查看",(d,w)->a.action(json("action","calendar","time",item.start)));
        if(item.start>System.currentTimeMillis())info.setView(systemClockAction(item.start,"设系统闹钟",item.title,false));
        info.show();
    }
    private void pickSwitch(boolean winter){
        LocalDate initial=winter?bells.winter:bells.summer;
        DatePickerDialog dlg=new DatePickerDialog(a,(d,y,m,day)->{
            LocalDate date=LocalDate.of(y,m+1,day);
            try{
                bells=winter?new BellSchedule(date,bells.summer):new BellSchedule(bells.winter,date);
                checked=bells.published();save();draw();
            }catch(IllegalArgumentException ex){say(ex.getMessage());}
        },initial.getYear(),initial.getMonthValue()-1,initial.getDayOfMonth());
        LocalDate min=LocalDate.of(bells.year+(winter?0:1),winter?8:1,1);
        LocalDate max=min.plusMonths(winter?5:7).minusDays(1);
        dlg.getDatePicker().setMinDate(min.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
        dlg.getDatePicker().setMaxDate(max.atTime(23,59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());dlg.show();
    }
    private void seasons(){
        displayed=LocalDate.now(Schedule.CHINA);
        photo(true);
        title("切换日期",bells.year+"–"+(bells.year+1)+" 学年",null);
        LinearLayout dates=surface();
        option(dates,"冬令时开始",bells.winter.toString(),ink,()->pickSwitch(true));
        option(dates,"夏令时开始",bells.summer.toString(),ink,()->pickSwitch(false));
        hint("上午不变，冬令时下午和晚课提前 30 分钟。");
        if(bells.year==2026 && !bells.published()){
            body.addView(button("恢复本学年校历日期",14,accent,soft,()->{bells=BellSchedule.suggested(monday);checked=true;save();draw();}));
        }
        if(!checked){
            warning("日期为预设值或刚修改过，请对照本学年教学通知核对。");
            body.addView(button("已核对切换日期",14,WHITE,PRIMARY,()->{checked=true;save();draw();}));
        }
        title("标准节次","北京时间",null);
        LinearLayout table=surface();
        timeRow(table,"节次","夏令时","冬令时",true);
        for(int i=1;i<=13;i++)timeRow(table,"第 "+i+" 节",period(i,false),period(i,true),false);
        hint("每节 45 分钟。需要调整时，可在写入日历页单独修改冬令时或夏令时的连堂时间。修改后需重新写入，才能更新已有日程。");
    }
    private void timeRow(LinearLayout box,String label,String s,String w,boolean header){
        if(!header)divide(box);
        LinearLayout r=row();r.setMinimumHeight(dp(42));box.addView(r,-1,-2);
        r.addView(text(label,13,muted,header),dp(57),-2);
        boolean winter=bells.winterOn(ruleDay());
        for(int i=0;i<2;i++){
            boolean active=(i==1)==winter;
            TextView t=text(i==0?s:w,13,active?accent:muted,active||header);
            t.setGravity(Gravity.CENTER);t.setMinimumHeight(dp(35));
            if(!header){t.setSingleLine(true);t.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);}
            if(active)t.setBackground(shape(soft,11));grow(r,t);
        }
    }
    private String period(int i,boolean winter){
        CourseCalendar.TimeRange range=BellSchedule.range(winter,i,i);
        return range.start+"–"+range.end;
    }
    private void pickDate(){
        new DatePickerDialog(a,(d,y,m,day)->{
            LocalDate val=LocalDate.of(y,m+1,day);
            setMonday(val);
        },monday.getYear(),monday.getMonthValue()-1,monday.getDayOfMonth()).show();
    }
    private List<Schedule.Row> relevant(){
        LocalDateTime now=LocalDateTime.now(Schedule.CHINA);
        List<Schedule.Row> rows=new ArrayList<>();
        for(Schedule.Row r:data.rows){
            if(!r.course.selectable()||!enabled.contains(r.course.code))continue;
            if(future){
                if(r.lesson.date.isBefore(now.toLocalDate()))continue;
                if(r.lesson.date.equals(now.toLocalDate())&&
                        !LocalTime.parse(times(key(r)).optString(1)).isAfter(now.toLocalTime()))continue;
            }
            rows.add(r);
        }
        return rows;
    }
    private String key(Schedule.Row r){return bells.key(r);}
    private JSONArray times(String key){
        JSONArray override=clocks.optJSONArray(key);
        if(override!=null)return override;
        String[] slot=key.substring(2).split("-");
        CourseCalendar.TimeRange time=BellSchedule.range(key.startsWith("W/"),Integer.parseInt(slot[0]),Integer.parseInt(slot[1]));
        return pair(time.start.toString(),time.end.toString());
    }
    private String seasonLabel(String key){return (key.startsWith("W/")?"冬令时":"夏令时")+" · 第 "+key.substring(2)+" 节";}
    private void clock(String key,int idx){
        JSONArray current=times(key);
        LocalTime base=LocalTime.parse(current.optString(idx));
        new TimePickerDialog(a,(t,h,m)->{
            String val=LocalTime.of(h,m).toString();
            String from=idx==0?val:current.optString(0),to=idx==1?val:current.optString(1);
            if(from.compareTo(to)>=0){say("结束时间应晚于开始时间");return;}
            try{clocks.put(key,pair(from,to));}catch(JSONException ignored){}
            save();redraw();
        },base.getHour(),base.getMinute(),true).show();
    }
    private void choice(LinearLayout box,String label,String detail,boolean selected,Runnable action){
        if(box.getChildCount()>0)divide(box);
        LinearLayout r=row();r.setPadding(0,dp(10),0,dp(10));r.setMinimumHeight(dp(64));
        CheckBox cb=new CheckBox(a);
        cb.setButtonTintList(ColorStateList.valueOf(selected?accent:muted));
        cb.setChecked(selected);cb.setClickable(false);cb.setFocusable(false);
        r.addView(cb,dp(36),-2);gap(r,4);LinearLayout labels=col();
        labels.addView(text(label,15,selected?ink:muted,true));space(labels,4);labels.addView(text(detail,12,muted,false));grow(r,labels);
        tap(r,action);box.addView(r);
    }
    private static void flip(Set<String> set,String val){if(!set.remove(val))set.add(val);}
    void showAll(){future=false;limit=24;remember();draw();}
    private void clockColumn(LinearLayout r,String from,String to){
        clockColumn(r,from,to,false,false);
    }
    private void clockColumn(LinearLayout r,String from,String to,boolean past,boolean active){
        int hour=Integer.parseInt(from.substring(0,2));
        int tone=hour<12?accent:hour<18?clay:dark?0xffcbb8ef:0xff72528d;
        int stripe=hour<12?(dark?0xff7fa0df:0xff96b1e2):hour<18?0xffeea577:0xffc1a6db;
        LinearLayout stack=col();
        stack.addView(fitTitle(text(from,16,past?muted:tone,true)));space(stack,4);
        stack.addView(fitTitle(text(to,13,muted,false)));
        r.addView(stack,dp(Math.min(82,Math.max(59,Math.round(52*a.getResources().getConfiguration().fontScale)))),-2);View marker=new View(a);marker.setBackground(shape(past?divider:active?tone:stripe,4));
        r.addView(marker,dp(3),dp(42));gap(r,12);
    }
    private void expand(LinearLayout parent,String symbol,String title,String detail,boolean open,Runnable action){
        if(parent.getChildCount()>0)divide(parent);
        LinearLayout r=row();r.setMinimumHeight(dp(56));r.setPadding(0,dp(6),0,dp(6));
        boolean clock=symbol.equals("time"),past=title.equals("已结课");
        FrameLayout tile=new FrameLayout(a);tile.setBackground(shape(clock?apricot:past?leaf:soft,11));
        tile.addView(new Glyph(a,past?"calendar":symbol,clock?clay:past?sage:accent),new FrameLayout.LayoutParams(dp(19),dp(19),Gravity.CENTER));
        r.addView(tile,dp(32),dp(32));gap(r,10);
        labelAndValue(r,text(title,15,ink,true),text(detail,13,muted,false),contentWidth()-dp(30+32+10+8+16));
        gap(r,8);r.addView(new Glyph(a,open?"up":"down",muted),dp(16),dp(16));
        tap(r,action);parent.addView(r);
    }
    private boolean finished(AhnuCourseParser.Course course,LocalDateTime now){
        if(course.lessons.isEmpty())return false;
        for(Schedule.Row r:catalog().rows)if(r.course==course){
            LocalDate d=r.lesson.date;
            if(d.isAfter(now.toLocalDate()) || (d.equals(now.toLocalDate()) &&
                LocalTime.parse(times(key(r)).optString(1)).isAfter(now.toLocalTime())))return false;
        }
        return true;
    }
    private TextView tag(String name,int tone,int fill){
        TextView v=text(name,11,tone,true);v.setGravity(Gravity.CENTER);
        v.setPadding(dp(7),dp(4),dp(7),dp(4));v.setBackground(shape(fill,9));return v;
    }
    private void courseInfo(AhnuCourseParser.Course course){
        StringBuilder bodyText=new StringBuilder(course.hoursText()).append(course.tags());
        if(course.unscheduled())bodyText.append(course.online?"\n\n网课没有固定排课，不写入手机日历。":
            "\n\n暂无固定排课，授课形式未确认，不写入手机日历。");
        else{
            if(course.exempt)bodyText.append("\n这门课已免听，仅供查看。");
            bodyText.append("\n共 ").append(course.lessons.size()).append(" 次课");
            for(Schedule.Row r:catalog().rows)if(r.course==course){
                JSONArray t=times(key(r));
                bodyText.append("\n\n").append(md(r.lesson.date)).append("  ").append(weekday(r.lesson.date)).append("  ")
                    .append(t.optString(0)).append("–").append(t.optString(1)).append("\n")
                    .append(place(r)).append("  ").append(r.lesson.teacher);
            }
        }
        AlertDialog.Builder dlg=new AlertDialog.Builder(a).setTitle(course.title).setMessage(bodyText.toString())
            .setNegativeButton("关闭",null);
        if(stage==4&&course.selectable())dlg.setPositiveButton("选择课次",(d,w)->chooseLesson(course));
        else if(future&&course.selectable())dlg.setPositiveButton("查看整学期",(d,w)->showAll());
        dlg.show();
    }
    private void courseBadges(LinearLayout r,AhnuCourseParser.Course c){
        if(c.retake){gap(r,5);r.addView(tag("重修",sage,leaf));}
        if(c.exempt){gap(r,5);r.addView(tag("免听",clay,apricot));}
    }
    private void summaryRow(LinearLayout box,AhnuCourseParser.Course c,boolean ended){
        if(box.getChildCount()>0)divide(box);
        LinearLayout r=row();r.setMinimumHeight(dp(54));r.setPadding(0,dp(8),0,dp(8));
        LinearLayout info=col();grow(r,info);
        info.addView(text(c.title,14,ink,true));
        if(ended){
            space(info,3);
            info.addView(text(c.lessons.size()+" 次课  ·  "+md(c.lessons.get(c.lessons.size()-1).date)+" 结束",12,muted,false));
        }else if(c.exempt){space(info,3);info.addView(text("不写入日历",12,muted,false));}
        courseBadges(r,c);
        if(ended){gap(r,5);r.addView(tag("已结课",sage,leaf));}
        gap(r,5);r.addView(new Glyph(a,"next",subtext),dp(15),dp(15));box.addView(r);tap(r,()->courseInfo(c));
    }
    private void exceptions(){
        List<AhnuCourseParser.Course> ended=new ArrayList<>(),special=new ArrayList<>(),online=new ArrayList<>(),pending=new ArrayList<>();
        LocalDateTime now=LocalDateTime.now(Schedule.CHINA);
        for(AhnuCourseParser.Course c:data.courses){
            if(c.online)online.add(c);
            else if(c.unscheduled())pending.add(c);
            else if(c.exempt)special.add(c);
            else if(future&&finished(c,now))ended.add(c);
            else if(c.retake)special.add(c);
        }
        if(ended.isEmpty()&&special.isEmpty()&&online.isEmpty()&&pending.isEmpty())return;
        space(body,10);LinearLayout box=surface();
        for(AhnuCourseParser.Course c:special)summaryRow(box,c,false);
        for(AhnuCourseParser.Course c:pending){
            lineItem(box,c.title+c.tags().replace("  ·  待排",""),"暂无固定排课，授课形式未确认","待排",muted,soft,()->courseInfo(c));
        }
        if(!online.isEmpty()){
            if(box.getChildCount()>0)divide(box);
            LinearLayout r=row();r.setPadding(0,dp(10),0,dp(10));r.setMinimumHeight(dp(57));
            ArrayList<String> titles=new ArrayList<>();
            for(AhnuCourseParser.Course c:online)titles.add(c.title+c.tags().replace("  ·  网课",""));
            LinearLayout lines=col();grow(r,lines);lines.addView(text(String.join("、",titles),14,ink,true));
            space(lines,4);lines.addView(text("无固定课次，不写入日历",12,muted,false));
            gap(r,6);r.addView(tag("网课 "+online.size()+" 门",accent,soft));box.addView(r);
        }
        if(ended.size()>2)expand(box,"book","已结课",ended.size()+" 门",showFinished,()->{showFinished=!showFinished;redraw();});
        if(ended.size()<=2||showFinished)for(AhnuCourseParser.Course c:ended)summaryRow(box,c,true);
    }
    private void preview(int side){
        List<Schedule.Row> list=relevant();int total=0;
        Set<String> slots=new TreeSet<>(Comparator.comparingInt((String s)->Integer.parseInt(s.substring(2).split("-")[0])).thenComparing(String::toString));
        previewed.clear();
        for(Schedule.Row r:list){
            slots.add(key(r));
            if(!skipped.contains(selectionKey(r))){total++;previewed.add(r.id);}
        }
        LinearLayout tabs=row();tabs.setBackground(shape(dark?0xff343339:0xffebe6dd,18));tabs.setPadding(dp(4),dp(4),dp(4),dp(4));body.addView(tabs);
        grow(tabs,button("剩余课程",14,future?accent:muted,future?card:0,()->{future=true;limit=24;remember();draw();}));
        grow(tabs,button("整学期",14,!future?accent:muted,!future?card:0,this::showAll));
        space(body,12);
        if(!checked)warning("切换日待核对。冬令时从 "+bells.winter+" 开始，"+bells.summer+" 起恢复夏令时。");
        for(String w:data.warnings)warning(w);
        int scheduled=data.scheduledCount();
        if(scheduled==0){
            exceptions();hint("没有可写入日历的课程。");body.addView(button("返回首页",15,WHITE,mainButton(),this::back));return;
        }
        LinearLayout options=surface();
        expand(options,"book","选择课程",enabled.size()+" / "+scheduled+" 门",choosing,()->{choosing=!choosing;redraw();});
        if(choosing){
            boolean all=enabled.size()==scheduled;
            LinearLayout select=row();
            grow(select,text("有固定排课的课程",13,muted,false));
            select.addView(button(all?"取消全选":"全选",14,accent,0,()->{enabled.clear();if(!all)for(AhnuCourseParser.Course c:data.courses)if(c.selectable())enabled.add(c.code);remember();redraw();}));
            options.addView(select);
            for(AhnuCourseParser.Course c:data.courses){
                if(!c.selectable())continue;
                choice(options,c.title+c.tags(),c.lessons.size()+" 次   ·   "+c.hoursText(),enabled.contains(c.code),
                        ()->{flip(enabled,c.code);remember();redraw();});
            }
            int omitted=list.size()-total;
            if(omitted>0)options.addView(button("重新选中 "+omitted+" 次课",14,accent,soft,()->{
                for(Schedule.Row r:list)skipped.remove(selectionKey(r));
                remember();redraw();
            }));
        }
        expand(options,"time","时间与提醒",alert(minutes),adjusting,()->{adjusting=!adjusting;redraw();});
        if(adjusting){
            option(options,"首周周一",monday.toString(),ink,this::pickDate);
            option(options,"作息时间",checked?"按日期切换":"待核对",ink,()->openRules(null));
            option(options,"日历提醒",alert(minutes),ink,this::reminders);
            for(String key:slots){
                divide(options);
                LinearLayout r=row();r.setMinimumHeight(dp(60));r.setPadding(0,dp(6),0,dp(6));
                LinearLayout range=row();
                JSONArray value=times(key);
                for(int j=0;j<2;j++){
                    int pos=j;
                    if(j==1)range.addView(text(" 至 ",13,muted,false));
                    range.addView(button(value.optString(j),14,accent,soft,()->clock(key,pos)));
                }
                labelAndValue(r,text(seasonLabel(key),13,ink,false),range,contentWidth()-dp(30));
                options.addView(r);
            }
            TextView tip=text("冬令时和夏令时分别设置，同一节次组合共用时间。",12,muted,false);
            tip.setPadding(0,dp(8),0,dp(14));options.addView(tip);
        }
        space(body,3);
        exceptions();
        Set<String> clashes=new HashSet<>();
        for(int i=0;i<list.size();i++){
            Schedule.Row x=list.get(i);if(skipped.contains(selectionKey(x)))continue;
            JSONArray tx=times(key(x));
            for(int j=i+1;j<list.size();j++){
                Schedule.Row y=list.get(j);if(!x.lesson.date.equals(y.lesson.date))break;
                if(skipped.contains(selectionKey(y)))continue;
                JSONArray ty=times(key(y));
                if(tx.optString(0).compareTo(ty.optString(1))<0 && ty.optString(0).compareTo(tx.optString(1))<0){
                    clashes.add(x.id);clashes.add(y.id);
                }
            }
        }
        if(!clashes.isEmpty())warning(clashes.size()+" 次课有时间重叠，请核对标记的课程。");
        title("课程清单","已选 "+total+" / "+list.size()+" 次",null);
        if(total==0&&!list.isEmpty()){
            body.addView(button("选中这 "+list.size()+" 次课",14,accent,soft,()->{
                for(Schedule.Row r:list)skipped.remove(selectionKey(r));
                remember();redraw();
            }));
        }
        if(list.isEmpty()){
            boolean none=enabled.isEmpty();
            if(none)hint("请先点「选择课程」，勾选要写入的课。");else hint("所选课程已全部结束，可以查看整学期的安排。");
            if(!none&&future)body.addView(button("查看整学期",14,accent,soft,this::showAll));
        }
        LocalDate last=null;
        LinearLayout group=null;
        for(int n=0;n<Math.min(list.size(),limit);n++){
            Schedule.Row r=list.get(n);LocalDate day=r.lesson.date;
            if(!day.equals(last)){
                if(last!=null)space(body,10);
                group=surface();last=day;
                LinearLayout date=row();date.setMinimumHeight(dp(44));group.addView(date);
                date.setPadding(0,dp(8),0,dp(8));
                LinearLayout season=row();
                season.addView(new Glyph(a,bells.winterOn(day)?"snow":"sun",clay),dp(14),dp(14));gap(season,5);
                season.addView(text("第 "+r.lesson.week+" 周 · "+seasonName(bells.winterOn(day)),12,muted,false));
                labelAndValue(date,text(md(day)+"  "+weekday(day),14,ink,true),season,contentWidth()-dp(30));
            }
            divide(group);
            JSONArray t=times(key(r));boolean take=!skipped.contains(selectionKey(r));
            LinearLayout item=row();item.setPadding(0,dp(13),0,dp(13));
            clockColumn(item,t.optString(0),t.optString(1));
            LinearLayout content=col();grow(item,content);
            content.addView(text(r.course.title,16,take?ink:muted,true));space(content,5);
            content.addView(text(place(r)+" · "+r.lesson.teacher,12,muted,false));
            if(clashes.contains(r.id)){space(content,4);content.addView(text("时间冲突",12,red,true));}
            gap(item,6);View tick=new Glyph(a,"check",take?WHITE:0x00000000);
            GradientDrawable circle=shape(take?mainButton():0,14);if(!take)circle.setStroke(dp(2),divider);
            tick.setBackground(circle);item.addView(tick,dp(23),dp(23));
            item.setContentDescription(md(day)+" "+r.course.title+" "+t.optString(0)+"–"+t.optString(1)+" "+place(r)+(take?" 已选":" 未选"));
            item.setSelected(take);tap(item,()->{flip(skipped,selectionKey(r));remember();redraw();});group.addView(item);
        }
        if(list.size()>limit){space(body,10);body.addView(button("显示更多课次",14,accent,card,()->{limit+=32;redraw();}));}
        hint("首周周一 "+monday+"  ·  请留意节假日及临时调课。");
        LinearLayout footer=row();footer.setPadding(side,dp(10),side,dp(12));
        TextView export=button(a.getString(R.string.export_calendar),14,clay,apricot,()->submit(false));
        String label=total>0?a.getString(R.string.write_lessons,total):
            list.isEmpty()&&!enabled.isEmpty()?"暂无课程":"请先选课";
        TextView send=button(label,16,WHITE,mainButton(),()->submit(true));
        for(TextView action:new TextView[]{export,send}){
            action.setPadding(dp(6),dp(8),dp(6),dp(8));
            action.setMinHeight(dp(54));fitTitle(action);
        }
        grow(footer,export);gap(footer,10);grow(footer,send);
        if(total==0){
            send.setEnabled(false);export.setEnabled(false);
            send.setAlpha(.45f);export.setAlpha(.45f);
        }
        panel.addView(footer);
    }
    void writeDialog(String title,String bodyText,Runnable accept,Runnable decline){
        Dialog dialog=new Dialog(a);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout shell=col();shell.setPadding(dp(23),dp(22),dp(23),dp(19));
        shell.setBackground(shape(card,26));
        LinearLayout heading=row();shell.addView(heading);
        FrameLayout tile=new FrameLayout(a);tile.setBackground(shape(apricot,15));
        tile.addView(new Glyph(a,"calendar",clay),new FrameLayout.LayoutParams(dp(23),dp(23),Gravity.CENTER));
        heading.addView(tile,dp(42),dp(42));gap(heading,12);grow(heading,text(title,20,ink,true));
        space(shell,17);
        TextView message=text(bodyText,15,ink,false);message.setLineSpacing(dp(6),1);
        ScrollView viewport=new ScrollView(a);viewport.addView(message);
        shell.addView(viewport,new LinearLayout.LayoutParams(-1,-2,1));
        space(shell,20);LinearLayout actions=row();shell.addView(actions);
        TextView cancel=button("取消",15,muted,bg,()->{}),yes=button(a.getString(R.string.write_calendar),15,WHITE,mainButton(),()->{});
        cancel.setId(android.R.id.button2);yes.setId(android.R.id.button1);
        cancel.setOnClickListener(v->dialog.cancel());
        yes.setOnClickListener(v->{v.setEnabled(false);dialog.dismiss();accept.run();});
        grow(actions,cancel);gap(actions,10);actions.addView(yes,new LinearLayout.LayoutParams(0,-2,1.5f));
        dialog.setOnCancelListener(d->decline.run());
        dialog.setContentView(shell);dialog.setTitle(title);
        Window w=dialog.getWindow();w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        w.setDimAmount(.36f);dialog.show();
        w.setLayout(Math.min(dp(420),a.getResources().getDisplayMetrics().widthPixels-dp(42)),-2);
    }
    private void submit(boolean sync){
        JSONArray ids=new JSONArray();JSONObject times=new JSONObject();
        for(Schedule.Row r:relevant())if(!skipped.contains(selectionKey(r))){
            ids.put(r.id);
            try{times.put(r.id,times(key(r)));}catch(JSONException ignored){}
        }
        boolean same=previewed.size()==ids.length();
        for(int i=0;same&&i<ids.length();i++)same=previewed.contains(ids.optString(i));
        if(!same){redraw();say("课程时间已变化，请重新核对");return;}
        if(ids.length()==0){say("请选择至少一次课");return;}
        if(!checked){
            busy=true;
            new AlertDialog.Builder(a).setTitle("核对作息时间")
                .setMessage("本学年预设从 "+bells.winter+" 起执行冬令时，"+bells.summer+" 起恢复夏令时。请确认切换日期与学校通知一致。")
                .setOnCancelListener(d->busy=false)
                .setNegativeButton("修改日期",(d,w)->{busy=false;openRules(null);})
                .setPositiveButton("日期正确",(d,w)->{busy=false;checked=true;save();draw();submit(sync);}).show();
            return;
        }
        busy=true;
        a.action(json("action",sync?"sync":"export","monday",monday.toString(),"ids",ids,"times",times,"reminder",minutes));
    }
    private void option(LinearLayout box,String name,String value,int color,Runnable onTap){
        if(box.getChildCount()>0)divide(box);
        LinearLayout r=row();r.setPadding(0,dp(8),0,dp(8));r.setMinimumHeight(dp(60));
        if(stage==0){
            String symbol=name.equals("首周周一")?"calendar":name.equals("作息时间")?"time":"bell";
            int tint=symbol.equals("calendar")?accent:symbol.equals("time")?(dark?0xfff2bd79:0xff8b4b22):(dark?0xffb3caff:0xff4a68aa);
            int fill=symbol.equals("calendar")?soft:symbol.equals("time")?(dark?0xff422e1d:0xffffefdb):(dark?0xff233550:0xffe9effd);
            FrameLayout badge=new FrameLayout(a);badge.setBackground(shape(fill,11));
            badge.addView(new Glyph(a,symbol,tint),new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
            r.addView(badge,dp(34),dp(34));gap(r,12);
        }
        int available=contentWidth()-dp(30+7+15+(stage==0?46:0));
        labelAndValue(r,text(name,15,color,false),value.isEmpty()?null:text(value,14,muted,false),available);
        gap(r,7);
        r.addView(new Glyph(a,"next",subtext),dp(15),dp(15));
        tap(r,onTap);box.addView(r);
    }
    private String alert(int m){return m<0?"不提醒":"提前 "+m+" 分钟";}
    private void reminders(){
        int[] mins={-1,5,10,15,20,30,60};String[] items=new String[mins.length];int chosen=-1;
        for(int j=0;j<mins.length;j++){items[j]=alert(mins[j]);if(minutes==mins[j])chosen=j;}
        new AlertDialog.Builder(a).setTitle("新课程提前多久提醒？").setSingleChoiceItems(items,chosen,(d,i)->{
            minutes=mins[i];save();d.dismiss();redraw();
            if(stage==2)say("已保存。已有课程的提醒保持不变");
        }).setNegativeButton("取消",null).show();
    }
    boolean canPrompt(){return !restoring&&!busy&&(stage==0||stage==2);}
    void updateReady(){if(stage==2)redraw();}
    private void settings(){
        title("手机日历",null,null);LinearLayout dates=surface();
        option(dates,"新课程提醒",alert(minutes),ink,this::reminders);
        option(dates,"更新已有课程的提醒",alert(minutes),ink,()->{
            busy=true;a.reviewAlerts(monday,minutes);
        });
        option(dates,"查看已写入的课程",a.calendarAccess()?"":"需要日历权限",ink,()->{
            busy=true;a.action(json("action","viewCalendar"));
        });
        option(dates,"打开手机日历","",ink,()->a.action(json("action","calendar")));
        option(dates,"从日历移除本学期课程","",red,()->{busy=true;a.action(json("action","remove","monday",monday.toString()));});
        hint("新课程提醒也用于导出的日历文件。要修改已有课程，请点「更新已有课程的提醒」。\n\n移除范围仅限 "+monday+" 开始的学期内，由本应用写入「"+CalendarStore.LABEL+"」的课程。手动日程会保留。");
        title("应用更新",null,null);LinearLayout release=surface();
        UpdateController updates=a.updates;
        option(release,"检查更新",updates.current+(updates.debug?" · 开发版 "+updates.build:""),accent,()->updates.check(false));
        if(!updates.debug)option(release,"自动检查更新",updates.enabled()?"每天一次":"关闭",ink,updates::toggle);
        if(!updates.cached().isEmpty())option(release,"安装已下载更新",updates.cached(),accent,updates::install);
        hint("从 GitHub 获取版本信息，确认后在应用内下载。检查更新不会上传个人课表。");
        title("教务与隐私",null,null);LinearLayout prefs=surface();
        if(!a.greetingName().isEmpty())option(prefs,"清除首页姓名","",ink,()->a.action(json("action","forgetName")));
        option(prefs,"清除教务登录状态","",ink,()->{busy=true;a.action(json("action","forget"));});
        option(prefs,"恢复默认上课时间","",ink,()->new AlertDialog.Builder(a).setTitle("恢复默认上课时间？")
            .setMessage("清除冬令时和夏令时的自定义时间，保留切换日期。已写入的日历不会自动更新。")
            .setNegativeButton("取消",null).setPositiveButton("恢复",(d,w)->{clocks=new JSONObject();save();say("已恢复默认上课时间");}).show());
        if(data!=null||archived!=null||a.hasCopy())option(prefs,"清除本机课表","",red,()->new AlertDialog.Builder(a)
            .setTitle("清除本机课表？").setMessage("将删除课表、勾选和单次课程修改。单独添加的提醒及已写入手机日历的日程会保留。")
            .setNegativeButton("取消",null).setPositiveButton("清除课表",(d,w)->{clearDraft();go(0);a.refreshHome();}).show());
        hint("最近读取的课表、勾选和欢迎语姓名保存在本机。不会保存学号。清除本机课表不影响手机日历。\n\nAHNU-class "+updates.current+"  ·  BLIZZARD311  ·  非校方应用\n校园摄影  /  Blizzard311");
    }
    private String place(Schedule.Row r){
        Planner.Entry e=plan.byKey.get(r.id);
        return e==null?r.lesson.campus+" "+r.lesson.room:e.item.place;
    }
    private void courses(){
        Schedule s=catalog();
        if(s==null){
            hint("从教务系统读取一次，就能离线查看整学期课程、网课和免听课。");
            primary("从教务系统导入","import",()->openPortal(false));
        }else{
            for(String w:s.warnings)warning(w);
            title(semester(),s.courses.size()+" 门",null);
            LinearLayout box=surface();long now=System.currentTimeMillis();
            for(AhnuCourseParser.Course c:s.courses){
                if(box.getChildCount()>0)divide(box);
                LinearLayout r=row();r.setMinimumHeight(dp(66));r.setPadding(0,dp(12),0,dp(12));
                LinearLayout labels=col();grow(r,labels);
                labels.addView(text(c.title,15,ink,true));space(labels,5);
                int remaining=0;Planner.Entry next=null;
                for(Planner.Entry e:plan.entries)if(e.row!=null&&e.row.course==c&&e.item.end>now){
                    if(next==null)next=e;
                    remaining++;
                }
                String caption=c.unscheduled()?(c.online?"没有固定课次":"暂无排课 · 授课形式未确认"):c.exempt?"免听课仅供查看":next==null?
                    "共 "+c.lessons.size()+" 次课":md(next.item.date)+"  "+Agenda.clock(next.item.start)+"  ·  "+next.item.place;
                labels.addView(text(caption,12,muted,false));
                courseBadges(r,c);
                if(!c.exempt){
                    gap(r,5);
                    r.addView(c.online?tag("网课",accent,soft):c.unscheduled()?tag("待排",muted,soft):next==null?tag("已结课",sage,leaf):tag("余 "+remaining+" 次",clay,apricot));
                }
                gap(r,5);r.addView(new Glyph(a,"next",subtext),dp(16),dp(16));box.addView(r);tap(r,()->courseInfo(c));
            }
        }
        manualList();
    }
    private void manualList(){
        List<Planner.Entry> manual=new ArrayList<>();
        for(Planner.Entry e:plan.entries)if(e.row==null||e.edit!=null)manual.add(e);
        title("手动安排","添加提醒",this::addItem);
        if(manual.isEmpty()){hint("补课、考试、临时换教室和单独设置过提醒的课次会显示在这里。");return;}
        LinearLayout box=surface();
        long now=System.currentTimeMillis();
        for(int pass=0;pass<=1;pass++)for(int j=0;j<manual.size();j++){
            Planner.Entry e=manual.get(pass==0?j:manual.size()-1-j);
            boolean past=e.item.end<=now;
            if((pass==1)!=past)continue;
            String lead=e.before>=0&&e.reminder()<=now?"提醒时间已过":PlanEditor.lead(e.before);
            lineItem(box,e.item.title,md(e.item.date)+"  "+Agenda.clock(e.item.start)+"  ·  "+(past?"已结束":lead),
                e.type.equals(Planner.CLASS)?"单次":e.type,past?muted:clay,past?bg:apricot,()->showEntry(e));
        }
    }
    private void lineItem(LinearLayout parent,String title,String subtitle,String marker,int tone,int fill,Runnable action){
        if(parent.getChildCount()>0)divide(parent);
        LinearLayout r=row();r.setPadding(0,dp(13),0,dp(13));r.setMinimumHeight(dp(62));
        TextView heading=text(title,15,ink,true),badge=tag(marker,tone,fill);
        LinearLayout info=col();grow(r,info);info.addView(heading);space(info,5);
        info.addView(text(subtitle,12,muted,false));
        int available=contentWidth()-dp(30+6+4+15)-badge.getPaddingLeft()-badge.getPaddingRight();
        if(heading.getPaint().measureText(title)+badge.getPaint().measureText(marker)>available){
            space(info,7);info.addView(badge,-2,-2);
        }else{
            gap(r,6);r.addView(badge);
        }
        gap(r,4);r.addView(new Glyph(a,"next",subtext),dp(15),dp(15));
        tap(r,action);parent.addView(r);
    }
    private void addItem(){
        String[] choices={Planner.MAKEUP,Planner.ROOM,Planner.MID,Planner.FINAL,Planner.NOTE,"系统闹钟"};
        new AlertDialog.Builder(a).setTitle("添加提醒").setItems(choices,(d,i)->{
            if(i==choices.length-1){SystemAlarm.pick(a);return;}
            if(i==1){
                List<AhnuCourseParser.Course> courses=new ArrayList<>();List<String> labels=new ArrayList<>();
                if(catalog()!=null)for(AhnuCourseParser.Course c:catalog().courses)if(c.selectable()){
                    courses.add(c);labels.add(c.title);
                }
                if(courses.isEmpty()){say("先导入有固定排课的课程，才能为某次课更换教室");return;}
                new AlertDialog.Builder(a).setTitle("哪门课换教室？").setItems(labels.toArray(new String[0]),
                    (dlg,n)->chooseLesson(courses.get(n))).setNegativeButton("取消",null).show();
            }else new PlanEditor(this,null,choices[i],chosenDay(),"").show();
        }).setNegativeButton("取消",null).show();
    }
    private void chooseLesson(AhnuCourseParser.Course course){
        List<Planner.Entry> choices=new ArrayList<>();List<String> labels=new ArrayList<>();
        long now=System.currentTimeMillis();
        for(int pass=0;pass<=1;pass++)for(Planner.Entry e:plan.entries){
            if(e.row==null||e.row.course!=course)continue;
            boolean past=e.item.end<=now;
            if((pass==1)!=past)continue;
            choices.add(e);
            labels.add(md(e.item.date)+"  "+weekday(e.item.date)+"  "+Agenda.clock(e.item.start)+"\n"+e.item.place+(past?"  ·  已结束":""));
        }
        new AlertDialog.Builder(a).setTitle("选择课次 · "+course.title).setItems(labels.toArray(new String[0]),(d,n)->edit(choices.get(n)))
            .setNegativeButton("取消",null).show();
    }
    private void edit(Planner.Entry e){
        new PlanEditor(this,e,e.type,e.item.date,e.item.title).show();
    }
    void itemChanged(LocalDate day){
        if(stage==0){viewing=day;draw();}else redraw();
        a.rearm();
    }
    Planner.Entry manualEntry(String key){return plan.byKey.get(key);}
    private void showEntry(Planner.Entry e){
        Agenda.Item item=e.item;
        boolean manual=e.row==null;
        String detail=item.date+"  "+weekday(item.date)+"   "+Agenda.clock(item.start)+"–"+Agenda.clock(item.end)
            +(item.place.isEmpty()?"":"\n"+item.place)+(item.description.isEmpty()?"":"\n"+item.description)
            +"\n\nAHNU-class 提醒  ·  "+PlanEditor.lead(e.before);
        if(e.before>=0)detail+="\n"+stamp(e.reminder())+(!Alerts.enabled(a,manual?Alerts.MANUAL:Alerts.LESSON)?"  ·  通知未开启":"");
        Agenda.Item other=overlap(e.key,item.start,item.end);
        if(!e.type.equals(Planner.NOTE)&&other!=null)detail+="\n与「"+other.title+"」时间重叠";
        if(e.type.equals(Planner.ROOM))detail+="\n原教室  ·  "+e.row.lesson.campus+" "+e.row.lesson.room;
        AlertDialog.Builder dialog=new AlertDialog.Builder(a).setTitle(e.type+" · "+item.title).setMessage(detail)
            .setPositiveButton(manual?"编辑":"换教室与提醒",(d,w)->edit(e));
        long at=e.reminder()>System.currentTimeMillis()?e.reminder():item.start;
        if(at>System.currentTimeMillis()){
            TextView set=systemClockAction(at,"另设系统闹钟",e.type+" · "+item.title,false);
            dialog.setView(set);
        }
        if(e.edit!=null)dialog.setNegativeButton(manual?"删除":"恢复原课次",(d,w)->new AlertDialog.Builder(a)
            .setTitle(manual?"删除这项安排？":"恢复原课次？")
            .setMessage(manual?"将取消应用内对应的提醒。已写入手机日历的记录需在日历中单独删除。":"本次地点、备注和提醒将恢复为课表默认值。")
            .setNegativeButton("取消",null).setPositiveButton("确定",(dd,ww)->{
                PlannerStore.remove(a,e.key);itemChanged(item.date);
            }).show());
        else dialog.setNegativeButton("关闭",null);
        if(manual)dialog.setNeutralButton("添加到日历",(d,w)->a.addToCalendar(e));
        else dialog.setNeutralButton("另加补课",(d,w)->new PlanEditor(this,null,Planner.MAKEUP,item.date,item.title).show());
        dialog.show();
    }
    void permissionsChanged(){if((stage==2||stage==5||stage==6)&&!restoring)redraw();}
    boolean notificationDay(long at){
        if(restoring||busy)return false;
        LocalDate date=Agenda.day(at);
        if(plan!=null&&!plan.agenda.on(date).isEmpty()){viewing=date;go(0);}
        return true;
    }
    boolean wakeRequested(){
        if(PlannerStore.systemClock(a))return false;
        Planner.Settings s=PlannerStore.settings(a);
        return !"off".equals(s.morning)||!"off".equals(s.afternoon);
    }
    private String stamp(long at){
        LocalDate day=Agenda.day(at);LocalDate today=LocalDate.now(Schedule.CHINA);
        return (day.equals(today)?"今天":day.equals(today.plusDays(1))?"明天":md(day))+" "+Agenda.clock(at);
    }
    private void reminderSettingsNotice(String channel,boolean saved){
        Alerts.ModeStatus status=Alerts.modeStatus(a,channel);
        new AlertDialog.Builder(a).setTitle(saved?"设置已保存，需调整系统通知":"需要核对系统通知")
            .setMessage(status.detail()+"\n\n系统控制该通知类别的声音、振动和重要性。请前往系统设置核对；返回后会刷新。实际响铃还受通知权限、手机音量和勿扰模式影响。")
            .setPositiveButton("前往系统设置",(d,w)->a.openNotificationSettings(channel))
            .setNegativeButton("稍后",null).show();
    }
    private void testReminderMode(String channel){
        Alerts.ModeStatus status=Alerts.modeStatus(a,channel);
        if(!status.canNotify()){reminderSettingsNotice(channel,false);return;}
        try{
            Alerts.test(a,channel);
            say("测试通知已发送。"+status.systemState()+"；实际声音和振动仍受手机设置影响。");
        }catch(SecurityException|IllegalArgumentException e){reminderSettingsNotice(channel,false);}
    }
    private void reminderMode(String channel){
        String title=channel.equals(Alerts.MANUAL)?"手动提醒方式":"课程提醒方式";
        new AlertDialog.Builder(a).setTitle(title)
            .setSingleChoiceItems(Alerts.MODES,Alerts.requestedMode(a,channel),(d,index)->{
                boolean saved=Alerts.setMode(a,channel,index);
                redraw();
                if(!saved){d.dismiss();say("设置保存未完成，请重试");return;}
                Alerts.ModeStatus status=Alerts.modeStatus(a,channel);
                if(status.needsSettings()){d.dismiss();reminderSettingsNotice(channel,true);}
                else say("已保存为「"+status.choice()+"」"+(status.doNotDisturb&&index!=3?"，当前勿扰可能影响响铃或振动":""));
            })
            .setPositiveButton("发送测试",(d,w)->testReminderMode(channel))
            .setNeutralButton("系统设置",(d,w)->a.openNotificationSettings(channel))
            .setNegativeButton("完成",null).show();
    }
    private String notificationHint(){
        String normal="手动提醒包括补课、考试和其他提醒。选择方式后可直接发送测试通知。";
        try{
            int filter=a.getSystemService(NotificationManager.class).getCurrentInterruptionFilter();
            if(filter==NotificationManager.INTERRUPTION_FILTER_NONE||filter==NotificationManager.INTERRUPTION_FILTER_ALARMS||
                filter==NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                return "手机已开启勿扰，通知声音和振动可能受限。请核对勿扰设置后发送测试通知。";
            android.media.AudioManager audio=a.getSystemService(android.media.AudioManager.class);
            if(audio!=null&&(audio.getRingerMode()!=android.media.AudioManager.RINGER_MODE_NORMAL||
                audio.getStreamVolume(android.media.AudioManager.STREAM_NOTIFICATION)==0))
                return "手机处于静音或振动模式，或通知音量为零。请调整手机声音设置后发送测试通知。";
        }catch(SecurityException ignored){}
        return normal;
    }
    private void systemClockCard(){
        LinearLayout clock=col();
        GradientDrawable blue=shape(mainButton(),22);
        blue.setColors(dark?new int[]{0xff253e68,0xff304e7d}:new int[]{0xff254a8a,0xff3969b8});
        blue.setOrientation(GradientDrawable.Orientation.TL_BR);
        clock.setBackground(blue);
        clock.setPadding(dp(16),dp(6),dp(16),dp(15));
        body.addView(clock,-1,-2);
        LinearLayout heading=row();clock.addView(heading);
        heading.addView(new Glyph(a,"alarm",WHITE),dp(23),dp(23));gap(heading,9);
        grow(heading,fitTitle(text("手机时钟",17,WHITE,true)));
        TextView open=button("打开时钟",14,0xffe6efff,0,()->SystemAlarm.open(a,clock));
        open.setPadding(dp(8),0,dp(2),0);heading.addView(open);
        AlarmManager.AlarmClockInfo next=SystemAlarm.next(a);
        if(next!=null&&next.getTriggerTime()>shownAt){
            ZonedDateTime at=Instant.ofEpochMilli(next.getTriggerTime()).atZone(ZoneId.systemDefault());
            boolean own=next.getShowIntent()!=null&&a.getPackageName().equals(next.getShowIntent().getCreatorPackage());
            LinearLayout details=row();
            TextView clockTime=text(at.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA)),30,WHITE,true);
            details.addView(clockTime);gap(details,12);
            grow(details,text((own?"应用下次响铃":"设备下次闹钟")+"\n"+SystemAlarm.day(at),12,0xffe6efff,false));
            clock.addView(details);
            nextRefresh=Math.min(nextRefresh,next.getTriggerTime());
        }else clock.addView(text("自选时间，由手机时钟响铃。",13,0xffe6efff,false));
        space(clock,12);
        clock.addView(button("设系统闹钟",16,0xff244e91,WHITE,()->SystemAlarm.pick(a)),-1,-2);
    }
    private void wakeOptions(long now,boolean ring,boolean exact){
        boolean system=PlannerStore.systemClock(a);
        boolean chosen=PlannerStore.hasClockChoice(a);
        if(system||!chosen)title("课表闹钟",null,null);
        else title("课表闹钟",WakeService.ringing?"关闭闹钟":"试听 5 秒",()->{
            if(WakeService.ringing){a.stopService(new android.content.Intent(a,WakeService.class));redraw();return;}
            if(!Alerts.enabled(a,Alerts.WAKE)){a.checkAlerts(true);return;}
            a.startForegroundService(new android.content.Intent(a,WakeService.class).setAction(WakeService.SAMPLE));
            panel.postDelayed(this::permissionsChanged,800);
            panel.postDelayed(this::permissionsChanged,5500);
        });
        LinearLayout wakes=surface();
        option(wakes,"响铃方式",!chosen?"启用时选择":system?"系统时钟":"应用自动响铃",ink,()->chooseClock(null));
        for(int part=1;part<=2;part++){
            boolean am=part==1;
            String mode=am?preferences.morning:preferences.afternoon;
            String next=am?"跟随上午第一堂课":"跟随下午第一堂课";
            Planner.Signal target=null;
            if(!"off".equals(mode)){
                next=!system&&(!ring||!exact)?"未授权，暂不响铃":"暂无未来符合条件的课，请先导入课表或添加补课/考试";
                if(system||ring&&exact){
                    target=nextWake(part,now);
                    if(target!=null)next=(system?(PlannerStore.clockRequestWasSent(a,target.at)?"请在时钟里核对 ":"建议 "):"下次 ")
                        +stamp(target.at)+"  ·  "+target.entry.item.title;
                }
            }
            lineItem(wakes,am?"早起闹钟":"午休闹钟",next,wakeLabel(mode),am?accent:clay,am?soft:apricot,()->wakePicker(am,mode));
            if(system&&target!=null){
                Planner.Signal s=target;
                wakes.addView(systemClockAction(s.at,"在系统时钟设置",s.label()+" · "+s.entry.item.title,true),-1,-2);
                space(wakes,12);
            }
        }
        hint(!chosen?"选择早起或午休时间，再选由手机时钟或应用响铃。":
            system?"应用响铃已停用。建议时间需在手机时钟里逐次确认，改期或关闭也在时钟里操作。":
            !PlannerStore.hasExplicitClockChoice(a)?"沿用旧版应用响铃。下次修改时，请选择由手机时钟或应用响铃。":
            "应用会根据课表自动排期。若希望手机时钟响铃，请更改「响铃方式」。");
    }
    private void reminderPage(){
        long now=System.currentTimeMillis();
        Alerts.channels(a);
        boolean lessonEnabled=Alerts.enabled(a,Alerts.LESSON),manualEnabled=Alerts.enabled(a,Alerts.MANUAL);
        boolean ring=Alerts.enabled(a,Alerts.WAKE),exact=Alerts.exact(a);
        systemClockCard();
        wakeOptions(now,ring,exact);
        boolean wake=wakeRequested(),lesson=preferences.before>=0,manual=false;
        for(Planner.Signal s:plan.notifications)if(s.at>now){
            if(s.entry.row==null)manual=true;else lesson=true;
        }
        boolean noLesson=lesson&&!lessonEnabled,noManual=manual&&!manualEnabled,noWake=wake&&!ring;
        boolean needsExact=!exact&&(wake||lesson||manual);
        if(noLesson||noManual||noWake||needsExact){
            LinearLayout access=surface();
            if(noWake)lineItem(access,"起床闹钟通知未开启","开启后才能接收和关闭响铃","去开启",clay,apricot,()->a.openNotificationSettings(Alerts.WAKE));
            if(needsExact)lineItem(access,"闹钟和提醒权限",wake?"未开启，起床闹钟暂不响铃":"普通通知可能延后","去开启",clay,apricot,()->a.openPermission(true));
            if(noLesson)lineItem(access,"课程通知未开启","课程提醒暂不会送达","去开启",clay,apricot,()->a.openNotificationSettings(Alerts.LESSON));
            if(noManual)lineItem(access,"手动提醒通知未开启","补课、考试及手动提醒暂不会送达","去开启",clay,apricot,()->a.openNotificationSettings(Alerts.MANUAL));
        }
        title("普通通知",null,null);
        LinearLayout course=surface();
        modeRow(course,"手动提醒方式",Alerts.MANUAL);
        lineItem(course,"课前提醒","教务课表中的每次课",PlanEditor.lead(preferences.before),sage,leaf,
            ()->PlanEditor.choose(a,preferences.before,false,m->{
                PlannerStore.before(a,m);redraw();if(m>=0)a.checkAlerts(false);
            }));
        modeRow(course,"课程提醒方式",Alerts.LESSON);
        hint(notificationHint());
        List<Planner.Signal> upcoming=new ArrayList<>();
        for(Planner.Signal s:plan.notifications)if(s.at>now)upcoming.add(s);
        if(!upcoming.isEmpty()){
            title("接下来的提醒",upcoming.size()+" 项",null);
            LinearLayout alarms=surface();
            for(Planner.Signal s:upcoming.subList(0,Math.min(3,upcoming.size()))){
                Planner.Entry e=s.entry;
                boolean on=e.row==null?manualEnabled:lessonEnabled;
                lineItem(alarms,e.item.title,stamp(s.at)+"  ·  "+PlanEditor.lead(e.before)+(on?"":"  ·  通知未开启"),s.label(),sage,leaf,()->showEntry(e));
            }
            if(upcoming.size()>3)alarms.addView(button("查看全部 "+upcoming.size()+" 项提醒",14,accent,0,()->{
                String[] names=new String[upcoming.size()];
                for(int j=0;j<names.length;j++){
                    Planner.Signal s=upcoming.get(j);
                    names[j]=stamp(s.at)+"   "+s.label()+"\n"+s.entry.item.title;
                }
                new AlertDialog.Builder(a).setTitle("全部提醒").setItems(names,(d,w)->showEntry(upcoming.get(w).entry)).show();
            }),-1,-2);
        }
        manualList();
        hint("AHNU-class 使用北京时间。若已在手机日历设置提醒，可以只保留一处，避免重复通知。");
    }
    private void modeRow(LinearLayout parent,String title,String channel){
        Alerts.ModeStatus status=Alerts.modeStatus(a,channel);
        lineItem(parent,title,status.systemState(),"已选 "+status.choice(),
            status.needsSettings()?clay:sage,status.needsSettings()?apricot:leaf,()->reminderMode(channel));
    }
    private TextView systemClockAction(long at,String directLabel,String alarmLabel,boolean wake){
        long now=System.currentTimeMillis();ZoneId zone=ZoneId.systemDefault();
        boolean direct=Planner.nextClockOccurrence(at,now,zone);
        String label=direct&&PlannerStore.clockRequestWasSent(a,at)?"核对或重试系统闹钟":directLabel;
        return button(SystemAlarm.actionCaption(at,now,zone,label),14,accent,soft,()->{
            if(wake)SystemAlarm.confirmWake(a,at,alarmLabel);else SystemAlarm.confirm(a,at,alarmLabel);
        });
    }
    private Planner.Signal nextWake(int part,long now){
        for(Planner.Signal s:plan.wakes)if(s.at>now&&s.entry.part()==part)return s;
        return null;
    }
    private void offerWake(Planner.Signal signal){
        if(signal==null){
            new AlertDialog.Builder(a).setTitle("还没有下一次上课时间")
                .setMessage("导入课表或添加未来的补课、考试后会给出建议时间。现在也可以自选一次性闹钟。")
                .setPositiveButton("打开时钟",(d,w)->SystemAlarm.open(a,scroll))
                .setNeutralButton("自选时间",(d,w)->SystemAlarm.pick(a))
                .setNegativeButton("稍后",null).show();
            return;
        }
        SystemAlarm.confirmWake(a,signal.at,signal.label()+" · "+signal.entry.item.title);
    }
    private void offerNativeWakes(){
        if("off".equals(preferences.morning)&&"off".equals(preferences.afternoon)){
            SystemAlarm.pick(a);return;
        }
        long now=System.currentTimeMillis();
        Planner.Signal morning=nextWake(1,now),afternoon=nextWake(2,now);
        if(morning==null||afternoon==null){offerWake(morning==null?afternoon:morning);return;}
        Planner.Signal[] choices={morning,afternoon};
        String[] labels={morning.label()+" · "+stamp(morning.at),afternoon.label()+" · "+stamp(afternoon.at)};
        new AlertDialog.Builder(a).setTitle("应用响铃已关闭，先设置哪一次？")
            .setItems(labels,(d,i)->offerWake(choices[i]))
            .setNegativeButton("稍后",(d,w)->say("应用自动响铃仍关闭；可从响铃方式中切回"))
            .setOnCancelListener(d->say("应用自动响铃仍关闭；可从响铃方式中切回")).show();
    }
    private String wakeLabel(String s){return s.equals("off")?"关闭":s.contains(":")?"固定 "+s:PlanEditor.lead(Integer.parseInt(s));}
    void offerAppWakeMode(){offerAppWakeMode(null);}
    private void offerAppWakeMode(Runnable afterChoice){
        if(!PlannerStore.systemClock(a))return;
        new AlertDialog.Builder(a).setTitle("切回应用自动响铃？")
            .setMessage("手机时钟中的闹钟不会由 AHNU-class 删除。请先核对并关闭可能重复的系统闹钟，再开启应用自动响铃。")
            .setNegativeButton("取消",null)
            .setNeutralButton("去核对",(d,w)->SystemAlarm.open(a,scroll))
            .setPositiveButton("确认切换",(d,w)->{
                PlannerStore.systemClock(a,false);
                if(afterChoice!=null)afterChoice.run();
                else{redraw();if(wakeRequested())a.checkAlerts(true);}
            }).show();
    }
    private void chooseClock(Runnable afterChoice){
        boolean system=PlannerStore.systemClock(a);
        // Keep legacy schedules working until the student actively chooses a mode.
        int index=PlannerStore.hasExplicitClockChoice(a)?(system?0:1):-1;
        new AlertDialog.Builder(a).setTitle("起床闹钟的响铃方式")
            .setSingleChoiceItems(new String[]{"系统时钟 · 去时钟确认保存","应用自动响铃 · 不写入手机时钟"},index,(d,i)->{
                d.dismiss();
                if(system&&i==1){offerAppWakeMode(afterChoice);return;}
                if(index!=i)PlannerStore.systemClock(a,i==0);
                if(afterChoice!=null){afterChoice.run();return;}
                redraw();
                if(i==0)offerNativeWakes();
                else if(wakeRequested())a.checkAlerts(true);
            }).setNegativeButton("取消",null).show();
    }
    private void wakePicker(boolean am,String mode){
        String[] values={"off","15","30","45","60","90","120","custom","fixed"};
        String[] labels=new String[values.length];int chosen=-1;
        for(int i=0;i<values.length;i++){
            String v=values[i];labels[i]=v.equals("fixed")?"固定时刻…":v.equals("custom")?"自定义提前分钟…":wakeLabel(v);
            if(v.equals(mode)||mode.contains(":")&&v.equals("fixed"))chosen=i;
        }
        new AlertDialog.Builder(a).setTitle((am?"早起闹钟":"午休闹钟")+
            (PlannerStore.hasExplicitClockChoice(a)?PlannerStore.systemClock(a)?"（系统时钟）":"（应用响铃）":"")).setSingleChoiceItems(labels,chosen,(d,w)->{
            d.dismiss();
            if(values[w].equals("fixed")){
                LocalTime t=mode.contains(":")?LocalTime.parse(mode):LocalTime.of(am?7:13,30);
                new TimePickerDialog(a,(v,h,m)->{
                    if(am&&h>=12||!am&&(h<12||h>18)){say(am?"请选择中午 12 点前的时刻":"请选择 12:00 至 18:59 的时刻");return;}
                    setWake(am,LocalTime.of(h,m).toString());
                },t.getHour(),t.getMinute(),true).show();
            }else if(values[w].equals("custom")){
                NumberPicker n=new NumberPicker(a);n.setMinValue(1);n.setMaxValue(180);
                n.setValue(mode.matches("[0-9]+")?Integer.parseInt(mode):40);
                new AlertDialog.Builder(a).setTitle("提前多少分钟？").setView(n).setNegativeButton("取消",null)
                    .setPositiveButton("确定",(dd,ww)->{n.clearFocus();setWake(am,Integer.toString(n.getValue()));}).show();
            }else setWake(am,values[w]);
        }).setNegativeButton("取消",null).show();
    }
    private void setWake(boolean am,String mode){
        if(!mode.equals("off")&&!PlannerStore.hasExplicitClockChoice(a)){
            chooseClock(()->setWake(am,mode));return;
        }
        PlannerStore.wake(a,am,mode);redraw();
        if(PlannerStore.systemClock(a)){
            if(mode.equals("off"))say("已关闭建议。已设置的系统闹钟需在手机时钟中关闭。");
            else offerWake(nextWake(am?1:2,System.currentTimeMillis()));
        }else if(!mode.equals("off"))a.checkAlerts(true);
    }
}
