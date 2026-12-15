package dev.physicalcamera;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

/** Nikon WO2021117563A1 example 4, with Lens Bench zoom and pupil tables. Lengths are in mm. */
final class Z1424Prescription {
    private static final int STOP = 14, FRONT_MOTOR = 7, REAR_MOTOR = 10, BACK_FOCUS = 27;
    private static final double GREEN = 550;
    private static final double[] SPHERICAL = {};
    // Radius and axial air gap or thickness.
    private static final double[][] SURFACES = {
            {  151.5,     3},
            {  16.04, 13.37},
            {  88.74,     2},
            {  27.44,    10},
            { -74.77,   1.5},
            {  57.87,  0.15},
            {  37.08,  5.77},
            {-644.56,     0},
            {  32.64,   1.1},
            {  19.01,   5.3},
            {  210.3,     0},
            {  28.61,   1.1},
            {  18.19,  6.08},
            {  522.9,  1.95},
            {      0,  2.88},
            { -66.86,   1.1},
            {  25.72,  5.35},
            {  -78.7,   0.4},
            {  24.36,  6.27},
            { -54.74,  0.15},
            {   43.1,   1.1},
            {   16.9,   4.4},
            {  73.95,   0.2},
            {  31.23,  5.73},
            {  -23.2,   1.1},
            {  55.41,  3.93},
            { -68.43,     2},
            { -54.15,     0},
            {      0,   1.6},
            {      0,  0.97}
    };
    private static final int[] GLASS = {
            0,-1,1,-1,2,-1,3,-1,4,5,-1,6,7,-1,-1,
            8,9,-1,2,-1,10,2,-1,2,10,-1,11,-1,12,-1
    };
    // Manufacturer refractive-index coefficients for the glass IDs in Lens Bench.
    private static final int[] DISPERSION_POWERS = {0,2,-2,-4,-6,-8,4,-10,-12};
    private static final double[][] DISPERSION = {
            {2.486782,-.01069451,.01386784,.0001285995,8.041325e-6,-1.649178e-7,-.0001215875}, // Q-SK55S
            {2.971843,-.01265697,.0232616,.0004033163,6.858716e-6,3.740169e-7,-.0001627238}, // Q-LAFPH1S
            {2.220161,-.005007255,.008420888,7.023275e-5,2.470079e-6,-6.50002e-8,-3.555071e-5}, // J-FKH1
            {2.921905,-.01319135,.0327997,.0007009502,.0001241691,-1.123596e-5,-7.942863e-5,9.110529e-7}, // J-KZFH9
            {3.810717,-.01637379,.05836729,.004127261,-.0005522291,.0001413028,0,-1.455179e-5,7.444268e-7}, // J-LASFH17
            {2.637684,-.01047815,.0239749,.001928565,-.0003667337,7.714998e-5,0,-7.464988e-6,3.252519e-7}, // J-SF2
            {3.277107,-.01204809,.04701738,.0009579127,.0002824099,-2.899311e-5,-.0001050669,2.518624e-6}, // J-LASFH23
            {2.504531,-.01015978,.01277233,.0001338606,3.372854e-6,-2.56491e-8,-.0001086531}, // J-PSKH4
            {3.670123,-.01394429,.04844345,.0009506872,.0001818078,-1.626183e-5,-.0001363613,1.339399e-6}, // J-LASFH21
            {3.250893,-.01332441,.0484041,.003263837,-.0004014707,.0001165832,0,-1.272425e-5,6.961718e-7}, // J-SF03
            {3.274584,-.01327521,.03119331,.0007115038,3.513346e-6,1.885602e-6,-.000135438}, // J-LASF05
            {3.325527,-.01327061,.03398996,.0008112094,5.79663e-6,2.351459e-6,-.000149121}, // Q-LASFH58S
            {2.271109,-.009389884,.01095722,.0001202101,3.310798e-6,-1.482356e-8,-.0001002771} // J-BK7A
    };
    private static final double[] SURFACE_1 = {0.0000045,-3.56e-9,2.17e-12,-5.59e-16};
    private static final double[] SURFACE_2 = {0.00000363,7.91e-9,2.28e-11,-1.36e-13,1.21e-16};
    private static final double[] SURFACE_4 = {0.0000215,2.23e-8,2.16e-11,1.77e-13,-1e-16};
    private static final double[] SURFACE_27 = {-0.0000241,-4.89e-8,-1.02e-10,-7.59e-13,-3.14e-15};
    private static final double[] GREEN_INDEX = indices(GREEN);
    private static final Cam CAM = read();

