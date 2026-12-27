package ahnu.timetable;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Small line icons share the same 24-unit grid in light and dark mode. */
final class Glyph extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path icon=new Path();
    private final int spokes;
    Glyph(Context ctx,String name,int color){
        super(ctx);
        spokes=name.equals("snow")?6:name.equals("sun")?8:1;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        p.setColor(color);p.setStrokeWidth(1.85f);p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        build(name);
    }
    private void poly(float... coords){
        icon.moveTo(coords[0],coords[1]);
        for(int i=2;i<coords.length;i+=2)icon.lineTo(coords[i],coords[i+1]);
    }
    // Construct the unit path once. Drawing and scrolling only transform it.
    private void build(String name){
        switch(name){
            case "settings":
                icon.addCircle(12,12,3.25f,Path.Direction.CW);
                double[] offsets={-.27,-.135,.135,.27};
                for(int i=0;i<8;i++){
                    double a=i*Math.PI/4;
                    for(int j=0;j<4;j++){
                        float r=(j==1||j==2)?10.1f:7.9f;
                        double angle=a+offsets[j];
                        float x=12+r*(float)Math.cos(angle), y=12+r*(float)Math.sin(angle);
                        if(i+j==0)icon.moveTo(x,y);else icon.lineTo(x,y);
                    }
                }
                icon.close();break;
            case "help":
                icon.addCircle(12,12,9,Path.Direction.CW);icon.addArc(9.2f,7,14.8f,12,190,245);
                poly(13.2f,11.8f,12,13,12,13.7f);icon.addCircle(12,17,.1f,Path.Direction.CW);break;
            case "back":poly(14.5f,5,7.5f,12,14.5f,19);break;
            case "next":poly(9,5,16,12,9,19);break;
            case "down":poly(5,9,12,16,19,9);break;
            case "up":poly(5,15,12,8,19,15);break;
            case "add":poly(12,4,12,20);poly(4,12,20,12);break;
            case "close":poly(6,6,18,18);poly(6,18,18,6);break;
            case "calendar":
                icon.addRoundRect(3,5,21,21,3,3,Path.Direction.CW);poly(3,10,21,10);
                poly(8,3,8,7);poly(16,3,16,7);
                poly(8,15,11,18,16,13);break;
            case "time":
                icon.addCircle(12,12,9,Path.Direction.CW);poly(12,6.8f,12,12,15.8f,14.4f);break;
            case "alarm":
                icon.addCircle(12,13,8,Path.Direction.CW);
                poly(12,8.8f,12,13,15.4f,15);poly(2.5f,6,6,2.5f);poly(18,2.5f,21.5f,6);
                poly(6.7f,19,4.7f,21.5f);poly(17.3f,19,19.3f,21.5f);break;
            case "bell":
                icon.moveTo(5.4f,10);icon.cubicTo(5.4f,1,18.6f,1,18.6f,10);
                icon.cubicTo(18.6f,15,21,15,20,17);icon.lineTo(4,17);
                icon.cubicTo(3,15,5.4f,15,5.4f,10);poly(12,2,12,3.2f);
                icon.addArc(9,16,15,21,35,110);break;
            case "pin":
                icon.moveTo(12,21);icon.cubicTo(4,14,4.5f,10,4.5f,9.5f);
                icon.cubicTo(4.5f,0,19.5f,0,19.5f,9.5f);icon.cubicTo(19.5f,10,20,14,12,21);
                icon.addCircle(12,9.8f,2.5f,Path.Direction.CW);break;
            case "import":poly(12,3,12,15);poly(7,10,12,15,17,10);poly(3,15,3,20,21,20,21,15);break;
            case "book":icon.addRoundRect(5,3,19,21,2.5f,2.5f,Path.Direction.CW);poly(5,16.8f,19,16.8f);poly(9,8,15,8);break;
            case "lock":icon.addRoundRect(5,10,19,21,2.5f,2.5f,Path.Direction.CW);icon.addArc(8,3,16,13,180,180);poly(8,8,8,10);poly(16,8,16,10);poly(12,14,12,16);break;
            case "refresh":icon.addArc(4,4,20,20,15,298);poly(18,2.5f,18,7,13.5f,7);break;
            case "snow":poly(12,12,12,2);poly(9.4f,4.8f,12,7,14.6f,4.8f);break;
            case "sun":poly(12,2,12,4);break;
            case "check":poly(5,12,10,17,19,7);break;
        }
    }
    @Override protected void onDraw(Canvas c){
        float unit=Math.min(getWidth(),getHeight())/24f;
        c.save();c.translate((getWidth()-24*unit)/2,(getHeight()-24*unit)/2);c.scale(unit,unit);
        if(spokes==8)c.drawCircle(12,12,4.5f,p);
        c.drawPath(icon,p);
        for(int i=1;i<spokes;i++){
            c.rotate(360f/spokes,12,12);
            c.drawPath(icon,p);
        }
        c.restore();
    }
}
