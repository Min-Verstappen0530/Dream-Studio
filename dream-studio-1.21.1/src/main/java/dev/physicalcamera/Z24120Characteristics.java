package dev.physicalcamera;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;

/** Measured image-space characteristics, independent of the traced pupil. */
final class Z24120Characteristics {
    private static final int STEPS = 1024;
    private static final LinkedHashMap<Settings,Z24120Characteristics> CACHE = new LinkedHashMap<>(12,.75f,true);

    private record Calibration(double[] geometryFocals, double[] shadingFocals, double[] apertures,
                               double[][] geometry, double[][][] shading) {}

    private static final Calibration STANDARD = read("nikon-z24-120-lensfun.csv",
            new double[]{24,28,35,50,70,85,120},new double[]{24,28,35,50,70,85,120},
            new double[]{4,5.6,8,11,16,22});

    private static final class LongZoom {
        static final Calibration DATA = read("nikon-z100-400-lensfun.csv",
                new double[]{100,135,200,300,400},new double[]{100,135,200,300,400},
                new double[]{4.5,4.8,5,5.3,5.6,8,11,16,22,32});
    }

    private static final class Ultrawide {
        static final Calibration DATA = read("nikon-z14-24-lensfun.csv",
                new double[]{14,16.5,19,21.5,24},new double[]{14,16,18,20,24},
                new double[]{2.8,4,5.6,8,22});
    }

    private record Settings(ZoomLens lens, double focal, double aperture, double cornerMm) {}
    private final float[][] mapping = new float[3][STEPS+1];
    private final float[] transmission = new float[STEPS+1];

    static synchronized Z24120Characteristics at(double focal, double aperture, SensorFormat sensor, double aspect) {
        return at(ZoomLens.Z24_120,focal,aperture,sensor,aspect);
    }

    static synchronized Z24120Characteristics at(ZoomLens lens, double focal, double aperture, SensorFormat sensor, double aspect) {
        double corner = .5*sensor.gateWidth(aspect)*Math.hypot(1,1/aspect);
        var key = new Settings(lens,focal,aperture,corner);
        var profile = CACHE.get(key);
        if (profile != null) return profile;
        profile = new Z24120Characteristics(lens == ZoomLens.Z14_24 ? Ultrawide.DATA
                : lens == ZoomLens.Z100_400 ? LongZoom.DATA : STANDARD,focal,aperture,corner);
        CACHE.put(key,profile);
        if (CACHE.size() > 12) CACHE.remove(CACHE.keySet().iterator().next());
        return profile;
    }

    private Z24120Characteristics(Calibration table, double focal, double aperture, double cornerMm) {
        int z = interval(table.geometryFocals,focal), v = interval(table.shadingFocals,focal);
        int a = interval(table.apertures,aperture);
        double zoom = fraction(table.geometryFocals,z,focal), shadingZoom = fraction(table.shadingFocals,v,focal);
        double stop = fraction(table.apertures,a,aperture);
        double[] g = new double[5], k = new double[3];
        for (int i = 0; i < g.length; i++) {
            g[i] = mix(table.geometry[z][i],table.geometry[z+1][i],zoom);
        }
        for (int i = 0; i < k.length; i++) {
            double open = mix(table.shading[v][a][i],table.shading[v+1][a][i],shadingZoom);
            double closed = mix(table.shading[v][a+1][i],table.shading[v+1][a+1][i],shadingZoom);
            k[i] = mix(open,closed,stop);
        }
        double paRadiusSquared = Math.pow(cornerMm/Math.hypot(18,12),2);
        double maxScale = 1;
        for (int i = 0; i <= STEPS; i++) {
            double squaredField = i/(double)STEPS;
            // PTLens uses the calibration half-height. PA uses the FX half-diagonal.
            double rd = Math.sqrt(squaredField)*cornerMm/12;
            double r2 = squaredField*paRadiusSquared;
            transmission[i] = (float)CameraMath.clamp(1+r2*(k[0]+r2*(k[1]+r2*k[2])),0,1);
            for (int band = 0; band < 3; band++) {
                double tca = band == 1 ? 1 : g[band == 0 ? 3 : 4];
                double scale = inverseDistortionScale(rd/tca,g)/tca;
                mapping[band][i] = (float)scale;
                maxScale = Math.max(maxScale,scale);
            }
        }
        // Fit the simulated raw mapping to the captured rectilinear frame.
        for (float[] band : mapping) {
            for (int i = 0; i < band.length; i++) band[i] /= maxScale;
        }
    }

    double sourceScale(double squaredField, int band) { return lookup(mapping[band],squaredField); }
    double transmission(double squaredField) { return lookup(transmission,squaredField); }

    private static double inverseDistortionScale(double rd, double[] g) {
        if (rd == 0) return 1;
        double a = g[0], b = g[1], c = g[2], d = 1-a-b-c;
        double r = rd/d;
        // The documented polynomial maps rectilinear radius to distorted radius.
        // Invert it for the camera and restore the unit paraxial scale.
        for (int i = 0; i < 8; i++) {
            double value = r*(d+r*(c+r*(b+r*a)));
            double derivative = d+r*(2*c+r*(3*b+r*4*a));
            r -= (value-rd)/derivative;
        }
        return d*r/rd;
    }

    private static Calibration read(String data, double[] geometryFocals, double[] shadingFocals, double[] apertures) {
        var geometry = new double[geometryFocals.length][];
        var shading = new double[shadingFocals.length][apertures.length][];
        var stream = Z24120Characteristics.class.getResourceAsStream("/assets/physical_camera/optics/"+data);
        if (stream == null) throw new IllegalStateException("Missing calibration "+data);
        try (var reader = new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] cells = line.split(",");
                double focal = Double.parseDouble(cells[1]);
                if (cells[0].equals("D") && cells.length == 7) {
                    geometry[Arrays.binarySearch(geometryFocals,focal)] = numbers(cells,2);
                } else if (cells[0].equals("V") && cells.length == 6) {
                    int z = Arrays.binarySearch(shadingFocals,focal);
                    int a = Arrays.binarySearch(apertures,Double.parseDouble(cells[2]));
                    shading[z][a] = numbers(cells,3);
                } else {
                    throw new IOException("Unexpected calibration row: "+line);
                }
            }
            if (Arrays.stream(geometry).anyMatch(java.util.Objects::isNull)
                    || Arrays.stream(shading).flatMap(Arrays::stream).anyMatch(java.util.Objects::isNull)) {
                throw new IOException("Incomplete calibration "+data);
            }
            return new Calibration(geometryFocals,shadingFocals,apertures,geometry,shading);
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Could not read calibration "+data,e);
        }
    }

    private static double[] numbers(String[] cells, int start) {
        return Arrays.stream(cells,start,cells.length).mapToDouble(Double::parseDouble).toArray();
    }

    private static double lookup(float[] values, double squaredField) {
        double position = CameraMath.clamp(squaredField,0,1)*STEPS;
        int low = Math.min((int)position,STEPS-1);
        return mix(values[low],values[low+1],position-low);
    }

    private static int interval(double[] marks, double value) {
        int i = 0;
        while (i+2 < marks.length && value > marks[i+1]) i++;
        return i;
    }

    private static double fraction(double[] marks, int i, double value) {
        return CameraMath.clamp((value-marks[i])/(marks[i+1]-marks[i]),0,1);
    }

    private static double mix(double a, double b, double w) { return Math.fma(b-a,w,a); }
}
