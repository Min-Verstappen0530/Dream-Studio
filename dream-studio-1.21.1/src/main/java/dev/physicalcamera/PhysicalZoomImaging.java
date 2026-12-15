package dev.physicalcamera;

import java.util.LinkedHashMap;

/** Builds object-space ray bundles once per exposure setting, outside the pixel loop. */
final class PhysicalZoomImaging {
    static final int MAX_RAYS = 128;
    private static final int FIELD_NODES = 17, FIELD_STEPS = 256;
    static final double CORNER_MM = Math.hypot(35.9/2,23.9/2);
    private static final double[] WAVES = {610,550,460};
    private static final double COATING = .16;
    private static final LinkedHashMap<Settings, PhysicalZoomImaging> CACHE = new LinkedHashMap<>(4,.75f,true);

    private record Settings(ZoomLens lens, double focal, double focus, double aperture, int rays) {}
    private record PupilPoint(double x, double y) {}

    interface Layout {
        double focal();
        double sensorZ();
        double stopRadius();
        int stopIndex();
        SequentialLens.Surface[] surfaces(double wavelength);
    }

    // Scene tangent = angular + baseline * inverse object distance (1/m).
    record Coefficients(double ax, double ay, double bx, double by, double weight) {
        Coefficients relativeTo(Coefficients chief) {
            return new Coefficients(ax-chief.ax,ay-chief.ay,bx-chief.bx,by-chief.by,weight);
        }
    }

    private final Bundle[][] fields = new Bundle[3][FIELD_STEPS+1];
    final double focal;
    final PupilArea area;

    static synchronized PhysicalZoomImaging at(double focal, double focus, double aperture) {
        return at(focal,focus,aperture,MAX_RAYS);
    }

    static synchronized PhysicalZoomImaging at(double focal, double focus, double aperture, int samples) {
        return at(ZoomLens.Z24_120,focal,focus,aperture,samples);
    }

    static synchronized PhysicalZoomImaging at(ZoomLens lens, double focal, double focus, double aperture, int samples) {
        int rays = Integer.highestOneBit(CameraMath.clamp(samples,MAX_RAYS,CameraPreferences.MAX_SAMPLES)-1)*2;
        var key = new Settings(lens,focal,focus,aperture,rays);
        var cached = CACHE.get(key);
        if (cached != null) return cached;
        Layout layout = switch (lens) {
            case Z24_120 -> Z24120Prescription.at(focal,focus,aperture);
            case Z100_400 -> Z100400Prescription.at(focal,focus,aperture);
            case Z14_24 -> Z1424Prescription.at(focal,focus,aperture);
            case Z600_TC -> Z600Prescription.at(focal,focus,aperture);
            default -> throw new IllegalArgumentException("No sequential zoom prescription for "+lens);
        };
        double frontRadius = switch (lens) {
            case Z24_120 -> Z24120Prescription.frontClearRadius(focal);
            case Z600_TC -> Z600Prescription.FRONT_RADIUS_MM;
            default -> Double.POSITIVE_INFINITY;
        };
        var result = new PhysicalZoomImaging(layout,focal,aperture,1/focus,frontRadius,rays);
        CACHE.put(key,result);
        if (CACHE.size() > 4) CACHE.remove(CACHE.keySet().iterator().next());
        return result;
    }

    Bundle at(int band, double imageHeightMm) {
        int field = Math.min(FIELD_STEPS,(int)(imageHeightMm*(FIELD_STEPS/CORNER_MM)+.5));
        return fields[band][field];
    }