    private record Matrix(double a, double b, double c, double d) {
        double focal() { return -1/c; }
        double backFocus() { return -a/c; }
    }

    private record Cam(double[][] zoom, double[][][] pupil) {}

    record Layout(double[] gaps, double sensorZ, double focal, double stopRadius, double modelFocal)
            implements PhysicalZoomImaging.Layout {
        @Override public int stopIndex() { return STOP; }

        @Override public SequentialLens.Surface[] surfaces(double wavelength) {
            var surfaces = new SequentialLens.Surface[SURFACES.length];
            var indices = wavelength == GREEN ? GREEN_INDEX : indices(wavelength);
            double z = 0;
            for (int i = 0; i < surfaces.length; i++) {
                double[] asphere = switch (i) {
                    case 0 -> SURFACE_1;
                    case 1 -> SURFACE_2;
                    case 3 -> SURFACE_4;
                    case 26 -> SURFACE_27;
                    default -> SPHERICAL;
                };
                // This patent uses the coefficient under the radical directly.
                double conic = i == 1 || i == 3 ? 0 : 1;
                surfaces[i] = new SequentialLens.Surface(z,curvature(i),conic,asphere,indices[i]);
                z += gaps[i];
            }
            return surfaces;
        }

        Pupil pupil(double heightMm, double aperture) {
            var rows = CAM.pupil;
            int z = 0;
            while (z+2 < rows.length && modelFocal > rows[z+1][0][0]) z++;
            double zoom = fraction(rows[z][0][0],rows[z+1][0][0],modelFocal);
            int h = 0;
            while (h+2 < rows[z].length && heightMm > rows[z][h+1][1]) h++;
            double field = fraction(rows[z][h][1],rows[z][h+1][1],heightMm);
            double upper = pupilValue(rows,z,h,2,zoom,field), lower = pupilValue(rows,z,h,3,zoom,field);
            double sagittalUpper = pupilValue(rows,z,h,4,zoom,field);
            double sagittalLower = pupilValue(rows,z,h,5,zoom,field);
            return new Pupil(.5*(upper-lower),1-.5*(upper+lower),1-.5*(sagittalUpper+sagittalLower),
                    Math.min(1,2.91/aperture));
        }
    }

    record Pupil(double center, double radial, double tangent, double opening) {
        boolean transmits(double x, double y) {
            // Normalize to the open stop and keep the asymmetric part of the pupil.
            double r = (opening*x-center)/radial, t = opening*y/tangent;
            return r*r+t*t <= 1;
        }
    }

    static Layout at(double markedFocal, double focusMetres, double aperture) {
        double[] gaps = new double[SURFACES.length];
        for (int i = 0; i < gaps.length; i++) gaps[i] = SURFACES[i][1];
        var rows = CAM.zoom;
        double motorFocal = mix(rows[0][0],rows[rows.length-1][0],CameraMath.clamp((markedFocal-14)/10,0,1));
        int hi = rows.length-1, lo = 0;
        while (hi-lo > 1) {
            int mid = (lo+hi)/2;
            if (rows[mid][0] <= motorFocal) lo = mid;
            else hi = mid;
        }
        double zoom = fraction(rows[lo][0],rows[hi][0],motorFocal);
        gaps[FRONT_MOTOR] = mix(rows[lo][1],rows[hi][1],zoom);
        gaps[REAR_MOTOR] = mix(rows[lo][2],rows[hi][2],zoom);
        gaps[BACK_FOCUS] = mix(rows[lo][3],rows[hi][3],zoom);

        // The zoom table ends at a plane-parallel cover. Keep the physical
        // back focus after refocusing that prescription to the green band.
        int last = gaps.length-1;
        var infinity = matrix(gaps,last);
        gaps[last] = infinity.backFocus();
        double sensorZ = Arrays.stream(gaps).sum();
        double distance = Math.max(.28,focusMetres)*1000-sensorZ;
        if (Double.isFinite(distance)) {
            double front = gaps[FRONT_MOTOR], rear = gaps[REAR_MOTOR], inverse = 1/distance;
            double low = 0, high = rear-.12;
            double lowError = focusError(gaps,inverse);
            for (int i = 0; i < 27; i++) {
                double shift = (low+high)*.5;
                gaps[FRONT_MOTOR] = front+shift;
                gaps[REAR_MOTOR] = rear-shift;
                if (focusError(gaps,inverse)*lowError > 0) low = shift;
                else high = shift;
            }
        }
        double stopRadius = Math.abs(matrix(gaps,STOP).a)*infinity.focal()/(2*aperture);
        var layout = new Layout(gaps,sensorZ,infinity.focal(),stopRadius,motorFocal);
        // Balance the residual spherical aberration across the actual stop.
        // A paraxial focus alone is visibly soft at 14 mm and f/2.8.
        double adjustment = PhysicalZoomImaging.focusTrim(layout,1/Math.max(.28,focusMetres),Double.POSITIVE_INFINITY,.15);
        gaps[last] += adjustment;
        return new Layout(gaps,sensorZ+adjustment,infinity.focal(),stopRadius,motorFocal);
    }

