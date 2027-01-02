package com.xiaoyu.codexmobile;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import java.util.function.IntConsumer;

/** A gesture previews stops locally and commits at most once, including keyboard and TalkBack. */
final class EffortSlider extends View {
    private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path infinity = new Path();
    private final float density;
    private final int track, tick;
    private final IntConsumer preview, commit, holdHint;
    private final EffortStops stops = new EffortStops();
    private final ValueAnimator settle = new ValueAnimator();
    private final ValueAnimator press = new ValueAnimator();
    private final Path lensClip = new Path();
    private GlassSurface.Magnifier magnifier;
    private LinearGradient reflection;
    private final float[] stars = new float[40 * 3];
    private final Matrix shaderPosition = new Matrix();
    private LinearGradient nebula, aurora;
    private int holdState;
    private boolean fromTrack;
    private final Runnable holdReady = () -> {
        if (!stops.holding()) return;
        setHoldHint(2);
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    };
    private String[] levels = new String[0];
    private float fraction, lift;
    private int index = -1, beforeDrag, pointer = -1;
    private boolean motion = true, liquid;
    void setEffects(boolean enabled,boolean glass) { motion=enabled; liquid=enabled && glass; }

    EffortSlider(Context context, boolean dark, IntConsumer preview, IntConsumer commit, IntConsumer holdHint) {
        super(context);
        this.track = dark ? 0xff454547 : 0xffebebef;
        this.tick = dark ? 0xff838386 : 0xffb6b6bd;
        this.preview = preview;
        this.commit = commit;
        this.holdHint = holdHint;
        density = getResources().getDisplayMetrics().density;
        infinity.moveTo(0,0);
        infinity.cubicTo(-2.7f,-3.2f,-3.6f,-3.75f,-5.1f,-3.75f);
        infinity.cubicTo(-9.8f,-3.75f,-9.8f,3.75f,-5.1f,3.75f);
        infinity.cubicTo(-1.8f,3.75f,1.8f,-3.75f,5.1f,-3.75f);
        infinity.cubicTo(9.8f,-3.75f,9.8f,3.75f,5.1f,3.75f);
        infinity.cubicTo(3.6f,3.75f,2.7f,3.2f,0,0);
        infinity.close();
        // Keep the stars in place while the gradient moves underneath.
        java.util.Random random = new java.util.Random(413);
        for (int i=0; i<stars.length; i+=3) {
            stars[i] = random.nextFloat();
            stars[i+1] = random.nextFloat() * 2 - 1;
            stars[i+2] = random.nextFloat();
        }
        setFocusable(true);
        setClickable(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        press.setInterpolator(new PathInterpolator(.18f,.83f,.22f,1.12f));
        press.addUpdateListener(a -> {
            lift = Math.max(0,(float)a.getAnimatedValue());
            invalidate();
        });
        settle.setDuration(165);
        settle.setInterpolator(new PathInterpolator(.18f,.8f,.28f,1));
        settle.addUpdateListener(animation -> {
            fraction = (float) animation.getAnimatedValue();
            invalidate();
        });
    }

    private void liftThumb(boolean down) {
        if (!liquid) return;
        press.cancel();
        press.setFloatValues(lift,down ? 1 : 0);
        press.setDuration(down ? 130 : 235);
        press.start();
    }

    void bind(String[] keys, int selected) {
        settle.cancel();
        if (pointer != -1) finishGesture();
        levels = keys;
        stops.bind(keys);
        index = selected;
        fraction = stop(Math.max(0, selected));
        setEnabled(levels.length > 0);
        describe();
        invalidate();
    }

    private void describe() {
        setContentDescription(index < 0 ? "思考强度，未选择" :
                "思考强度，" + levels[index] + "，第 " + (index+1) + " 档，共 " + levels.length + " 档");
    }

    private float inset() { return Math.min(getWidth() * .24f, 19*density); }
    private float end() {
        if (stops.persistent < 0) return 1;
        return Math.max(.5f,1-42*density/Math.max(1,getWidth()-2*inset()));
    }
    private float stop(int i) { return stops.stop(i,end()); }
    private void select(int next, boolean animate) {
        if (next < 0 || next >= levels.length) return;
        if (next != index) {
            index = next;
            describe();
            preview.accept(next);
            if (isPressed()) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
        if (animate) settleAt(next);
        invalidate();
    }

    private void settleAt(int next) {
        settle.cancel();
        float target = stop(next);
        if (!motion || next < 0) fraction = target;
        else if (fraction != target) {
            settle.setFloatValues(fraction,target);
            settle.start();
        }
    }

    private float thumbPosition(long now) {
        return motion ? stops.thumb(fraction,end(),now) : fraction;
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        if (w <= 0) return;
        nebula = new LinearGradient(0,0,w*1.22f,h,
                new int[]{0xff533580,0xff9465d6,0xff5a37a9,0xff513080,0xff9c76df,0xff533580},
                null,Shader.TileMode.REPEAT);
        aurora = new LinearGradient(0,0,w*1.22f,h,
                new int[]{0xff0288fc,0xff5269ff,0xff9a47fa,0xff6d67ff,0xff0288fc},
                null,Shader.TileMode.REPEAT);
        reflection = new LinearGradient(0,h*.08f,0,h*.92f,
                new int[]{0xf0ffffff,0x55ffffff,0x16ffffff,0x66ffffff,0xffffffff},
                new float[]{0,.15f,.6f,.86f,1},Shader.TileMode.CLAMP);
        if (pointer == -1) { settle.cancel(); fraction = stop(index); }
    }

    @Override protected void onDraw(Canvas canvas) {
        if (levels.length == 0) return;
        float d = density, y = getHeight()/2f, edge = inset();
        long now = SystemClock.uptimeMillis();
        float width = getWidth() - 2*edge, x = edge + width*thumbPosition(now);
        boolean persistent = index >= 0 && index == stops.persistent;
        boolean ultra = index >= 0 && "ultra".equals(levels[index]);
        boolean holding = stops.holding();
        float progress = stops.progress(now);
        float right = getWidth()-edge, last = edge + width*end();
        float fill = persistent ? right : holding ? Math.max(x,edge+(last-edge)*progress) : x;
        boolean starsVisible = persistent || ultra || holding && fromTrack;
        float phase = motion ? (now%5400L)/5400f : 0;
        drawTrack(canvas,x,fill,starsVisible,phase);
        if (index >= 0 && (!persistent || right-x > .5f)) drawThumb(canvas,x,y,false,fill,starsVisible,phase);
        if (stops.persistent >= 0) {
            drawThumb(canvas,right,y,true,fill,starsVisible,phase);
            if (holding) {
                pen.setStyle(Paint.Style.STROKE);
                pen.setColor(0xff9952f5);
                pen.setStrokeWidth(1.85f*d);
                float ring = (16.5f+3.1f*lift)*d;
                canvas.drawArc(right-ring,y-ring,right+ring,y+ring,-90,360*progress,false,pen);
            }
        }
        if ((holding && progress < 1 || motion && starsVisible) && hasWindowFocus() && isShown())
            postInvalidateOnAnimation();
    }

    private void drawTrack(Canvas canvas,float x,float fill,boolean starsVisible,float phase) {
        float d=density, y=getHeight()/2f, edge=inset(), r=14*d;
        float width=getWidth()-2*edge, last=edge+width*end();
        pen.setStyle(Paint.Style.FILL);
        pen.setColor(track);
        canvas.drawRoundRect(edge-r,y-r,Math.max(last,x)+r,y+r,r,r,pen);
        if (index >= 0 || stops.holding()) {
            pen.setColor(0xff0787f9);
            if (starsVisible) {
                LinearGradient sky = index == stops.persistent || stops.holding() ? nebula : aurora;
                shaderPosition.setTranslate(getWidth()*1.22f*phase,getHeight()*phase);
                sky.setLocalMatrix(shaderPosition);
                pen.setShader(sky);
            }
            canvas.drawRoundRect(edge-r,y-r,fill+r,y+r,r,r,pen);
            pen.setShader(null);
        }
        if (starsVisible) {
            for (int i=0; i<stars.length; i+=3) {
                float sx = edge + width*stars[i], sy = y + (r-2*d)*stars[i+1];
                if (sx > fill) continue;
                float shine = stars[i+2], dot = (.45f+.88f*shine)*d;
                pen.setColor(0xfff5e2ff);
                pen.setAlpha(50+(int)(125*shine));
                canvas.drawCircle(sx,sy,dot,pen);
            }
        } else {
            for (int i=0;i<stops.regular;i++) {
                float sx = edge + width*stop(i);
                pen.setColor(index >= 0 && sx <= fill ? 0x72ffffff : tick);
                canvas.drawCircle(sx,y,2*d,pen);
            }
        }
    }

    private void drawThumb(Canvas canvas, float x, float y, boolean infinite, float fill,
                           boolean starsVisible, float phase) {
        float d = density;
        pen.setStyle(Paint.Style.FILL);
        float pressure = infinite == (stops.holding() || index == stops.persistent) ? Math.min(1,lift) : 0;
        float radius = (16 + 2.7f*pressure)*d;
        pen.setColor(0x0c1e0b37);
        canvas.drawCircle(x,y+d,radius+1.8f*d,pen);
        pen.setColor(isFocused() && !isInTouchMode() ? 0xff9564cb : 0x1d1e0b37);
        canvas.drawCircle(x,y+.25f*d,radius+.65f*d,pen);
        if (pressure>0 && !infinite) {
            int save=canvas.save();
            lensClip.rewind();
            lensClip.addCircle(x,y,radius,Path.Direction.CW);
            canvas.clipPath(lensClip);
            float zoom=1+.27f*pressure;
            if (Build.VERSION.SDK_INT>=33 && canvas.isHardwareAccelerated()) {
                if (magnifier==null) magnifier=new GlassSurface.Magnifier();
                int size=(int)Math.ceil(38*d);
                Canvas layer=magnifier.begin(x,y,size,size,zoom);
                drawTrack(layer,x,fill,starsVisible,phase);
                magnifier.draw(canvas);
            } else {
                canvas.scale(zoom,zoom,x,y);
                drawTrack(canvas,x,fill,starsVisible,phase);
            }
            canvas.restoreToCount(save);
        }
        pen.setColor(0xffffffff);
        pen.setAlpha(255-(int)(pressure*(infinite ? 48 : 163)));
        canvas.drawCircle(x,y,radius,pen);
        if (pressure > 0) {
            pen.setShader(reflection);
            pen.setAlpha((int)(225*pressure));
            canvas.drawCircle(x,y,radius,pen);
            pen.setShader(null);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(d);
            pen.setColor(0xe6ffffff);
            canvas.drawCircle(x,y,radius-d*.5f,pen);
        }
        if (infinite) {
            int save = canvas.save();
            canvas.translate(x,y);
            canvas.scale(d,d);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1.75f);
            pen.setColor(stops.holding() || index == stops.persistent ? 0xff67389c : 0xff737378);
            canvas.drawPath(infinity,pen);
            canvas.restoreToCount(save);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            settle.cancel();
            beforeDrag = index;
            stops.begin(index);
            fromTrack = false;
            pointer = e.getPointerId(0);
            getParent().requestDisallowInterceptTouchEvent(true);
            setPressed(true);
            liftThumb(true);
        }
        int p = e.findPointerIndex(pointer);
        if (p < 0 || action == MotionEvent.ACTION_CANCEL) {
            cancelGesture();
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) { cancelGesture(); return true; }
        if (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_DOWN &&
                action != MotionEvent.ACTION_UP) return true;
        float edge = inset();
        float x = Math.min(1,Math.max(0,(e.getX(p)-edge)/Math.max(1,getWidth()-2*edge)));
        float y = e.getY(p);
        if (y < -edge || y > getHeight()+edge || e.getX(p) < -edge || e.getX(p) > getWidth()+edge) {
            cancelGesture();
            return true;
        }
        long now = e.getEventTime();
        boolean holding = stops.holding();
        int next = stops.move(x,end(),now);
        if (!stops.holding() && next != stops.persistent) fromTrack = true;
        if (action == MotionEvent.ACTION_UP) {
            boolean early = stops.holding() && stops.progress(now) < 1;
            fraction = thumbPosition(now);
            next = stops.release(next,now);
            if (early || next < 0) {
                cancelGesture();
                if (early) setHoldHint(3);
                return true;
            }
            finishGesture();
            select(next,true);
            performClick();
            if (next != beforeDrag) commit.accept(next);
        } else {
            if (action == MotionEvent.ACTION_MOVE && (!stops.holding() || fromTrack)) {
                settle.cancel();
                fraction = stops.holding() ? end()
                        : next == stops.persistent ? 1 : stops.regular < 2 ? 0 : Math.min(x,end());
            }
            select(next,action == MotionEvent.ACTION_DOWN && !stops.holding());
            if (stops.holding() != holding) {
                removeCallbacks(holdReady);
                setHoldHint(holding ? 0 : 1);
                if (!holding) postDelayed(holdReady,Math.max(0,now+EffortStops.HOLD_MS-SystemClock.uptimeMillis()));
            }
            invalidate();
        }
        return true;
    }

    private void setHoldHint(int state) {
        if (holdState == state) return;
        holdState = state;
        holdHint.accept(state);
    }
    private void cancelGesture() {
        if (pointer == -1) return;
        fraction = thumbPosition(SystemClock.uptimeMillis());
        index = beforeDrag;
        describe();
        finishGesture();
        settleAt(index);
        preview.accept(index);
    }
    private void finishGesture() {
        removeCallbacks(holdReady);
        stops.clearHold();
        setHoldHint(0);
        pointer = -1;
        setPressed(false);
        liftThumb(false);
        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        invalidate();
    }
    @Override public boolean performClick() { super.performClick(); return true; }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) cancelGesture();
        else invalidate();
    }
    @Override protected void onDetachedFromWindow() {
        if (pointer != -1) finishGesture();
        press.cancel();
        if (magnifier!=null) { magnifier.release(); magnifier=null; }
        lift=0;
        settle.cancel();
        super.onDetachedFromWindow();
    }
    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            int next = Math.max(0,index+(code==KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1));
            if (isEnabled() && pointer == -1 && next != index && next < levels.length) {
                select(next,true);
                commit.accept(next);
            }
            return true;
        }
        return super.onKeyDown(code,event);
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.SeekBar");
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                0, Math.max(0,levels.length-1), Math.max(0,index)));
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        if (index < levels.length-1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
        if (index > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
    }
    @Override public boolean performAccessibilityAction(int action, Bundle args) {
        int next;
        if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) next = index+1;
        else if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) next = index-1;
        else if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId() && args != null)
            next = Math.round(args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,-1));
        else return super.performAccessibilityAction(action,args);
        if (!isEnabled() || pointer != -1 || next < 0 || next >= levels.length) return false;
        select(next,true);
        commit.accept(next);
        return true;
    }
}
