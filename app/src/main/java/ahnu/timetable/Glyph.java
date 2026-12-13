package ahnu.timetable;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Small line icons share the same 24-unit grid in light and dark mode. */
final class Glyph extends View {
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String name;
    Glyph(Context ctx,String name,int color){
        super(ctx);this.name=name;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        p.setColor(color);p.setStrokeWidth(1.85f);p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
    }
    private void poly(Canvas c,float... coords){
        Path path=new Path();path.moveTo(coords[0],coords[1]);
        for(int i=2;i<coords.length;i+=2)path.lineTo(coords[i],coords[i+1]);c.drawPath(path,p);
    }
    @Override protected void onDraw(Canvas c){
        float unit=Math.min(getWidth(),getHeight())/24f;
        c.save();c.translate((getWidth()-24*unit)/2,(getHeight()-24*unit)/2);c.scale(unit,unit);
        switch(name){
            case "settings":
                c.drawCircle(12,12,3.25f,p);
                Path gear=new Path();
                for(int i=0;i<8;i++){
                    double a=i*Math.PI/4;
                    for(int j=0;j<4;j++){
                        float r=(j==1||j==2)?10.1f:7.9f;
                        double angle=a+new double[]{-.27,-.135,.135,.27}[j];
                        float x=12+r*(float)Math.cos(angle), y=12+r*(float)Math.sin(angle);
                        if(i+j==0)gear.moveTo(x,y);else gear.lineTo(x,y);
                    }
                }
                gear.close();c.drawPath(gear,p);break;
            case "help":
                c.drawCircle(12,12,9,p);c.drawArc(9.2f,7,14.8f,12,190,245,false,p);
                poly(c,13.2f,11.8f,12,13,12,13.7f);c.drawPoint(12,17,p);break;
            case "back":poly(c,14.5f,5,7.5f,12,14.5f,19);break;
            case "next":poly(c,9,5,16,12,9,19);break;
            case "down":poly(c,5,9,12,16,19,9);break;
            case "up":poly(c,5,15,12,8,19,15);break;
            case "add":poly(c,12,4,12,20);poly(c,4,12,20,12);break;
            case "close":poly(c,6,6,18,18);poly(c,6,18,18,6);break;
            case "calendar":
                c.drawRoundRect(3,5,21,21,3,3,p);poly(c,3,10,21,10);
                poly(c,8,3,8,7);poly(c,16,3,16,7);
                poly(c,8,15,11,18,16,13);break;
            case "time":
                c.drawCircle(12,12,9,p);poly(c,12,6.8f,12,12,15.8f,14.4f);break;
            case "bell":
                Path b=new Path();b.moveTo(5.4f,10);b.cubicTo(5.4f,1,18.6f,1,18.6f,10);
                b.cubicTo(18.6f,15,21,15,20,17);b.lineTo(4,17);
                b.cubicTo(3,15,5.4f,15,5.4f,10);c.drawPath(b,p);poly(c,12,2,12,3.2f);
                c.drawArc(9,16,15,21,35,110,false,p);break;
            case "pin":
                Path pin=new Path();pin.moveTo(12,21);pin.cubicTo(4,14,4.5f,10,4.5f,9.5f);
                pin.cubicTo(4.5f,0,19.5f,0,19.5f,9.5f);pin.cubicTo(19.5f,10,20,14,12,21);
                c.drawPath(pin,p);c.drawCircle(12,9.8f,2.5f,p);break;
            case "import":poly(c,12,3,12,15);poly(c,7,10,12,15,17,10);poly(c,3,15,3,20,21,20,21,15);break;
            case "book":c.drawRoundRect(5,3,19,21,2.5f,2.5f,p);poly(c,5,16.8f,19,16.8f);poly(c,9,8,15,8);break;
            case "lock":c.drawRoundRect(5,10,19,21,2.5f,2.5f,p);c.drawArc(8,3,16,13,180,180,false,p);poly(c,8,8,8,10);poly(c,16,8,16,10);poly(c,12,14,12,16);break;
            case "refresh":c.drawArc(4,4,20,20,15,298,false,p);poly(c,18,2.5f,18,7,13.5f,7);break;
            case "snow":for(int j=0;j<6;j++){poly(c,12,12,12,2);poly(c,9.4f,4.8f,12,7,14.6f,4.8f);c.rotate(60,12,12);}break;
            case "sun":c.drawCircle(12,12,4.5f,p);for(int j=0;j<8;j++){poly(c,12,2,12,4);c.rotate(45,12,12);}break;
            case "check":poly(c,5,12,10,17,19,7);break;
        }
        c.restore();
    }
}