    private static double focusError(double[] gaps, double inverse) {
        int last = gaps.length-1;
        var lens = matrix(gaps,last);
        return lens.a+lens.b*inverse+gaps[last]*(lens.c+lens.d*inverse);
    }

    private static double pupilValue(double[][][] rows, int z, int h, int column, double zoom, double field) {
        double wide = mix(rows[z][h][column],rows[z][h+1][column],field);
        double tele = mix(rows[z+1][h][column],rows[z+1][h+1][column],field);
        return mix(wide,tele,zoom);
    }

    private static double fraction(double low, double high, double value) {
        return CameraMath.clamp((value-low)/(high-low),0,1);
    }

    private static double mix(double low, double high, double weight) { return Math.fma(high-low,weight,low); }

    private static double curvature(int i) { return SURFACES[i][0] == 0 ? 0 : 1/SURFACES[i][0]; }

    private static double[] indices(double wavelength) {
        double microns = wavelength*.001;
        var indices = new double[GLASS.length];
        for (int i = 0; i < GLASS.length; i++) {
            if (GLASS[i] < 0) {
                indices[i] = 1;
                continue;
            }
            var coefficients = DISPERSION[GLASS[i]];
            double squared = 0;
            for (int j = 0; j < coefficients.length; j++) {
                squared += coefficients[j]*Math.pow(microns,DISPERSION_POWERS[j]);
            }
            indices[i] = Math.sqrt(squared);
        }
        return indices;
    }

    private static Matrix matrix(double[] gaps, int end) {
        double a = 1, b = 0, c = 0, d = 1, before = 1;
        for (int i = 0; i <= end; i++) {
            double after = GREEN_INDEX[i];
            double power = (after-before)*curvature(i);
            c -= power*a;
            d -= power*b;
            if (i == end) break;
            double travel = gaps[i]/after;
            a += travel*c;
            b += travel*d;
            before = after;
        }
        return new Matrix(a,b,c,d);
    }

    private static Cam read() {
        var zoom = new ArrayList<double[]>();
        var pupils = new ArrayList<ArrayList<double[]>>();
        var stream = Z1424Prescription.class.getResourceAsStream("/assets/physical_camera/optics/nikon-z14-24-cam.csv");
        if (stream == null) throw new IllegalStateException("Missing Nikon Z 14–24 cam data");
        try (var reader = new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#") || line.isBlank()) continue;
                var cells = line.split(",");
                double[] row = Arrays.stream(cells,1,cells.length).mapToDouble(Double::parseDouble).toArray();
                if (cells[0].equals("Z") && row.length == 4) {
                    zoom.add(row);
                } else if (cells[0].equals("P") && row.length == 6) {
                    if (row[1] == 0) pupils.add(new ArrayList<>());
                    pupils.get(pupils.size() - 1).add(row);
                } else {
                    throw new IOException("Unexpected cam row: "+line);
                }
            }
            if (zoom.size() != 161 || pupils.size() != 5 || pupils.stream().anyMatch(field -> field.size() != 6)) {
                throw new IOException("Incomplete Z 14–24 cam data");
            }
            return new Cam(zoom.toArray(double[][]::new),
                    pupils.stream().map(rows -> rows.toArray(double[][]::new)).toArray(double[][][]::new));
        } catch (IOException | RuntimeException error) {
            throw new IllegalStateException("Could not load Nikon Z 14–24 cam data",error);
        }
    }

    private Z1424Prescription() {}
}
