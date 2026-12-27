package ahnu.timetable;

import android.app.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.util.UUID;
import java.util.function.IntConsumer;

/** Standalone entries and one-off changes share the reminder picker. Course rows are never mutated. */
final class PlanEditor {
    private final MainActivity a;
    private final NativeScreen ui;
    private final Planner.Entry entry;
    private final String kind;
    private final boolean bound;
    private final LinearLayout form;
    private final EditText title,room,note;
    private LocalDate date;
    private LocalTime start,end;
    private int minutes;
    private final TextView before;
    private CheckBox calendar;
    private TextView dateButton,from,to;
    private int dp(int n){return Math.round(n*a.getResources().getDisplayMetrics().density);}
    static String lead(int value){
        if(value==Planner.FOLLOW)return "跟随课前提醒";
        if(value<0)return "不提醒";
        if(value==0)return "开始时";
        if(value==1440)return "提前 1 天";
        return value%60==0?"提前 "+(value/60)+" 小时":"提前 "+value+" 分钟";
    }
    static void choose(MainActivity a,int selected,boolean follow,IntConsumer chosen){
        int[] values=follow?new int[]{-2,-1,0,5,10,15,20,30,45,60,90,120,1440}:new int[]{-1,0,5,10,15,20,30,45,60,90,120,1440};
        String[] labels=new String[values.length];int index=-1;
        for(int j=0;j<values.length;j++){labels[j]=lead(values[j]);if(selected==values[j])index=j;}
        new AlertDialog.Builder(a).setTitle("什么时候提醒？").setSingleChoiceItems(labels,index,(d,w)->{
            d.dismiss();chosen.accept(values[w]);
        }).setNegativeButton("取消",null).show();
    }
    private TextView label(String text){
        TextView view=new TextView(a);view.setText(text);view.setTextColor(ui.muted);view.setTextSize(13);
        view.setPadding(dp(2),dp(12),0,dp(6));form.addView(view);return view;
    }
    private EditText field(String hint,String value,int max){
        EditText field=new EditText(a);field.setTextSize(16);field.setHint(hint);field.setText(value);
        field.setTextColor(ui.ink);field.setHintTextColor(ui.muted);field.setSingleLine(max<=100);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setMinHeight(dp(48));form.addView(field,-1,-2);return field;
    }
    private TextView button(Runnable action){
        TextView button=new TextView(a);button.setTextColor(ui.accent);button.setTextSize(15);
        button.setGravity(Gravity.CENTER);button.setMinHeight(dp(48));button.setPadding(dp(6),dp(6),dp(6),dp(6));
        GradientDrawable fill=new GradientDrawable();fill.setColor(ui.soft);fill.setCornerRadius(dp(13));
        button.setBackground(fill);button.setOnClickListener(v->action.run());return button;
    }
    private void update(){
        if(!bound){
            dateButton.setText(a.getString(R.string.event_date,date,"一二三四五六日".charAt(date.getDayOfWeek().getValue()-1)));
            from.setText(start.toString());to.setText(end.toString());
        }
        before.setText(lead(minutes));
    }
    private void time(boolean first){
        LocalTime t=first?start:end;
        new TimePickerDialog(a,(v,h,m)->{
            LocalTime value=LocalTime.of(h,m);
            if(first){
                long duration=Duration.between(start,end).toMinutes();
                start=value;
                int limit=1439-start.getHour()*60-start.getMinute();
                end=start.plusMinutes(Math.min(limit,Math.max(1,duration)));
            }else end=value;
            update();
        },t.getHour(),t.getMinute(),true).show();
    }
    PlanEditor(NativeScreen ui,Planner.Entry entry,String kind,LocalDate initial,String initialName){
        this.ui=ui;this.a=ui.a;this.kind=kind;this.entry=entry;bound=entry!=null&&entry.row!=null;
        boolean exam=kind.equals(Planner.MID)||kind.equals(Planner.FINAL);
        LocalDateTime now=LocalDateTime.now(Schedule.CHINA);
        date=initial;
        start=LocalTime.of(9,0);
        if(date.equals(now.toLocalDate())&&now.toLocalTime().isAfter(LocalTime.of(8,0))){
            LocalDateTime next=now.plusMinutes(90).withSecond(0).withNano(0);
            next=next.plusMinutes((5-next.getMinute()%5)%5);
            if(!next.toLocalDate().equals(now.toLocalDate())||next.getHour()>=22)date=now.toLocalDate().plusDays(1);
            else start=next.toLocalTime();
        }
        end=start.plusMinutes(exam?120:kind.equals(Planner.NOTE)?15:95);
        minutes=bound?Planner.FOLLOW:exam?60:15;
        if(entry!=null){
            date=entry.item.date;
            start=Instant.ofEpochMilli(entry.item.start).atZone(Schedule.CHINA).toLocalTime();
            end=Instant.ofEpochMilli(entry.item.end).atZone(Schedule.CHINA).toLocalTime();
            if(entry.edit!=null)minutes=entry.edit.minutes;
        }
        form=new LinearLayout(a);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(dp(23),dp(4),dp(23),dp(14));
        if(bound){
            title=null;
            label(entry.item.title+"\n"+date+"   "+start+" – "+end+"\n仅修改这一次课").setTextColor(ui.ink);
        }else{
            label(kind.equals(Planner.NOTE)?"提醒内容":"课程名称");
            title=field(kind.equals(Planner.NOTE)?"例如，提交报告":"例如，概率论与数理统计",entry==null?initialName:entry.item.title,70);
            label("日期与时间");
            dateButton=button(()->new DatePickerDialog(a,(v,y,m,d)->{date=LocalDate.of(y,m+1,d);update();},
                date.getYear(),date.getMonthValue()-1,date.getDayOfMonth()).show());form.addView(dateButton,-1,-2);
            LinearLayout times=new LinearLayout(a);times.setGravity(Gravity.CENTER);times.setPadding(0,dp(7),0,0);
            from=button(()->time(true));to=button(()->time(false));
            times.addView(from,new LinearLayout.LayoutParams(0,-2,1));
            TextView dash=new TextView(a);dash.setText("  至  ");dash.setTextColor(ui.muted);times.addView(dash);
            times.addView(to,new LinearLayout.LayoutParams(0,-2,1));form.addView(times);
        }
        label(bound?"本次上课地点":"地点（选填）");
        room=field("教室或考场",entry==null?"":entry.item.place,100);
        label("AHNU-class 提醒");
        before=button(()->choose(a,minutes,bound,value->{minutes=value;update();}));form.addView(before,-1,-2);
        label("备注（选填）");
        note=field("可记录座位号、携带物品等",entry==null||entry.edit==null?"":entry.edit.note,280);
        if(!bound){
            calendar=new CheckBox(a);
            calendar.setText("保存后添加到手机日历");
            calendar.setTextColor(ui.ink);
            form.addView(calendar,-1,-2);
            label("也可稍后在这项安排的详情里点「添加到日历」。");
        }
        update();
    }
    void show(){
        ScrollView scroll=new ScrollView(a);scroll.addView(form);
        AlertDialog d=new AlertDialog.Builder(a).setTitle(bound?"换教室与提醒":kind).setView(scroll)
            .setPositiveButton("保存",null).setNegativeButton("取消",null).create();
        d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=bound?entry.item.title:title.getText().toString().trim();
            if(name.isEmpty()){title.setError("请填写名称");title.requestFocus();return;}
            String place=room.getText().toString().trim();
            if(bound&&place.isEmpty()){room.setError("请填写教室");room.requestFocus();return;}
            if(date.getYear()<2000||date.getYear()>2100){Toast.makeText(a,"请选择 2000 至 2100 年间的日期",Toast.LENGTH_LONG).show();return;}
            if(!end.isAfter(start)){Toast.makeText(a,"结束时间需晚于开始时间，且在同一天",Toast.LENGTH_LONG).show();return;}
            long fromTime=Planner.millis(date,start),toTime=Planner.millis(date,end);
            String id=entry==null?"manual:"+UUID.randomUUID():entry.key;
            Agenda.Item conflict=ui.overlap(id,fromTime,toTime);
            Runnable save=()->save(d,id,name,place,fromTime,toTime);
            if(!bound&&!kind.equals(Planner.NOTE)&&conflict!=null&&
                (entry==null||entry.item.start!=fromTime||entry.item.end!=toTime)){
                Agenda.Item other=conflict;
                new AlertDialog.Builder(a).setTitle("时间有重叠")
                    .setMessage(other.title+"  "+Agenda.clock(other.start)+"–"+Agenda.clock(other.end)+"，仍要保留两项安排吗？")
                    .setNegativeButton("修改时间",null).setPositiveButton("仍然保存",(dialog,w)->save.run()).show();
            }else save.run();
        });
    }
    private void save(AlertDialog d,String id,String name,String place,long fromTime,long toTime){
            String original=bound?entry.row.lesson.campus+" "+entry.row.lesson.room:"";
            boolean moved=bound&&!place.equals(original);
            String memo=note.getText().toString().trim();
            if(bound&&!moved&&memo.isEmpty()&&minutes==Planner.FOLLOW)PlannerStore.remove(a,id);
            else PlannerStore.save(a,new Planner.Edit(id,bound?(moved?Planner.ROOM:Planner.CLASS):kind,name,
                    bound&&!moved?"":place,memo,fromTime,toTime,minutes));
            d.dismiss();ui.itemChanged(date);
            boolean past=minutes>=0&&fromTime-minutes*60000L<=System.currentTimeMillis();
            Toast.makeText(a,past?"已保存，提醒时间已过":"已保存到 AHNU-class",Toast.LENGTH_SHORT).show();
            boolean notify=minutes>=0&&!past;
            if(calendar!=null&&calendar.isChecked())a.offerSavedCalendar(id,notify);
            else if(notify)a.checkAlerts(false,!bound);
    }
}
