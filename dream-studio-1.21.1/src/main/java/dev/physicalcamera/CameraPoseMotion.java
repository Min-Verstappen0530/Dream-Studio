package dev.physicalcamera;

final class CameraPoseMotion {
    private static final float TRAVEL_NANOS = 360_000_000f;
    private static final float RELEASE_NANOS = 160_000_000f;
    private boolean raised;
    private float from;
    private long changed, released;

    void aim(boolean next) {
        if (raised == next) return;
        long now = System.nanoTime();
        from = progress(now);
        changed = now;
        raised = next;
    }

    private float progress(long now) {
        float elapsed = (now-changed)/TRAVEL_NANOS;
        return raised ? Math.min(1,from+elapsed) : Math.max(0,from-elapsed);
    }

    float lift() {
        float t = progress(System.nanoTime());
        return t*t*(3-2*t);
    }

    void shutter() { released = System.nanoTime(); }

    float release() {
        if (released == 0) return 0;
        float t = CameraMath.clamp((System.nanoTime()-released)/RELEASE_NANOS,0,1);
        return t < .25f ? t*4 : (1-t)/.75f;
    }
}
