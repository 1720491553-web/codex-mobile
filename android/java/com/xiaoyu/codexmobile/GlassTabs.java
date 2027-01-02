package com.xiaoyu.codexmobile;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntConsumer;

/** Drag the lens over the existing labels. Only the release changes the application setting. */
final class GlassTabs extends LinearLayout {
    private final float unit;
    private final boolean dark, liquid, motion;
    private final int slop;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final Path clip = new Path();
    private final ValueAnimator travel = new ValueAnimator();
    private final ValueAnimator press = new ValueAnimator();
    private final IntConsumer change;
    private float center, lift, downX, downY;
    private int selected, hovered;
    private boolean dragging, cancelled;
    private LinearGradient rim, reflection;
    private GlassSurface.Magnifier magnifier;

    GlassTabs(Context context, String[] names, int initial, boolean dark, int material, boolean reduced,
              IntConsumer change) {
        super(context);
        unit = getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.dark = dark;
        this.change = change;
        liquid = material == 0 && !reduced;
        motion = !reduced;
        center = selected = hovered = initial;
        int inset = Math.round(4*unit);
        setPadding(inset,2*inset,inset,2*inset);
        setClipToPadding(false);
        setClipChildren(false);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        travel.setInterpolator(new PathInterpolator(.2f,.88f,.27f,1.08f));
        press.setInterpolator(new PathInterpolator(.18f,.8f,.27f,1.12f));
        press.setDuration(135);
        press.addUpdateListener(anim -> {
            lift=Math.min(1,(float)anim.getAnimatedValue());
            invalidate();
        });
        for (int i=0; i<names.length; i++) {
            final int index = i;
            TextView tab = new TextView(context);
            tab.setText(names[i]);
            tab.setTextSize(13.5f);
            tab.setTextColor(dark ? 0xffefeff3 : 0xff242426);
            tab.setGravity(Gravity.CENTER);
            tab.setMinimumHeight(Math.round(39*unit));
            tab.setPadding(0,inset,0,inset);
            tab.setSelected(i==initial);
            tab.setFocusable(true);
            tab.setOnClickListener(v -> settle(index,true));
            addView(tab,new LayoutParams(0,LayoutParams.MATCH_PARENT,1));
        }
    }

    private float stride() { return (getWidth()-2f*getPaddingLeft())/getChildCount(); }
    private float position(float x) {
        return Math.max(0,Math.min(getChildCount()-1,(x-getPaddingLeft())/Math.max(1,stride())-.5f));
    }

