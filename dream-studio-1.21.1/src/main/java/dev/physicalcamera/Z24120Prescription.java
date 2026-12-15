package dev.physicalcamera;

/** Nikon WO2022259649A1, example 5, table 5. Distances and radii are in mm. */
final class Z24120Prescription {
    static final int STOP = 11;
    private static final int FOCUS_G5 = 20, FOCUS_G6 = 24, AFTER_G6 = 26;
    private static final double WIDE = 24.70, TELE = 116.50;
    private static final double FRAUNHOFER = 587.6;
    private static final double[] SPHERICAL = {};
    // radius, wide gap, tele gap, refractive index at the d line, Abbe number
    private static final double[][] TABLE = {
            {61.204,   1.800,  1.800, 1.903660,31.27},
            {43.500,   9.290,  9.290, 1.618000,63.34},
            {599.325,  1.525, 46.708, 1,0},
            {8892.243, 1.400,  1.400, 1.775030,47.31},
            {21.486,   7.770,  7.770, 1,0},
            {-67.187,  1.500,  1.500, 1.834000,37.18},
            {139.906,   .230,   .230, 1,0},
            {60.170,   4.730,  4.730, 1.854510,25.15},
            {-60.170,  1.960,  1.960, 1,0},
            {-27.165,  1.100,  1.100, 1.497820,82.57},
            {-128.171,24.145,  2.370, 1,0},
            {0,         .880,   .880, 1,0},
            {34.508,   3.660,  3.660, 1.593060,66.97},
            {131.359,   .200,   .200, 1,0},
            {51.576,   2.030,  2.030, 1.618000,63.34},
            {76.388,   9.007,  1.400, 1,0},
            {33.398,   5.600,  5.600, 1.497820,82.57},
            {-112.939, 1.450,  1.450, 1,0},
            {51.317,   1.100,  1.100, 1.900430,37.38},
            {17.933,   6.550,  6.550, 1.497820,82.57},
            {1939.354, 6.277, 18.040, 1,0},
            {-28.100,  1.100,  1.100, 1.784720,25.64},
            {-52.294,   .200,   .200, 1,0},
            {156.708,  4.090,  4.090, 1.772500,49.62},
            {-53.421,  2.000,  5.177, 1,0},
            {-214.076, 3.800,  3.800, 1.553320,71.67},
            {-36.775,  9.107,  1.773, 1,0},
            {-43.094,  1.300,  1.300, 1.775030,47.31},
            {37.433,   3.600,  3.600, 1.922860,20.88},
            {81.956,  13.555, 45.147, 1,0}
    };
    private static final double[] S4 = {6.78e-6,-9.11e-9,2.14e-11,-6.61e-15,-7.48e-17,1.46e-19};
    private static final double[] S13 = {-7.33e-6,1.12e-9,-3.78e-12,-5.24e-15};
    private static final double[] S27 = {1.69e-5,-8.63e-9,5.71e-12,-9.88e-15};
    private static final double[] S28 = {2.41e-6,1.50e-9,-1.37e-10,6.99e-13,-1.28e-15,-1.88e-19};
    private static final int[] MOVING_GAPS = {2,10,15,20,24,26};
    private static final double[] CAM_MARKS = {24,28,35,45,55,67,80,95,108,120};
    // Intermediate refinements minimise traced spot variance while penalising
    // excess travel and changes to focal length. Patent endpoints are fixed.
    private static final double[][] CAM_CORRECTIONS = {
            {0,0,0,0,0,0},
            {.088576,.470834,.548387,.392835,-.128571,-.303843},
            {-.206588,.316120,.832297,.308274,-.328259,-.215455},
            {-.475761,.072279,1.138720,-.158805,-.050777,-.153400},
            {-1.068120,-.061279,1.096151,-.346171,.036271,-.174000},
            {-.659027,-.295175,1.157094,-1.038362,.590341,.012347},
            {-.878325,-.460713,.897259,-1.188017,.741177,.151463},
            {-.722247,-.182731,.577807,-.712278,.436441,-.019464},
            {-.465590,.228354,.410993,-.099812,.101934,-.375237},
            {0,0,0,0,0,0}
    };

    record Layout(double[] gaps, double sensorZ, double focal, double stopRadius) implements PhysicalZoomImaging.Layout {
        @Override public int stopIndex() { return STOP; }

        @Override public SequentialLens.Surface[] surfaces(double wavelength) {
            var result = new SequentialLens.Surface[TABLE.length];
            double z = 0;
            for (int i = 0; i < result.length; i++) {
                double[] even = switch (i) {
                    case 3 -> S4;
                    case 12 -> S13;
                    case 26 -> S27;
                    case 27 -> S28;
                    default -> SPHERICAL;
                };
                // The four zero entries use a spherical base (standard conic
                // k=0), as verified by the endpoint spot-size calculation.
                result[i] = new SequentialLens.Surface(z,curvature(i),1,even,index(i,wavelength));
                z += gaps[i];
            }
            return result;
        }
    }

