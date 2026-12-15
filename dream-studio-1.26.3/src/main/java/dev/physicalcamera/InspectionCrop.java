package dev.physicalcamera;

/** Window into the original image, in normalized sensor coordinates. */
final class InspectionCrop {
    private int level;
    private double centerX = .5, centerY = .5;

    int magnification() { return 1 << level; }
    boolean enlarged() { return level > 0; }
    double sourceX(double u) { return centerX+(u-.5)/magnification(); }
    double sourceY(double v) { return centerY+(v-.5)/magnification(); }
    double displayX(double u) { return (u-centerX)*magnification()+.5; }
    double displayY(double v) { return (v-centerY)*magnification()+.5; }

    void zoom(int step, double anchorX, double anchorY) {
        int next = Math.clamp(level+step,0,3);
        if (next == level) return;
        if (level == 0) { centerX = anchorX; centerY = anchorY; }
        level = next;
        constrain();
    }

    void pan(int dx, int dy) {
        centerX += dx*.25/magnification();
        centerY += dy*.25/magnification();
        constrain();
    }

    void reset() { level = 0; centerX = centerY = .5; }

    private void constrain() {
        double margin = .5/magnification();
        centerX = Math.clamp(centerX,margin,1-margin);
        centerY = Math.clamp(centerY,margin,1-margin);
    }
}