    private PhysicalZoomImaging(Layout layout, double markedFocal, double aperture, double focusInverse, double clearRadius,
                                int rayCount) {
        focal = layout.focal();
        boolean fitUltrawide = layout instanceof Z1424Prescription.Layout && aperture < 4;
        boolean fitSupertele = layout instanceof Z600Prescription.Layout;
        double polygon = fitSupertele ? .85*CameraMath.clamp((1-ZoomLens.Z600_TC.wideOpen(markedFocal)/aperture)/.36,0,1) : .40;
        if (layout instanceof Z100400Prescription.Layout) polygon = .85*CameraMath.clamp((1-ZoomLens.Z100_400.wideOpen(markedFocal)/aperture)/.4,0,1);
        var pupil = pupil(2*rayCount,polygon);
        var diffraction = DiffractionSamples.build(rayCount);
        Coefficients[][] green = fitSupertele ? new Coefficients[FIELD_NODES][] : null;
        double superteleClip = fitSupertele ? ZoomLens.Z600_TC.pupilClipping(markedFocal,aperture) : 0;
        var radialFit = new double[FIELD_NODES];
        var tangentFit = new double[FIELD_NODES];
        java.util.Arrays.fill(radialFit,1);
        java.util.Arrays.fill(tangentFit,1);
        for (int pass = 0; pass < fields.length; pass++) {
            // Fit the green-band residual first. Apply those same scales to all bands.
            int band = (fitUltrawide || fitSupertele) ? (pass+1)%fields.length : pass;
            double airyTangent = 1.22*WAVES[band]*1e-6*aperture/layout.focal();
            var surfaces = layout.surfaces(WAVES[band]);
            var build = new Aim(surfaces,layout.sensorZ(),clearRadius,layout.stopIndex());
            var nodes = new Coefficients[FIELD_NODES][pupil.length];
            var chiefs = new Coefficients[FIELD_NODES];
            for (int field = 0; field < FIELD_NODES; field++) {
                double h = CORNER_MM*field/(FIELD_NODES-1);
                if (!build.centre(-h)) continue;
                var chief = build.finish(false);
                if (chief == null) continue;
                chiefs[field] = chief;
                var apertureWindow = layout instanceof Z1424Prescription.Layout wide ? wide.pupil(h,aperture)
                        : layout instanceof Z100400Prescription.Layout zoom ? zoom.pupil(h,aperture) : null;
                // Fit the cat-eye cut to the real wide-open bokeh. The stopped-down
                // iris progressively becomes the limiting opening again.
                double fieldFraction = h/CORNER_MM;
                double cut = superteleClip*fieldFraction*fieldFraction;
                for (int i = 0; i < pupil.length; i++) {
                    var point = pupil[i];
                    if ((apertureWindow == null || apertureWindow.transmits(point.x,point.y))
                            && (cut == 0 || (point.x+cut)*(point.x+cut)+point.y*point.y <= 1)
                            && build.pupil(layout.stopRadius()*point.x,layout.stopRadius()*point.y)) {
                        var ray = build.finish();
                        if (ray != null) nodes[field][i] = ray.relativeTo(chief);
                    }
                }
                if (fitUltrawide) {
                    if (band == 1) {
                        double blend = CameraMath.clamp((4-aperture)/1.2,0,1)/(1+2*focusInverse);
                        radialFit[field] = fitContrast(nodes[field],focusInverse,focal,h,markedFocal,airyTangent,diffraction[0],true,blend);
                        tangentFit[field] = fitContrast(nodes[field],focusInverse,focal,h,markedFocal,airyTangent,diffraction[1],false,blend);
                    }
                    fitResidual(nodes[field],focusInverse,radialFit[field],tangentFit[field]);
                }
                if (fitSupertele) {
                    if (band == 1) {
                        green[field] = nodes[field].clone();
                        radialFit[field] = superteleScale(nodes[field],focusInverse,focal,h,markedFocal,aperture,true);
                        tangentFit[field] = superteleScale(nodes[field],focusInverse,focal,h,markedFocal,aperture,false);
                    } else {
                        temperChromaticResidual(nodes[field],green[field]);
                    }
                    fitResidual(nodes[field],focusInverse,radialFit[field],tangentFit[field]);
                }
            }
            for (int i = 0; i <= FIELD_STEPS; i++) {
                double position = i*(FIELD_NODES-1)/(double)FIELD_STEPS;
                int low = Math.min((int)position,FIELD_NODES-2);
                fields[band][i] = Bundle.interpolate(nodes[low],nodes[low+1],
                        chiefs[low],chiefs[low+1],position-low,airyTangent,diffraction);
            }
        }
        area = new PupilArea(this,focusInverse,rayCount > MAX_RAYS ? 128 : 64);
    }


    private static double superteleScale(Coefficients[] rays, double inverse, double focal, double height,
                                         double mark, double aperture, boolean radial) {
        // Nikon's 30 lp/mm chart is geometric. Add diffraction only after fitting.
        double target = Z24120Mtf.superteleContrast30(mark,height,aperture,inverse,radial);
        double weight = 0, first = 0, second = 0;
        for (var ray : rays) {
            if (ray == null) continue;
            double axis = radial ? Math.fma(inverse,ray.bx,ray.ax) : Math.fma(inverse,ray.by,ray.ay);
            weight += ray.weight;
            first += ray.weight*axis;
            second += ray.weight*axis*axis;
        }
        if (weight == 0) return 1;
        double mean = first/weight;
        double spread = focal*Math.sqrt(Math.max(0,second/weight-mean*mean));
        if (spread < 1e-7) return 1;
        double targetSpread = Math.sqrt(-2*Math.log(target))/(CameraMath.TAU*30);
        return CameraMath.clamp(targetSpread/spread,.001,2.5);
    }

