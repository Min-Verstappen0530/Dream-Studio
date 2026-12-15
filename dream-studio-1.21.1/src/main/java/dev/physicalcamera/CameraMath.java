package dev.physicalcamera;

/** Numeric operations shared by the Java 17 and newer game builds. */
public final class CameraMath {
    static final double TAU = 2 * Math.PI;

    private CameraMath() {}

    public static int clamp(long value, int min, int max) {
        return (int) clamp(value, (long) min, max);
    }

    public static long clamp(long value, long min, long max) {
        if (min > max) throw new IllegalArgumentException("Inverted clamp bounds");
        return Math.min(max, Math.max(min, value));
    }

    public static float clamp(float value, float min, float max) {
        if (Float.isNaN(min) || Float.isNaN(max) || Float.compare(min, max) > 0) {
            throw new IllegalArgumentException("Invalid clamp bounds");
        }
        return Math.min(max, Math.max(min, value));
    }

    public static double clamp(double value, double min, double max) {
        if (Double.isNaN(min) || Double.isNaN(max) || Double.compare(min, max) > 0) {
            throw new IllegalArgumentException("Invalid clamp bounds");
        }
        return Math.min(max, Math.max(min, value));
    }
}