    private record Matrix(double a, double b, double c, double d) {
        double focal() { return -1/c; }
        double backFocus() { return -a/c; }
    }

    static Layout at(double markedFocal, double focusMetres, double fNumber) {
        double[] positions = zoomGaps(markedFocal);
        int i = 0;
        while (i < CAM_MARKS.length-2 && markedFocal > CAM_MARKS[i+1]) i++;
        double blend = CameraMath.clamp((markedFocal-CAM_MARKS[i])/(CAM_MARKS[i+1]-CAM_MARKS[i]),0,1);
        for (int j = 0; j < MOVING_GAPS.length; j++) {
            double wide = CAM_CORRECTIONS[i][j], tele = CAM_CORRECTIONS[i+1][j];
            positions[MOVING_GAPS[j]] += wide+blend*(tele-wide);
        }
        return fromGaps(positions,focusMetres,fNumber);
    }

    static double frontClearRadius(double markedFocal) {
        // An effective stop at the front surface fits the 120 mm point-light
        // silhouettes. The actual clear diameters are absent from the patent.
        double tele = CameraMath.clamp((markedFocal-85)/35,0,1);
        double blend = tele*tele*(3-2*tele);
        return 39+(24.4-39)*blend;
    }

    static double[] zoomGaps(double markedFocal) {
        double fraction = CameraMath.clamp((markedFocal-24)/96,0,1);
        double focal = WIDE+fraction*(TELE-WIDE);
        // Only endpoint group positions are tabulated. Solve a monotone zoom
        // position from the paraxial EFL of the interpolated air gaps.
        double lo = 0, hi = 1;
        for (int i = 0; i < 28; i++) {
            double mid = (lo+hi)*.5;
            if (matrix(gaps(mid),FRAUNHOFER,TABLE.length-1).focal() < focal) lo = mid;
            else hi = mid;
        }
        return gaps((lo+hi)*.5);
    }

    static Layout fromGaps(double[] positions, double focusMetres, double fNumber) {
        double[] gaps = positions.clone();
        int last = gaps.length-1;
        Matrix infinity = matrix(gaps,550,last);
        double stopRadius = Math.abs(matrix(gaps,FRAUNHOFER,STOP).a)*infinity.focal()/(2*fNumber);
        gaps[last] = infinity.backFocus();
        double sensorZ = 0;
        for (double gap : gaps) sensorZ += gap;
        double inverse = 1/(Math.max(.35,focusMetres)*1000-sensorZ);
        // Both focus groups move toward the object as described in example 5.
        // The joint travel split is inferred because no close-focus cam is tabulated.
        double front = gaps[FOCUS_G5], middle = gaps[FOCUS_G6], rear = gaps[AFTER_G6];
        double lo = 0;
        double hi = front-.25;
        for (int i = 0; i < 27; i++) {
            double shift = (lo+hi)*.5;
            gaps[FOCUS_G5] = front-shift;
            gaps[FOCUS_G6] = middle+.4*shift;
            gaps[AFTER_G6] = rear+.6*shift;
            Matrix focused = matrix(gaps,550,last);
            double error = focused.a+focused.b*inverse+gaps[last]*(focused.c+focused.d*inverse);
            if (error > 0) lo = shift;
            else hi = shift;
        }
        return new Layout(gaps,sensorZ,infinity.focal(),stopRadius);
    }

    static double[] endpoint(boolean tele) {
        double[] gaps = gaps(tele ? 1 : 0);
        Matrix m = matrix(gaps,FRAUNHOFER,gaps.length-1);
        return new double[]{m.focal(),m.backFocus()};
    }

    private static double[] gaps(double zoom) {
        double[] gaps = new double[TABLE.length];
        for (int i = 0; i < gaps.length; i++) gaps[i] = TABLE[i][1]+zoom*(TABLE[i][2]-TABLE[i][1]);
        return gaps;
    }

    private static double curvature(int i) { return TABLE[i][0] == 0 ? 0 : 1/TABLE[i][0]; }

    private static double index(int i, double nm) {
        double nd = TABLE[i][3], abbe = TABLE[i][4];
        if (abbe == 0) return nd;
        double dispersion = (nd-1)/abbe/(inverseSquare(486.13)-inverseSquare(656.27));
        return nd+dispersion*(inverseSquare(nm)-inverseSquare(FRAUNHOFER));
    }

    private static double inverseSquare(double x) { return 1/(x*x); }

    private static Matrix matrix(double[] gaps, double wavelength, int end) {
        double a = 1, b = 0, c = 0, d = 1, before = 1;
        for (int i = 0; i <= end; i++) {
            double after = index(i,wavelength);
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

    private Z24120Prescription() {}
}