    private static void temperChromaticResidual(Coefficients[] rays, Coefficients[] green) {
        if (green == null) return;
        // The documented near-neutral Z 600 bokeh constrains glass dispersion;
        // the substitute glasses in the reconstruction otherwise fringe too strongly.
        for (int i = 0; i < rays.length; i++) {
            var ray = rays[i];
            var reference = green[i];
            if (ray == null || reference == null) continue;
            rays[i] = new Coefficients(
                    Math.fma(.17,ray.ax-reference.ax,reference.ax),Math.fma(.17,ray.ay-reference.ay,reference.ay),
                    Math.fma(.17,ray.bx-reference.bx,reference.bx),Math.fma(.17,ray.by-reference.by,reference.by),ray.weight);
        }
    }

    static double focusTrim(Layout layout, double inverse, double clearRadius, double step) {
        var surfaces = layout.surfaces(WAVES[1]);
        double left = spotVariance(layout,surfaces,layout.sensorZ()-step,inverse,clearRadius);
        double center = spotVariance(layout,surfaces,layout.sensorZ(),inverse,clearRadius);
        double right = spotVariance(layout,surfaces,layout.sensorZ()+step,inverse,clearRadius);
        double curvature = left-2*center+right;
        return Double.isFinite(curvature) && curvature > 0
                ? CameraMath.clamp(.5*step*(left-right)/curvature,-step,step) : 0;
    }

    private static double spotVariance(Layout layout, SequentialLens.Surface[] surfaces,
                                       double z, double inverse, double clearRadius) {
        var ray = new Aim(surfaces,z,clearRadius,layout.stopIndex());
        if (!ray.centre(0)) return Double.POSITIVE_INFINITY;
        var chief = ray.finish();
        if (chief == null) return Double.POSITIVE_INFINITY;
        double sum = 0, weight = 0;
        for (int sample = 0; sample < 10; sample++) {
            double radius = layout.stopRadius()*Math.sqrt((sample+.5)/10);
            if (!ray.pupil(radius,0)) continue;
            var hit = ray.finish();
            if (hit == null) continue;
            double offset = Math.fma(inverse,hit.bx()-chief.bx(),hit.ax()-chief.ax());
            sum += hit.weight()*offset*offset;
            weight += hit.weight();
        }
        return weight > 0 ? sum/weight : Double.POSITIVE_INFINITY;
    }

    private static double fitContrast(Coefficients[] rays, double inverse, double focal, double height,
                                      double mark, double airy, double[] diffraction, boolean radial, double blend) {
        double weight = 0;
        for (var ray : rays) if (ray != null) weight += ray.weight;
        if (weight == 0) return 1;
        double scale = CameraMath.TAU*30*focal;
        double diffractionMtf = 0;
        for (double d : diffraction) diffractionMtf += Math.cos(d*airy*scale);
        diffractionMtf = Math.abs(diffractionMtf/diffraction.length);
        double target = Math.min(.997,Z24120Mtf.ultrawideContrast30(mark,height,radial)/Math.max(.01,diffractionMtf));

        // Search only a modest scaling of the traced in-focus residual. The
        // derivative with respect to object depth, and therefore bokeh, is retained.
        double low = .55, high = 1.35;
        for (int i = 0; i < 9; i++) {
            double mid = (low+high)*.5;
            double real = 0, imaginary = 0;
            for (var ray : rays) {
                if (ray == null) continue;
                double offset = radial ? Math.fma(inverse,ray.bx,ray.ax) : Math.fma(inverse,ray.by,ray.ay);
                double phase = offset*scale*mid;
                real += ray.weight*Math.cos(phase);
                imaginary += ray.weight*Math.sin(phase);
            }
            if (Math.hypot(real,imaginary) > weight*target) low = mid;
            else high = mid;
        }
        return Math.fma((low+high)*.5-1,blend,1);
    }

    private static void fitResidual(Coefficients[] rays, double inverse, double radial, double tangent) {
        for (int i = 0; i < rays.length; i++) {
            var ray = rays[i];
            if (ray == null) continue;
            double x = Math.fma(inverse,ray.bx,ray.ax), y = Math.fma(inverse,ray.by,ray.ay);
            rays[i] = new Coefficients(Math.fma(radial-1,x,ray.ax),Math.fma(tangent-1,y,ray.ay),
                    ray.bx,ray.by,ray.weight);
        }
    }

