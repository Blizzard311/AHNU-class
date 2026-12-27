package ahnu.timetable;

import java.text.Normalizer;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.*;

/** 本地解析从安师大「全部课程」中读取的一整门课。输入不包含网页顶部的身份信息。 */
public final class AhnuCourseParser {
    private AhnuCourseParser() {}
    private static final String NUM = "([一二三四五六七八九十0-9]{1,3})";
    private static final String SEP = "[~∼〜—–-]";
    private static final String WEEK_RANGE="[0-9]{1,2}(?: *"+SEP+" *[0-9]{1,2})?";
    private static final String WEEK_DELIMITER="(?: *周)? *[,、] *";
    private static final String WEEKS=WEEK_RANGE+"(?:"+WEEK_DELIMITER+WEEK_RANGE+"){0,52}";
    // Punctuation can separate a class name from the first week. Only reject a
    // trailing fragment of a malformed list, not a delimiter after prose.
    private static final Pattern BROKEN_PREFIX=Pattern.compile(
        "(?:[0-9](?: *周)?|[,、/~∼〜—–-]) *[,、/~∼〜—–-] *$");
    private static final Pattern CODE = Pattern.compile("(?<![0-9])([0-9]{8})(?![0-9])");
    private static final Pattern PLANNED = Pattern.compile("已安排课时 *\\( *(\\d+) *\\)");
    private static final Pattern TOTAL = Pattern.compile("总课时 *\\( *(\\d+) *\\)");
    // 一条安排必须以“周次 + 星期 + 节次”开头。班级间的分号不是排课分隔标记。
    private static final Pattern SLOT = Pattern.compile(
        "(?<![0-9/~∼〜—–-])(" + WEEKS + ") *周 *" +
        "(?:\\(([单双])周?\\) *)?(?:周|星期) *([一二三四五六日天1-7]) *第? *" +
        NUM + " *节(?: *" + SEP + " *第? *" + NUM + " *节)?");
    private static final Pattern PLACE = Pattern.compile(
        "^([^ ;]{1,16}校区) +(.+?) +([^ ;]+)$");

    // A room number followed by 周老师 is not a teaching week. Only treat a
    // one- or two-digit number and 周 as a fragment with a real week boundary.
    private static final Pattern WEEK_FRAGMENT=Pattern.compile(
        "(?<![0-9])[0-9]{1,2} *周(?= *($|[;:,(0-9]|(?:周|星期) *[一二三四五六日天1-7]))");
    private static final String FLAG="(?:重修|免听)";
    private static final String FLAG_GROUP=FLAG+"(?:[\\s/、,·]*"+FLAG+")*";
    private static final String BAG="(?:\\("+FLAG_GROUP+"\\)|\\["+FLAG_GROUP+"\\]|【"+FLAG_GROUP+"】)";
    private static final Pattern FLAG_LINE=Pattern.compile("^(?:(?:课程)?(?:标签|标记)\\s*:\\s*)?(?:(?:"+BAG+"|"+FLAG+")[\\s/、,·]*)+$");
    private static final Pattern SUFFIX_FLAGS=Pattern.compile("(?:\\s*"+FLAG_GROUP+"|(?:\\s*"+BAG+")+)$");
    private static final Pattern BRACKET_FLAGS=Pattern.compile(BAG);

    static boolean flagLine(String value){return FLAG_LINE.matcher(value.trim()).matches();}
    public static final class Lesson {
        public final int week, first, last;
        public final LocalDate date;
        public final String campus, room, teacher;
        Lesson(int w, LocalDate d, int f, int l, String c, String r, String t) {
            week=w; date=d; first=f; last=l; campus=c; room=r; teacher=t;
        }
    }

