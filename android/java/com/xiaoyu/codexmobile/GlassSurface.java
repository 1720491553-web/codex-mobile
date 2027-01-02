package com.xiaoyu.codexmobile;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.LinearLayout;

/** A translucent control layer. Never captures the screen or blurs the controls themselves. */
final class GlassSurface extends LinearLayout {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gleam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reflection = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private final Path clip = new Path();
    private final float radius, unit;
    private final boolean dark, tinted, animated;
    private float touchX, touchY;
    private final android.animation.ValueAnimator light = new android.animation.ValueAnimator();
    private View source;
    private Backdrop backdrop;
    private boolean dirty = true;
    private boolean frosted;
    private float curvature;
    private final int[] position = new int[2], origin = new int[2];

    GlassSurface(Context context, boolean dark, boolean tinted, boolean animated, int radiusDp) {
        super(context);
        this.dark = dark;
        this.tinted = tinted;
        this.animated = animated;
        unit = getResources().getDisplayMetrics().density;
        radius = radiusDp * unit;
        curvature = radius;
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0,0,v.getWidth(),v.getHeight(),curvature);
            }
        });
        setClipToOutline(true);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(Math.max(1,unit*.7f));
        gleam.setShader(new RadialGradient(0,0,unit*90,dark ? 0x30ffffff : 0x80ffffff,0x00ffffff,Shader.TileMode.CLAMP));
        gleam.setAlpha(0);
        light.addUpdateListener(a -> { gleam.setAlpha((int)a.getAnimatedValue()); invalidate(); });
    }
    void over(View view) {
        if (Build.VERSION.SDK_INT < 31 || tinted || view == this || view == source) return;
        source = view;
        contentChanged();
    }
    void contentChanged() { dirty = true; invalidate(); }

    void setOpening(float amount) {
        curvature = radius + (Math.max(radius,getHeight()*.5f)-radius)*(1-amount);
        invalidateOutline();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        if (w == 0 || h == 0) return;
        float d = rim.getStrokeWidth()/2;
        bounds.set(d,d,w-d,h-d);
        clip.rewind();
        clip.addRoundRect(bounds,radius,radius,Path.Direction.CW);
        int[] colors = dark
                ? (tinted ? new int[]{0xfe393939,0xfb292929} : new int[]{0xfd38383a,0xfa28282a})
                : (tinted ? new int[]{0xfeffffff,0xfbf5f5f7} : new int[]{0xffffffff,0xfdfafbfc});
        fill.setShader(new LinearGradient(0,0,0,h,colors,null,Shader.TileMode.CLAMP));
        rim.setShader(new LinearGradient(0,0,w,h,
                dark ? new int[]{0x97ffffff,0x2dffffff,0x0effffff,0x18ffffff,0x62ffffff}
                     : new int[]{0xffffffff,0x409a9da7,0x24969ba5,0x26969ba5,0xffffffff},
                new float[]{0,.18f,.5f,.76f,1}, Shader.TileMode.CLAMP));
        reflection.setShader(new LinearGradient(0,0,0,h,
                dark ? new int[]{0x22ffffff,0x09ffffff,0x00ffffff,0x00000000,0x14000000}
                        : new int[]{0xe6ffffff,0x20ffffff,0x00ffffff,0x00ffffff,0x139da2ac},
                new float[]{0,.055f,.26f,.89f,1},Shader.TileMode.CLAMP));
        dirty = true;
    }

    @Override protected void onDraw(Canvas canvas) {
        boolean blur = source != null && source.isShown() && canvas.isHardwareAccelerated() && Build.VERSION.SDK_INT >= 31;
        if (frosted != blur) {
            frosted = blur;
            fill.setAlpha(blur ? (dark ? 137 : 175) : 255);
        }
        if (blur) {
            if (backdrop == null) backdrop = new Backdrop(unit,dark);
            if (dirty) {
                source.getLocationOnScreen(origin);
                // Capture the resting bounds, independent of the popover scale animation.
                ((View)getParent()).getLocationOnScreen(position);
                position[0] += getLeft();
                position[1] += getTop();
                backdrop.record(source,origin[0]-position[0],origin[1]-position[1],getWidth(),getHeight(),radius);
                dirty = false;
            }
            int save=canvas.save();
            canvas.clipPath(clip);
            backdrop.draw(canvas);
            canvas.restoreToCount(save);
        }
        canvas.drawRoundRect(bounds,curvature,curvature,fill);
        canvas.drawRoundRect(bounds,curvature,curvature,reflection);
        if (gleam.getAlpha()>0) {
            int save=canvas.save();
            canvas.translate(touchX,touchY);
            canvas.drawCircle(0,0,unit*105,gleam);
            canvas.restoreToCount(save);
        }
        canvas.drawRoundRect(bounds,curvature,curvature,rim);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (animated) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                touchX = event.getX();
                touchY = event.getY();
                invalidate();
            }
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                light.cancel();
                light.setIntValues(gleam.getAlpha(),action == MotionEvent.ACTION_DOWN ? 190 : 0);
                light.setDuration(action == MotionEvent.ACTION_DOWN ? 100 : 280);
                light.start();
            }
        }
        return super.dispatchTouchEvent(event);
    }
    @Override protected void onDetachedFromWindow() {
        light.cancel();
        if (backdrop != null) { backdrop.release(); backdrop=null; }
        dirty=true;
        super.onDetachedFromWindow();
    }

    // Draw only the strip covered by the composer, at half resolution, into a GPU display list.
    @android.annotation.TargetApi(31)
    private static final class Backdrop {
        private final android.graphics.RenderNode node = new android.graphics.RenderNode("Composer backdrop");
        private final android.graphics.RenderEffect blur;
        private final int base;
        private int width, height;
        Backdrop(float density,boolean dark) {
            base=dark ? 0xff212121 : 0xffffffff;
            blur = android.graphics.RenderEffect.createBlurEffect(5f*density,5f*density,Shader.TileMode.CLAMP);
        }
        void record(View view, int dx, int dy, int w, int h, float radius) {
            int nw = (w+1)/2, nh = (h+1)/2;
            if (nw == 0 || nh == 0) return;
            if (width != nw || height != nh) {
                width = nw; height = nh;
                node.setPosition(0,0,nw,nh);
                node.setRenderEffect(Build.VERSION.SDK_INT >= 33 ? Lens.build(nw,nh,radius/2,blur) : blur);
            }
            Canvas canvas = node.beginRecording();
            try {
                // A transparent message list would leak unfiltered text and the view's own elevation shadow.
                canvas.drawColor(base);
                canvas.scale(.5f,.5f);
                canvas.translate(dx - view.getScrollX(),dy - view.getScrollY());
                view.draw(canvas);
            } finally { node.endRecording(); }
        }
        void draw(Canvas canvas) {
            canvas.scale(2,2);
            canvas.drawRenderNode(node);
        }
        void release() { node.discardDisplayList(); }
    }

    /** A fixed-size sample window avoids creating a new effect on each frame of a press. */
    @android.annotation.TargetApi(33)
    static final class Magnifier {
        private final android.graphics.RenderNode node = new android.graphics.RenderNode("Selection lens");
        private float left, top;

        Canvas begin(float x, float y, int w, int h, float zoom) {
            if (node.getWidth()!=w || node.getHeight()!=h) {
                node.setPosition(0,0,w,h);
                node.setRenderEffect(Lens.build(w,h,h*.5f,null));
            }
            left=x-w*.5f;
            top=y-h*.5f;
            Canvas content=node.beginRecording();
            content.translate(w*.5f,h*.5f);
            content.scale(zoom,zoom);
            content.translate(-x,-y);
            return content;
        }

        void draw(Canvas canvas) {
            node.endRecording();
            int save=canvas.save();
            canvas.translate(left,top);
            canvas.drawRenderNode(node);
            canvas.restoreToCount(save);
        }
        void release() { node.discardDisplayList(); }
    }
    @android.annotation.TargetApi(33)
    private static final class Lens {
        private static final String SOURCE =
                "uniform shader content; uniform float2 extent; uniform float radius;" +
                "half4 main(float2 p) {" +
                "float2 q=p-extent; float2 v=abs(q)-extent+radius;" +
                "float2 edge=max(v,float2(0.0)); float len=length(edge);" +
                "float t=smoothstep(radius*0.33,radius,len);" +
                "float2 sampleAt=p-sign(q)*edge/max(len,0.001)*radius*0.29*t*t;" +
                "half4 color=content.eval(sampleAt);" +
                "half gray=dot(color.rgb,half3(0.2126,0.7152,0.0722));" +
                "return half4(clamp(mix(half3(gray),color.rgb,1.36),0.0,color.a),color.a); }";
        static android.graphics.RenderEffect build(int w, int h, float radius, android.graphics.RenderEffect blur) {
            try {
                android.graphics.RuntimeShader shader = new android.graphics.RuntimeShader(SOURCE);
                shader.setFloatUniform("extent",w*.5f,h*.5f);
                shader.setFloatUniform("radius",Math.min(radius,h*.5f));
                android.graphics.RenderEffect lens = android.graphics.RenderEffect.createRuntimeShaderEffect(shader,"content");
                return blur==null ? lens : android.graphics.RenderEffect.createChainEffect(lens,blur);
            } catch (IllegalArgumentException unsupported) { return blur; }
        }
    }
}
