package dev.physicalcamera;

import java.util.Arrays;
import static dev.physicalcamera.Z100400Data.*;

/** Sequential Nikon 100–400 reconstruction from JP2022092388A example 1 and the Lens Bench cam.
 * Distances are measured from the film plane in metres at the public interface, internally in mm. */
final class Z100400Prescription {
    private static final int[] CAM_GAPS = {3,8,16,34,37,41,47};
    private static final int[] FOCUS_GAPS = {34,37,41};
    private static final int STOP = 25, COVER_GAP = 45;
    private static final double[] SPHERICAL = {};

    record Layout(double[] gaps, double focal, double sensorZ, double stopRadius, double modelFocal,
                  double open) implements PhysicalZoomImaging.Layout {
        public int stopIndex() { return STOP; }

        public SequentialLens.Surface[] surfaces(double wavelength) {
            int index = wavelength == 610 ? 2 : wavelength == 550 ? 3 : 4;
            var surfaces = new SequentialLens.Surface[SURFACES.length];
            double z = 0;
            for (int i=0;i<surfaces.length;i++) {
                var row = SURFACES[i];
                surfaces[i] = new SequentialLens.Surface(z,row[0],1,SPHERICAL,row[index]);
                z += gaps[i];
            }
            return surfaces;
        }

        Z1424Prescription.Pupil pupil(double height, double aperture) {
            int z = interval(PUPIL_FOCALS,modelFocal);
            double weight = fraction(PUPIL_FOCALS[z],PUPIL_FOCALS[z+1],modelFocal);
            double[] v = interpolate(PUPIL[z],PUPIL[z+1],height,weight);
            return new Z1424Prescription.Pupil((v[0]-v[1])*.5,1-(v[0]+v[1])*.5,
                    1-(v[2]+v[3])*.5,Math.min(1,open/aperture));
        }
    }

    static Layout at(double mark,double focus,double aperture) {
        double model = mark <= 200 ? mix(103.120868,200.14,(mark-100)/100)
                                   : mix(200.14,388.455329,(mark-200)/200);
        double[] gaps = Arrays.stream(SURFACES).mapToDouble(row -> row[1]).toArray();
        for (int i=0;i<CAM_GAPS.length;i++) gaps[CAM_GAPS[i]] = sample(ZOOM,model,i+1);
        double distance = 1000*Math.max(ZoomLens.Z100_400.minFocus(mark),focus);
        double sensor = Arrays.stream(gaps).sum();
        double inverse = 1/(distance-sensor);
        int z = interval(FOCUS_FOCALS,model);
        double blend = fraction(FOCUS_FOCALS[z],FOCUS_FOCALS[z+1],model);
        double[] motor = interpolate(FOCUS[z],FOCUS[z+1],inverse,blend);
        // Beyond the last calibrated distance continue the two motor movements.
        // Keep both moving groups apart and preserve the total length of the train.
        double[] nominal = gaps.clone();
        double low=0, high=2;
        double sign=focusError(gaps,inverse);
        // Follow the tabulated two-group trajectory until the conjugates match.
        for (int i=0;i<28;i++) {
            double gain=(low+high)*.5;
            double middle=Math.max(3.5-nominal[37],gain*motor[1]);
            double first=Math.min(gain*motor[0],nominal[41]-1.5-middle);
            gaps[34]=nominal[34]+first;
            gaps[37]=nominal[37]+middle;
            gaps[41]=nominal[41]-first-middle;
            if (focusError(gaps,inverse)*sign>0) low=gain;
            else high=gain;
        }
        double[] matrix = matrix(gaps,COVER_GAP);
        // The plane-parallel cover moves with the sensor in this residual refocus.
        // Solve the finite-conjugate condition at the requested sensor-to-object distance.
        for (int iteration=0;iteration<8;iteration++) {
            inverse = 1/(distance-sensor);
            double rear = -(matrix[0]+matrix[1]*inverse)/(matrix[2]+matrix[3]*inverse);
            double gap = rear-gaps[46]/SURFACES[46][3]-gaps[47];
            sensor += gap-gaps[COVER_GAP];
            gaps[COVER_GAP] = gap;
        }
        double focal = -1/matrix[2];
        double open = ZoomLens.Z100_400.wideOpen(mark);
        // Stop at infinity determines the physical iris; focusing changes working f-number.
        double infinityFocal = model;
        double stop = Math.abs(matrix(gaps,STOP)[0])*infinityFocal/(2*aperture);
        var layout = new Layout(gaps,focal,sensor,stop,model,open);
        double trim = PhysicalZoomImaging.focusTrim(layout,1/(distance*.001),Double.POSITIVE_INFINITY,.25);
        gaps[COVER_GAP] += trim;
        return new Layout(gaps,focal,sensor+trim,stop,model,open);
    }

    private static double focusError(double[] gaps,double inverse) {
        double[] m=matrix(gaps,47);
        return m[0]+m[1]*inverse+gaps[47]*(m[2]+m[3]*inverse);
    }

    private static double[] matrix(double[] gaps,int end) {
        double a=1,b=0,c=0,d=1,before=1;
        for (int i=0;i<=end;i++) {
            double after=SURFACES[i][3], power=(after-before)*SURFACES[i][0];
            c-=power*a;
            d-=power*b;
            if (i<end) {
                a+=gaps[i]*c/after;
                b+=gaps[i]*d/after;
            }
            before=after;
        }
        return new double[]{a,b,c,d};
    }

    private static double[] interpolate(double[][] left,double[][] right,double x,double blend) {
        double[] result = new double[left[0].length-1];
        for (int i=0;i<result.length;i++) result[i]=mix(sample(left,x,i+1),sample(right,x,i+1),blend);
        return result;
    }

    private static double sample(double[][] rows,double x,int column) {
        int i=0;
        while (i+2<rows.length && rows[i+1][0]<x) i++;
        double[] a=rows[i],b=rows[i+1];
        return mix(a[column],b[column],(x-a[0])/(b[0]-a[0]));
    }

    private static int interval(double[] marks,double value) {
        int i=0;
        while (i+2<marks.length && value>marks[i+1]) i++;
        return i;
    }

    private static double fraction(double a,double b,double x) { return CameraMath.clamp((x-a)/(b-a),0,1); }
    private static double mix(double a,double b,double t) { return Math.fma(b-a,t,a); }
    private Z100400Prescription() {}
}