    private static PupilPoint[] pupil(int count, double polygon) {
        var points = new PupilPoint[count];
        for (int i = 0; i < points.length; i++) {
            double theta = i*2.399963229728653;
            double sector = CameraMath.TAU/9;
            double edge = Math.cos(sector/2)/Math.cos(Math.IEEEremainder(theta,sector));
            double radius = Math.sqrt((i+.5)/points.length)*Math.fma(polygon,edge-1,1);
            points[i] = new PupilPoint(radius*Math.cos(theta),radius*Math.sin(theta));
        }
        // Keep neighboring pupil points together when making equal-flux strata.
        java.util.Arrays.sort(points,java.util.Comparator.comparingInt(PhysicalZoomImaging::pupilOrder));
        return points;
    }

    private static int pupilOrder(PupilPoint point) {
        int x = (int)((point.x+1)*128), y = (int)((point.y+1)*128);
        int order = 0;
        for (int bit = 7; bit >= 0; bit--) {
            order = order*4+(((x>>>bit)&1)*2)+((y>>>bit)&1);
        }
        return order;
    }

    static final class Bundle {
        private static final int STRIDE = 4;
        private final float[] data;
        private final double q0, q1, q2;
        final double chiefAngle, throughput, airy;
        final int transmittedRays;

        private Bundle(float[] data, double q0, double q1, double q2, Coefficients chief, double throughput, double airy,
                       int transmittedRays) {
            this.data = data;
            this.q0 = q0;
            this.q1 = q1;
            this.q2 = q2;
            chiefAngle = chief == null ? 0 : chief.ax;
            this.throughput = throughput;
            this.airy = airy;
            this.transmittedRays = transmittedRays;
        }

        static Bundle interpolate(Coefficients[] left, Coefficients[] right, Coefficients leftChief,
                                  Coefficients rightChief, double blend, double airy, double[][] diffraction) {
            int rayCount = diffraction[0].length;
            int reverseShift = Integer.SIZE-Integer.numberOfTrailingZeros(rayCount);
            float[] data = new float[rayCount*STRIDE];
            var compressed = new Coefficients[left.length];
            double[] cumulative = new double[left.length];
            double q0 = 0, q1 = 0, q2 = 0, total = 0;
            int valid = 0;
            for (int i = 0; i < left.length; i++) {
                var sample = blend(left[i],right[i],blend);
                if (sample == null || sample.weight <= 1e-12) continue;
                total += sample.weight;
                q0 += sample.weight*(sample.ax*sample.ax+sample.ay*sample.ay);
                q1 += 2*sample.weight*(sample.ax*sample.bx+sample.ay*sample.by);
                q2 += sample.weight*(sample.bx*sample.bx+sample.by*sample.by);
                compressed[valid] = sample;
                cumulative[valid++] = total;
            }
            if (valid != 0) {
                int next = 0;
                double position = 0, stratumFlux = total/rayCount;
                for (int i = 0; i < rayCount; i++) {
                    double end = i == rayCount-1 ? total : (i+1)*stratumFlux;
                    double ax = 0, ay = 0, bx = 0, by = 0;
                    while (position < end) {
                        double limit = Math.min(end,cumulative[next]);
                        double fraction = (limit-position)/stratumFlux;
                        var sample = compressed[next];
                        ax += fraction*sample.ax;
                        ay += fraction*sample.ay;
                        bx += fraction*sample.bx;
                        by += fraction*sample.by;
                        position = limit;
                        if (position == cumulative[next]) next++;
                    }
                    // The first eight taps use the middle of their strata.
                    // Bit reversal keeps the larger prefixes evenly spaced too.
                    int sample = Integer.reverse(i^(rayCount/16-1))>>>reverseShift;
                    int j = sample*STRIDE;
                    data[j] = (float)(ax+airy*diffraction[0][sample]);
                    data[j+1] = (float)(ay+airy*diffraction[1][sample]);
                    data[j+2] = (float)bx;
                    data[j+3] = (float)by;
                }
            }
            double weight = total > 0 ? 1/total : 0;
            return new Bundle(data,q0*weight,q1*weight,q2*weight,blend(leftChief,rightChief,blend),
                    total/left.length,airy,valid);
        }

        int rayCount() { return data.length/STRIDE; }

