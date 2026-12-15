package dev.physicalcamera;

public final class RemixItemCapture {
    private static final ThreadLocal<Integer> EQUIPMENT = new ThreadLocal<>();

    private RemixItemCapture() {}

    public static int vertexLimit() {
        var limit = EQUIPMENT.get();
        return limit == null ? 0 : limit;
    }

    public static int begin(boolean equipment, int hdVertexLimit) {
        int previous = vertexLimit();
        int limit = equipment ? Math.max(hdVertexLimit,262_144) : 0;
        if (limit != previous) set(limit);
        return previous;
    }

    public static void end(int previous) {
        if (previous != vertexLimit()) set(previous);
    }

    private static void set(int limit) {
        if (limit != 0) EQUIPMENT.set(limit);
        else EQUIPMENT.remove();
    }
}