    public static final class Course {
        public final String title, code;
        public final int totalHours, scheduledHours, segments;
        public final boolean exempt,retake,online;
        public final List<Lesson> lessons;
        Course(String name, String id, int total, int scheduled, int n,
                       boolean free, boolean repeat, boolean web, List<Lesson> rows) {
            title=name; code=id; totalHours=total; scheduledHours=scheduled; segments=n;
            exempt=free;retake=repeat;online=web; lessons=Collections.unmodifiableList(rows);
        }
        public boolean selectable(){return !exempt && !lessons.isEmpty();}
        public boolean unscheduled(){return lessons.isEmpty();}
        public String tags(){
            return (retake?"  ·  重修":"")+(exempt?"  ·  免听":"")+(online?"  ·  网课":unscheduled()?"  ·  待排":"");
        }
        public String hoursText(){
            if(unscheduled())return "总计 "+totalHours+" 课时";
            return totalHours==scheduledHours?scheduledHours+" 课时":
                "总课时 "+totalHours+"，已安排 "+scheduledHours;
        }
    }

    private static int hours(Pattern p, String s) {
        Matcher m=p.matcher(s);
        if (!m.find()) throw new IllegalArgumentException("缺少课时字段，请检查课程页面是否加载完成");
        int result=Integer.parseInt(m.group(1));
        if (m.find()) throw new IllegalArgumentException("一门课中出现多组课时，请检查课程分隔");
        return result;
    }

    private static int number(String s) {
        if (s.matches("[0-9]+")) return Integer.parseInt(s);
        int n=Arrays.asList("零","一","二","三","四","五","六","七","八","九","十",
                            "十一","十二","十三").indexOf(s);
        if (n<1) throw new IllegalArgumentException("无法识别节次 " + s);
        return n;
    }

    // Zero scheduled hours say nothing about the delivery mode. Only explicit
    // metadata such as the course type printed next to the course code counts.
    private static boolean explicitlyOnline(String body){
        String web="(?:网课|网络课程|线上课程|线上教学|网络教学)";
        return body.matches("^ *"+web+"(?: .*|$)")
                || Pattern.compile("(?:^| )(?:授课方式|教学方式|课程类型|课程性质|课程类别|学习方式) *: *"+web+"(?= |$)").matcher(body).find();
    }