        private static Coefficients blend(Coefficients a, Coefficients b, double t) {
            if (a == null) return b == null ? null : new Coefficients(b.ax,b.ay,b.bx,b.by,t*b.weight);
            if (b == null) return new Coefficients(a.ax,a.ay,a.bx,a.by,(1-t)*a.weight);
            return new Coefficients(mix(a.ax,b.ax,t),mix(a.ay,b.ay,t),mix(a.bx,b.bx,t),mix(a.by,b.by,t),mix(a.weight,b.weight,t));
        }

        private static double mix(double a, double b, double t) { return a+(b-a)*t; }

        double rms(double inverse) { return Math.sqrt(Math.max(0,q0+inverse*(q1+q2*inverse))); }
        double radial(int sample, double inverse) {
            int i = sample*STRIDE;
            return data[i]+inverse*data[i+2];
        }
        double tangent(int sample, double inverse) {
            int i = sample*STRIDE;
            return data[i+1]+inverse*data[i+3];
        }
    }

    static final class Aim {
        private static final double EPSILON = 1e-5;
        private final SequentialLens.Surface[] surfaces;
        private final double sensorZ;
        private final double clearRadius;
        private final int stop;
        private final SequentialLens.Ray ray = new SequentialLens.Ray();
        private double sensorX, chiefX, chiefY, determinant;

        Aim(SequentialLens.Surface[] surfaces, double sensorZ) {
            this(surfaces,sensorZ,39);
        }

        Aim(SequentialLens.Surface[] surfaces, double sensorZ, double clearRadius) {
            this(surfaces,sensorZ,clearRadius,Z24120Prescription.STOP);
        }

        Aim(SequentialLens.Surface[] surfaces, double sensorZ, double clearRadius, int stop) {
            this.surfaces = surfaces;
            this.stop = stop;
            this.sensorZ = sensorZ;
            this.clearRadius = clearRadius;
        }

        boolean centre(double x) {
            double previous = sensorX;
            sensorX = x;
            double guess = chiefX+(previous-x)/(sensorZ-surfaces[stop].z());
            if (!aim(0,0,guess,0)) return false;
            // The final ray is at the stop, so recover its launch slopes from aim().
            chiefX = aimedX;
            chiefY = aimedY;
            return true;
        }

        private double aimedX, aimedY;

        boolean pupil(double x, double y) { return aim(x,y,chiefX,chiefY); }

        boolean aim(double x, double y, double sx, double sy) {
            for (int iteration = 0; iteration < 9; iteration++) {
                if (!toStop(sx,sy)) return false;
                double px = ray.x, py = ray.y;
                if (!toStop(sx+EPSILON,sy)) return false;
                double j00 = (ray.x-px)/EPSILON, j10 = (ray.y-py)/EPSILON;
                if (!toStop(sx,sy+EPSILON)) return false;
                double j01 = (ray.x-px)/EPSILON, j11 = (ray.y-py)/EPSILON;
                double det = j00*j11-j01*j10;
                if (!(Math.abs(det) > 1e-8)) return false;
                double ex = x-px, ey = y-py;
                if (Math.max(Math.abs(ex),Math.abs(ey)) < 1e-5) {
                    determinant = Math.abs(det);
                    aimedX = sx;
                    aimedY = sy;
                    return toStop(sx,sy);
                }
                sx += CameraMath.clamp((j11*ex-j01*ey)/det,-.15,.15);
                sy += CameraMath.clamp((j00*ey-j10*ex)/det,-.15,.15);
            }
            return false;
        }

        private boolean toStop(double sx, double sy) {
            ray.launch(sensorX,0,sensorZ,sx,sy);
            return SequentialLens.reverse(ray,surfaces,surfaces.length-1,stop,COATING);
        }

        Coefficients finish() {
            return finish(true);
        }

        private Coefficients finish(boolean clip) {
            double cos2 = 1/(1+aimedX*aimedX+aimedY*aimedY);
            if (!SequentialLens.reverse(ray,surfaces,stop-1,0,COATING)) return null;
            double transmission = clip ? CameraMath.clamp((clearRadius+.25-Math.hypot(ray.x,ray.y))*2,0,1) : 1;
            if (transmission == 0) return null;
            double sx = ray.dx/ray.dz, sy = ray.dy/ray.dz;
            return new Coefficients(-sx,-sy,(ray.x+(sensorZ-ray.z)*sx)*.001,
                    (ray.y+(sensorZ-ray.z)*sy)*.001,transmission*ray.transmission*cos2*cos2/determinant);
        }
    }
}
