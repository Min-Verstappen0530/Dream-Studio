package dev.physicalcamera;

/** Estimates scene radiance relative to the EV100 15 daylight reference. */
record SceneRadiometry(double scale) {
    static final SceneRadiometry UNCALIBRATED = new SceneRadiometry(1);

    static double skyScale(long ticks, double rain, double thunder) {
        double sun = Math.cos(2*Math.PI*(Math.floorMod(ticks,24000)-6000)/24000);
        double clear = sun > 0 ? Math.max(1.0/128,Math.pow(sun,.65))
                : Math.scalb(1,-18) + Math.exp(35*sun)/128;
        return clear*Math.pow(2,-1.5*rain-thunder);
    }

}