    private void settle(int index,boolean commit) {
        press.cancel();
        travel.removeAllListeners();
        travel.cancel();
        final float start = center, size = lift;
        hovered = index;
        if (!motion || (start==index && size==0)) {
            center=index; lift=0; invalidate();
            if (commit) choose(index);
        } else {
            travel.removeAllUpdateListeners();
            travel.setFloatValues(0,1);
            travel.setDuration(205);
            travel.addUpdateListener(anim -> {
                float t = (float)anim.getAnimatedValue();
                center = start + (index-start)*t;
                lift = Math.max(0,size*(1-t));
                invalidate();
            });
            // Rebuilding the settings sheet earlier would cut off the lens settling animation.
            if (commit) travel.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    choose(index);
                }
            });
            travel.start();
        }
    }

    private void choose(int index) {
        if (index==selected) return;
        getChildAt(selected).setSelected(false);
        selected=index;
        getChildAt(index).setSelected(true);
        change.accept(index);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) { return true; }
    @Override public boolean onTouchEvent(MotionEvent e) {
        float x=e.getX(), y=e.getY();
        switch(e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                travel.removeAllListeners();
                travel.cancel();
                downX=x; downY=y;
                dragging=cancelled=false;
                hovered=selected;
                if (liquid) {
                    press.setFloatValues(lift,1);
                    press.start();
                }
                invalidate();
                break;
            case MotionEvent.ACTION_MOVE:
                if (cancelled) break;
                if (!dragging && Math.abs(x-downX)>slop && Math.abs(x-downX)>Math.abs(y-downY)) {
                    dragging=true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                if (!dragging) break;
                center=position(x);
                if (hovered != Math.round(center)) {
                    hovered=Math.round(center);
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }
                invalidate();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                cancelled=true;
                settle(selected,false);
                break;
            case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false);
                if (cancelled || y < -slop || y > getHeight()+slop) settle(selected,false);
                else getChildAt(Math.round(position(x))).performClick();
                break;
        }
        return true;
    }

    @Override protected void onSizeChanged(int w,int h,int ow,int oh) {
        super.onSizeChanged(w,h,ow,oh);
        if (h<=0) return;
        rim=new LinearGradient(0,0,0,h,
                new int[]{0xdcffffff,0x60ffffff,0x45404651,0x99ffffff},null,Shader.TileMode.CLAMP);
        reflection=new LinearGradient(0,0,0,h,
                new int[]{dark?0x54ffffff:0xf4ffffff,0x0cffffff,0x00ffffff,0x208899aa},
                new float[]{0,.25f,.72f,1},Shader.TileMode.CLAMP);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        float h=getHeight(), stride=stride(), middle=getPaddingLeft()+stride*(center+.5f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(dark ? 0xff202023 : 0xffeaeaec);
        float rail=unit*4;
        canvas.drawRoundRect(0,rail,getWidth(),h-rail,h/2,h/2,paint);
        float inset=getPaddingTop()*(1-lift*.92f), half=stride*.5f+lift*unit*5;
        bounds.set(Math.max(unit*.5f,middle-half),inset,Math.min(getWidth()-unit*.5f,middle+half),h-inset);
        float r=bounds.height()/2;
        if (lift>0) {
            paint.setColor(0xff11131a);
            paint.setAlpha((int)(32*lift));
            canvas.drawRoundRect(bounds.left-unit,bounds.top,bounds.right+unit,bounds.bottom+unit,r,r,paint);
        }
        paint.setColor(dark ? 0xff48484c : Color.WHITE);
        paint.setAlpha((int)(255-99*lift));
        canvas.drawRoundRect(bounds,r,r,paint);
        if (lift>0) {
            paint.setShader(reflection);
            paint.setAlpha((int)(255*lift));
            canvas.drawRoundRect(bounds,r,r,paint);
            paint.setShader(null);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1,unit*.7f));
        paint.setShader(rim);
        paint.setAlpha((int)(68+187*lift));
        canvas.drawRoundRect(bounds,r,r,paint);
        paint.setShader(null);
        if (lift <= 0 || !liquid) { super.dispatchDraw(canvas); return; }

        clip.rewind();
        clip.addRoundRect(bounds,r,r,Path.Direction.CW);
        int save=canvas.save();
        canvas.clipOutPath(clip);
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
        save=canvas.save();
        canvas.clipPath(clip);
        float zoom=1+.17f*lift;
        if (Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated()) {
            if (magnifier==null) magnifier=new GlassSurface.Magnifier();
            Canvas content=magnifier.begin(middle,h/2,(int)Math.ceil(stride+10*unit),getHeight(),zoom);
            super.dispatchDraw(content);
            int accent=dark ? 0xff62c3ff : 0xff0059b8;
            content.drawColor((accent & 0xffffff) | (Math.round(lift*235)<<24),android.graphics.PorterDuff.Mode.SRC_ATOP);
            magnifier.draw(canvas);
        } else {
            canvas.scale(zoom,zoom,middle,h/2);
            super.dispatchDraw(canvas);
        }
        canvas.restoreToCount(save);
    }
    @Override protected void onDetachedFromWindow() {
        press.cancel();
        travel.removeAllListeners();
        travel.cancel();
        if (magnifier!=null) { magnifier.release(); magnifier=null; }
        super.onDetachedFromWindow();
    }
}
