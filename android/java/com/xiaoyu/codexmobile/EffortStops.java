package com.xiaoyu.codexmobile;

/** The infinite stop is separate from the regular scale. Time comes from the input event. */
final class EffortStops {
    static final long HOLD_MS = 1300;
    int regular, persistent;
    private int initial;
    private long holdStart = -1;
    private boolean leftStart;

    void bind(String[] levels) {
        int last = levels.length - 1;
        persistent = last >= 0 && "persistent".equals(levels[last]) ? last : -1;
        regular = levels.length - (persistent >= 0 ? 1 : 0);
        clearHold();
    }

    void begin(int index) {
        initial = index;
        leftStart = false;
        clearHold();
    }

    void clearHold() { holdStart = -1; }
    boolean holding() { return holdStart >= 0; }
    float progress(long now) {
        if (!holding()) return 0;
        return Math.max(0, Math.min(1, (now - holdStart) / (float) HOLD_MS));
    }

    float stop(int index, float end) {
        if (index < 0) return 0;
        if (index == persistent) return 1;
        return regular < 2 ? 0 : end * index / (regular - 1);
    }

    // Only the last regular thumb leans into the stationary infinity button.
    float thumb(float position, float end, long now) {
        if (!holding() || position < end || position >= 1) return position;
        float t = Math.min(1, progress(now) * 6);
        return position + (1 - position) * .44f * t * (2 - t);
    }

    int move(float position, float end, long now) {
        // The wider exit zone tolerates small finger movements during a hold.
        float boundary = end + (1-end) * (holding() ? .34f : .52f);
        if (persistent >= 0 && (regular == 0 || position >= boundary)) {
            if (initial == persistent && !leftStart) return persistent;
            if (!holding()) holdStart = now;
            return leftStart ? regular-1 : initial;
        }
        leftStart = true;
        clearHold();
        return Math.round(Math.min(1, Math.max(0,position/end)) * (regular-1));
    }

    int release(int preview, long now) {
        int result = !holding() ? preview : progress(now) >= 1 ? persistent : initial;
        clearHold();
        return result;
    }
}
