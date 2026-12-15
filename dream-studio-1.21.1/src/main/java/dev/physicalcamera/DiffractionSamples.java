package dev.physicalcamera;

/** Low-discrepancy samples of a circular Airy pattern truncated beyond the first rings. */
final class DiffractionSamples {
    static double[][] build(int count) {
        int shift = Integer.SIZE-Integer.numberOfTrailingZeros(count);
        int bins = 4096;
        double max = 22, step = max/bins;
        double[] integral = new double[bins+1];
        for (int i = 1; i <= bins; i++) {
            double x = (i-.5)*step;
            double amplitude = 2*besselJ1(x)/x;
            integral[i] = integral[i-1]+x*amplitude*amplitude;
        }
        double[][] offsets = new double[2][count];
        double angleStep = CameraMath.TAU*(Math.sqrt(2)-1);
        for (int i = 0; i < count; i++) {
            double target = ((Integer.reverse((i*65+29)%count) >>> shift)+.5)*integral[bins]/count;
            int high = java.util.Arrays.binarySearch(integral,target);
            if (high < 0) high = -high-1;
            double fraction = (target-integral[high-1])/(integral[high]-integral[high-1]);
            double radius = (high-1+fraction)*step/3.831705970;
            double angle = (i+.5)*angleStep;
            offsets[0][i] = radius*Math.cos(angle);
            offsets[1][i] = radius*Math.sin(angle);
        }
        return offsets;
    }

    private static double besselJ1(double x) {
        double term = x*.5, sum = term;
        for (int i = 1; i < 64; i++) {
            term *= -.25*x*x/(i*(i+1));
            sum += term;
            if (Math.abs(term) < 1e-17) break;
        }
        return sum;
    }

    private DiffractionSamples() {}
}
