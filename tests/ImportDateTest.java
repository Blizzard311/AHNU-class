package ahnu.timetable;
import java.time.*;

public final class ImportDateTest {
    private static int n;
    private static final LocalDate FALL=LocalDate.of(2026,8,31),SPRING=LocalDate.of(2027,2,22);
    private static void check(boolean ok){if(!ok)throw new AssertionError("import date check "+(++n));n++;}
    public static void main(String[] args){
        ImportDate date=new ImportDate();
        check(date.requiresConfirmation()&&date.suggested(FALL).equals(FALL));
        date.observe("",false,false);
        check(date.requiresConfirmation());
        date.observe(SPRING.toString(),false,false);
        check(!date.requiresConfirmation()&&date.suggested(FALL).equals(SPRING));
        date.observe("",false,false); // separate grid and course-list reads
        check(!date.requiresConfirmation()&&date.suggested(FALL).equals(SPRING));
        date.observe(FALL.toString(),true,false);
        check(date.requiresConfirmation()&&date.suggested(SPRING).equals(FALL));
        date.reset();
        date.observe(SPRING.toString(),true,false);
        date.observe(FALL.toString(),false,false);
        check(date.requiresConfirmation()&&date.suggested(FALL).equals(SPRING));
        date.reset();
        date.observe(SPRING.toString(),true,true);
        date.observe(SPRING.toString(),false,false);
        check(date.requiresConfirmation()); // a later page cannot hide an earlier conflict
        date.reset();date.observe("2027-02-23",true,false);
        check(date.requiresConfirmation()&&date.suggested(FALL).equals(FALL));
        date.reset();date.observe("2027-02-30",true,false);
        check(date.requiresConfirmation());
        date.reset();date.observe("",false,true);
        check(date.requiresConfirmation());
        date.reset();date.observe(SPRING.toString(),true,false);
        date.observe(SPRING.toString(),false,false);
        check(!date.requiresConfirmation());
        date.reset();date.observe(FALL.toString(),false,false);
        date.observe("",false,true);
        check(date.requiresConfirmation()); // unknown semester on later page
        System.out.println("Import date checks passed: "+n);
    }
}
