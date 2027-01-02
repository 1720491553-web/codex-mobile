package com.xiaoyu.codexmobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/** Small, themeable 24-unit line icons. The artwork scales independently of the touch target. */
final class Glyph extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float size;
    private String icon;
    private int tint;
    private int disk;

    Glyph(Context context, String icon, int color, int sizeDp) {
        super(context);
        size = getResources().getDisplayMetrics().density * sizeDp;
        pen.setStrokeJoin(Paint.Join.ROUND);
        pen.setStrokeCap(Paint.Cap.ROUND);
        setIcon(icon, color, 0);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void setIcon(String name, int color, int background) {
        if (name.equals(icon) && tint == color && disk == background) return;
        icon = name;
        tint = color;
        disk = background;
        invalidate();
    }

    @Override public CharSequence getAccessibilityClassName() {
        return isClickable() ? "android.widget.ImageButton" : "android.widget.ImageView";
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(getAccessibilityClassName());
    }

    private void line(Canvas c, float... coords) {
        path.rewind();
        path.moveTo(coords[0], coords[1]);
        for (int i = 2; i < coords.length; i += 2) path.lineTo(coords[i], coords[i+1]);
        c.drawPath(path, pen);
    }
    private void dot(Canvas c, float x, float y, float radius) {
        pen.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, radius, pen);
        pen.setStyle(Paint.Style.STROKE);
    }
    @Override protected void onDraw(Canvas c) {
        int save = c.save();
        c.translate(getWidth() / 2f, getHeight() / 2f);
        if (disk != 0) {
            pen.setColor(disk);
            pen.setStyle(Paint.Style.FILL);
            c.drawCircle(0, 0, Math.min(getWidth(), getHeight()) * .414f, pen);
        }
        float scale = Math.min(size, Math.min(getWidth(), getHeight())) / 24f;
        c.scale(scale, scale);
        c.translate(-12, -12);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1.7f);
        pen.setColor(tint);
        switch (icon) {
            case "sidebar":
                c.drawRoundRect(2.5f,3.5f,21.5f,20.5f,3,3,pen);
                line(c,9,4,9,20); break;
            case "effort":
                pen.setStrokeWidth(2.4f);
                line(c,4,18,4,16);line(c,9.3f,18,9.3f,12);line(c,14.6f,18,14.6f,8);line(c,20,18,20,4);break;
            case "panel":
                c.drawRoundRect(2,3,22,17,3,3,pen);line(c,12,17,12,21);line(c,8,21,16,21);break;
            case "chat":
                path.rewind();path.moveTo(4,16);path.cubicTo(-1,9,4,3,12,3);
                path.cubicTo(25,3,25,20,12,20);path.lineTo(8,19.5f);path.lineTo(3,21);
                path.close();c.drawPath(path,pen);break;
            case "shield":
                path.rewind();path.moveTo(12,2);path.lineTo(20.6f,5.3f);path.lineTo(20.6f,11.1f);
                path.quadTo(20.2f,18.3f,12,22);path.quadTo(3.8f,18.3f,3.4f,11.1f);
                path.lineTo(3.4f,5.3f);path.close();c.drawPath(path,pen);
                line(c,8.5f,11.6f,11,14.2f,15.8f,9.3f);break;
            case "fileEdit":
                line(c,11,21,4,21,4,3,14,3,19,8,19,10); line(c,13,3,13,9,19,9);
                line(c,13,18,19,12,22,15,16,21,12,22,13,18);break;
            case "terminal":
                c.drawRoundRect(2,4,22,20,3,3,pen);
                line(c,6,9,9,12,6,15);line(c,12,15,17,15);break;
            case "menu": line(c,3,8,21,8); line(c,3,16,15,16); break;
            case "more": for (int x = 5; x < 22; x+=7) dot(c,x,12,1.55f); break;
            case "add": line(c,4,12,20,12); line(c,12,4,12,20); break;
            case "minus": line(c,4,12,20,12); break;
            case "close": line(c,5,5,19,19); line(c,5,19,19,5); break;
            case "check": line(c,4,12,10,18,21,6); break;
            case "back": line(c,11,4,3,12,11,20); line(c,3,12,21,12); break;
            case "right": line(c,9,5,16,12,9,19); break;
            case "down": line(c,5,9,12,16,19,9); break;
            case "send": pen.setStrokeWidth(2.35f); line(c,4.5f,11.5f,12,4,19.5f,11.5f); line(c,12,4,12,20); break;
            case "stop": pen.setStyle(Paint.Style.FILL); c.drawRoundRect(5,5,19,19,3,3,pen); break;
            case "latest": line(c,5,12,12,19,19,12);line(c,12,4,12,19);break;
            case "mic": c.drawRoundRect(8.5f,2,15.5f,15,3.5f,3.5f,pen); c.drawArc(5,5,19,19,0,180,false,pen);line(c,12,19,12,22);break;
            case "voice": pen.setStrokeWidth(2.25f);line(c,3,10,3,14);line(c,7.5f,6,7.5f,18);line(c,12,2.5f,12,21.5f);line(c,16.5f,7,16.5f,17);line(c,21,9.5f,21,14.5f);break;
            case "home":
                path.rewind();path.moveTo(2.8f,10);path.lineTo(11,3);path.quadTo(12,2,13,3);path.lineTo(21.2f,10);path.lineTo(21.2f,18.5f);path.quadTo(21,21,18.5f,21);path.lineTo(5.5f,21);path.quadTo(3,21,2.8f,18.5f);path.close();
                if (isSelected()) pen.setStyle(Paint.Style.FILL_AND_STROKE);c.drawPath(path,pen);break;
            case "grid": for(int x=3;x<20;x+=10)for(int y=3;y<20;y+=10)c.drawRoundRect(x,y,x+7,y+7,2,2,pen);break;
            case "compose": case "rename":
                c.drawArc(3,3,9,9,180,90,false,pen);line(c,6,3,12,3);line(c,3,6,3,18);
                c.drawArc(3,15,9,21,90,90,false,pen);line(c,6,21,18,21);c.drawArc(15,15,21,21,0,90,false,pen);line(c,21,18,21,12);
                line(c,10,14,11,10,18.5f,2.5f,21.5f,5.5f,14,13,10,14);break;
            case "folder":
                path.rewind();path.moveTo(2,7);path.quadTo(2,4,5,4);path.lineTo(9,4);path.lineTo(12,7);path.lineTo(19,7);path.quadTo(22,7,22,10);path.lineTo(22,17);path.quadTo(22,20,19,20);path.lineTo(5,20);path.quadTo(2,20,2,17);path.close();c.drawPath(path,pen);break;
            case "search": c.drawCircle(10.5f,10.5f,7.5f,pen);line(c,16,16,21,21);break;
            case "globe": c.drawCircle(12,12,9.5f,pen);c.drawOval(8,2.5f,16,21.5f,pen);line(c,3,12,21,12);break;
            case "library": c.drawRoundRect(3,4,8,20,1.2f,1.2f,pen);line(c,11,4,11,20);line(c,15,5,19,4,22,19,18,20,15,5);break;
            case "photo": c.drawRoundRect(2.5f,3.5f,21.5f,20.5f,4,4,pen);c.drawCircle(8,9,1.8f,pen);line(c,4,18,9,13,12,16,17,10,21,14);break;
            case "camera": line(c,2,9,3,7,7,7,9,4,15,4,17,7,21,7,22,9,22,18,20,20,4,20,2,18,2,9);c.drawCircle(12,13,4,pen);break;
            case "file": line(c,5,4,7,2,14,2,20,8,20,20,18,22,7,22,5,20,5,4);line(c,14,3,14,8,19,8);line(c,9,12,16,12);line(c,9,16,14,16);break;
            case "plugin": c.drawRoundRect(3,3,10,10,2,2,pen);c.drawRoundRect(3,14,10,21,2,2,pen);c.drawRoundRect(14,14,21,21,2,2,pen);c.drawCircle(17.5f,6.5f,3.5f,pen);break;
            case "settings": c.drawCircle(12,12,3.2f,pen);c.drawCircle(12,12,8,pen);for(int i=0;i<8;i++){line(c,12,2,12,4);c.rotate(45,12,12);}break;
            case "archive": c.drawRoundRect(2,3.5f,22,8,1.5f,1.5f,pen);line(c,4,8,4,19,6,21,18,21,20,19,20,8);line(c,10,12,14,12);break;
            case "restore": line(c,3,5,3,12,10,12);c.drawArc(3.5f,4,20.5f,21,185,295,false,pen);break;
            case "refresh": c.drawArc(3,3,21,21,-25,275,false,pen);line(c,21,3,21,9,15,9);break;
            case "reset": c.drawArc(4,4,20,20,-68,298,false,pen);line(c,15,2,13,4.5f,16,7);break;
            case "link": c.save();c.rotate(-45,12,12);c.drawArc(1.5f,7.5f,10.5f,16.5f,90,180,false,pen);line(c,6,7.5f,9,7.5f);line(c,6,16.5f,9,16.5f);c.drawArc(13.5f,7.5f,22.5f,16.5f,-90,180,false,pen);line(c,15,7.5f,18,7.5f);line(c,15,16.5f,18,16.5f);line(c,8,12,16,12);c.restore();break;
            case "scan":for(int i=0;i<4;i++){line(c,3,8,3,3,8,3);c.rotate(90,12,12);}line(c,6,12,18,12);break;
            case "code":line(c,7,6,1.5f,12,7,18);line(c,17,6,22.5f,12,17,18);line(c,14,4,10,20);break;
            case "copy": c.drawRoundRect(8,8,21,21,3,3,pen);line(c,15,5,15,4,13,2,5,2,2,5,2,13,4,15,5,15);break;
            case "quote": line(c,10,4,3,11,10,18);path.rewind();path.moveTo(3,11);path.lineTo(14,11);path.quadTo(21,11,21,20);c.drawPath(path,pen);break;
            case "download":line(c,6,10,12,16,18,10);line(c,12,2,12,16);line(c,3,17,3,20,21,20,21,17);break;
            case "filter":line(c,3,7,7,7);c.drawCircle(10,7,2.7f,pen);line(c,13,7,21,7);line(c,3,17,11,17);c.drawCircle(14,17,2.7f,pen);line(c,17,17,21,17);break;
            case "clock":c.drawCircle(12,12,9.5f,pen);line(c,12,6,12,12,16,14);break;
            case "pin":line(c,13,2,22,11,19,11,14,16,14,20,4,10,8,10,13,5,13,2);line(c,9,15,3,21);break;
            case "speaker":line(c,3,9,7,9,12,5,12,19,7,15,3,15,3,9);c.drawArc(8,6,18,18,-45,90,false,pen);c.drawArc(4,2,22,22,-43,86,false,pen);break;
            case "share":for (int y:new int[]{5,19}) {c.drawCircle(18,y,2.7f,pen);line(c,7,y==5?11:13,15.5f,y==5?6:18);}c.drawCircle(5,12,2.7f,pen);break;
            case "idea":c.drawArc(5,2,19,16,32,296,false,pen);line(c,6,13,9,17,15,17,18,13);line(c,10,21,14,21);break;
            case "expand":line(c,14,4,20,4,20,10);line(c,20,4,14,10);line(c,4,14,4,20,10,20);line(c,4,20,10,14);break;
            case "spark":
            default: path.rewind();path.moveTo(10,3);path.quadTo(10,12,1,13);path.quadTo(10,13,10,22);path.quadTo(11,13,19,13);path.quadTo(10,12,10,3);c.drawPath(path,pen);line(c,19,2,19,8);line(c,16,5,22,5);break;
        }
        c.restoreToCount(save);
    }
}
