package dev.physicalcamera;

import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** RGB approximation to thin-film interference, evaluated once per item draw. */
public final class HdGlassCoating {
    public static final int TINT_MARKER = 0xffd5e8f3;

    private HdGlassCoating() {}

    public static boolean isOptical(float u, float v) {
        return v > 23f/512 && (v > .5f || u < .5f);
    }

    public static int tint(Matrix4fc pose, int light) {
        var opticalAxis = pose.transformDirection(0,0,1,new Vector3f());
        var view = new Vector3f(-pose.m30(),-pose.m31(),-pose.m32());
        if (view.lengthSquared() < .00001f) view.set(0,0,1);
        float cosine = Math.abs(opticalAxis.normalize().dot(view.normalize()));
        double refractionIndex = 1.43;
        double refractedCosine = Math.sqrt(Math.max(0,1-(1-cosine*cosine)/(refractionIndex*refractionIndex)));
        double opticalPathNm = 2*refractionIndex*194*refractedCosine;
        double daylight = ((light >>> 20)&15)/15.0;
        return 0xff000000 | band(opticalPathNm,620,1-.06*daylight)<<16
                | band(opticalPathNm,540,1)<<8 | band(opticalPathNm,460,.88+.12*daylight);
    }

    private static int band(double opticalPath, double wavelength, double light) {
        double interference = .5-.5*Math.cos(2*Math.PI*opticalPath/wavelength);
        return (int)Math.round(255*light*(.64+.36*interference));
    }
}