    public static Course parse(String text, LocalDate monday) {
        if (monday.getDayOfWeek().getValue()!=1) throw new IllegalArgumentException("请提供第一教学周的周一");
        String normalized=Normalizer.normalize(text, Normalizer.Form.NFKC);
        StringBuilder kept=new StringBuilder(), labels=new StringBuilder();
        for(String line:normalized.split("\\R")){
            if(flagLine(line))labels.append(' ').append(line);
            else kept.append(line).append('\n');
        }
        String value=kept.toString().replaceAll("[\\s\\p{Z}\\u200B\\uFEFF]+"," ").trim();
        Matcher id=CODE.matcher(value);
        if (!id.find() || id.start()==0) throw new IllegalArgumentException("缺少课程名称或八位课程代码");
        String title=value.substring(0,id.start()).trim();
        Matcher suffix=SUFFIX_FLAGS.matcher(title);
        while(suffix.find()){
            labels.append(' ').append(suffix.group());
            title=title.substring(0,suffix.start()).trim();
            suffix=SUFFIX_FLAGS.matcher(title);
        }
        // A bracketed status badge in the schedule text must never become a room or teacher.
        Matcher bodyFlags=BRACKET_FLAGS.matcher(value.substring(id.end()));
        while(bodyFlags.find())labels.append(' ').append(bodyFlags.group());
        String s=value.substring(0,id.end())+BRACKET_FLAGS.matcher(value.substring(id.end())).replaceAll(" ");
        String status=labels.toString();
        boolean exempt=status.contains("免听"),retake=status.contains("重修");
        if (title.isEmpty()) throw new IllegalArgumentException("课程名为空");
        int total=hours(TOTAL,s);
        boolean stated=PLANNED.matcher(s).find();
        int planned=stated?hours(PLANNED,s):0;
        Matcher slot=SLOT.matcher(s);
        List<MatchResult> blocks=new ArrayList<>();
        while (slot.find()) {
            // Disallow silently parsing the tail of a malformed enumerated week list
            // (e.g., 1, , 5周 or 1/5周) as a single week.
            int start=blocks.isEmpty()?0:blocks.get(blocks.size()-1).end();
            if(BROKEN_PREFIX.matcher(s).region(start,slot.start()).find())
                throw new IllegalArgumentException("周次列表未识别，请核对排课");
            blocks.add(slot.toMatchResult());
        }
        if(planned==0 && blocks.isEmpty()){
            if(WEEK_FRAGMENT.matcher(s).find() || s.matches(".*(?:周|星期) *[一二三四五六日天] *第.*"))
                throw new IllegalArgumentException("网页有上课信息但没有完整周次和节次，请核对");
            return new Course(title,id.group(1),total,0,0,exempt,retake,explicitlyOnline(s.substring(id.end())),Collections.emptyList());
        }
        if (blocks.isEmpty()) throw new IllegalArgumentException("未识别到周次和节次");
        String pre=s.substring(0,blocks.get(0).start());
        if (WEEK_FRAGMENT.matcher(pre).find()) throw new IllegalArgumentException("排课开始位置有歧义");
        List<Lesson> result=new ArrayList<>();
        Set<String> taken=new HashSet<>();
        int actual=0;
        for (int i=0;i<blocks.size();i++) {
            MatchResult b=blocks.get(i);
            int end=i+1<blocks.size()?blocks.get(i+1).start():s.length();
            String details=s.substring(b.end(),end).trim().replaceFirst(";+$","").trim();
            details=details.replaceFirst("^([^ ;]{1,16}校区)(?=\\S)","$1 ")
                .replaceFirst(" *\\([0-9]{5,10}\\) *$","").trim();
            Matcher loc=PLACE.matcher(details);
            if (!loc.matches() || details.contains(";") || WEEK_FRAGMENT.matcher(details).find())
                throw new IllegalArgumentException("第 "+b.group(1)+" 周，周"+b.group(3)+"的教室或教师未识别，未写入");
            int day=b.group(3).matches("[1-7]")?number(b.group(3))-1:
                    "一二三四五六日".indexOf(b.group(3).replace('天','日'));
            int first=number(b.group(4)),last=b.group(5)==null?first:number(b.group(5));
            if (first<1 || last<first || last>13)throw new IllegalArgumentException("周次或节次超出范围");
            Set<Integer> weeks=new LinkedHashSet<>();
            for(String interval:b.group(1).split(WEEK_DELIMITER)){
                String[] ends=interval.split(" *"+SEP+" *");
                int from=Integer.parseInt(ends[0]),to=ends.length==2?Integer.parseInt(ends[1]):from;
                if(from<1 || to<from || to>53)throw new IllegalArgumentException("周次或节次超出范围");
                for(int w=from;w<=to;w++)
                    if(!weeks.add(w))throw new IllegalArgumentException("同一门课的周次重复或重叠");
            }
            int before=result.size();
            for (int w:weeks) {
                if (("单".equals(b.group(2)) && w%2==0) || ("双".equals(b.group(2)) && w%2!=0)) continue;
                LocalDate d=monday.plusWeeks(w-1).plusDays(day);
                for (int p=first;p<=last;p++) {
                    if (!taken.add(d+"/"+p)) throw new IllegalArgumentException("同一门课的排课段重复或重叠");
                    actual++;
                }
                result.add(new Lesson(w,d,first,last,loc.group(1),loc.group(2).trim(),loc.group(3)));
            }
            if(result.size()==before)throw new IllegalArgumentException("第 "+b.group(1)+" 周与单双周标记矛盾，请核对排课");
        }
        if (stated && actual!=planned) throw new IllegalArgumentException("解析出"+actual+"课时，教务显示已安排"+planned+"课时，请核对");
        result.sort(Comparator.comparing((Lesson a)->a.date).thenComparingInt(a->a.first));
        return new Course(title,id.group(1),total,actual,blocks.size(),exempt,retake,false,result);
    }
}
