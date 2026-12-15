package dev.physicalcamera;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;

/** Screen-aligned area kernels sampled from the projected, clipped pupil. */
final class PupilArea {
    private static final int FIELD_COUNT = 17;
    private static final int ROTATIONS = 64;
    private static final double RADIUS_LIMIT = 4;

    record Kernel(float[] edges, double left, double right, double top, double bottom) {}

    private record Point(double x, double y) {}
    private final Kernel[][][] kernels = new Kernel[3][FIELD_COUNT*2][ROTATIONS];

    PupilArea(PhysicalZoomImaging model, double focusInverse, int strips) {
        for (int band = 0; band < 3; band++) {
            for (int field = 0; field < FIELD_COUNT; field++) {
                var bundle = model.at(band,PhysicalZoomImaging.CORNER_MM*field/(FIELD_COUNT-1));
                // Each side of focus has its own mapped pupil. Far from focus the
                // support scales almost linearly with relative inverse distance.
                fill(kernels[band][2*field],bundle,0,strips);
                fill(kernels[band][2*field+1],bundle,focusInverse+Math.max(.5,focusInverse),strips);
            }
        }
    }

    double integrate(PhotoPyramid scene, int band, double field, boolean foreground, double directionX, double directionY,
                     double u, double v, double rx, double ry, double inverse) {
        double position = CameraMath.clamp(field*(FIELD_COUNT-1),0,FIELD_COUNT-1);
        int lower = Math.min((int)position,FIELD_COUNT-2);
        int index = 2*lower+(foreground ? 1 : 0);
        int direction = (int)Math.round(Math.atan2(directionY,directionX)*(ROTATIONS/CameraMath.TAU));
        int angle = (direction+ROTATIONS)%ROTATIONS;
        return scene.integrate(kernels[band][index][angle],kernels[band][index+2][angle],position-lower,
                u,v,rx,ry,band,inverse);
    }

    private static void fill(Kernel[] rotations, PhysicalZoomImaging.Bundle bundle, double inverse, int strips) {
        double radius = bundle.rms(inverse);
        if (bundle.transmittedRays == 0 || radius < 1e-6 || radius < 3*bundle.airy) return;
        var rays = new Point[bundle.rayCount()];
        for (int i = 0; i < rays.length; i++) {
            double x = bundle.radial(i,inverse)/radius, y = bundle.tangent(i,inverse)/radius;
            if (Math.hypot(x,y) > RADIUS_LIMIT) return;
            rays[i] = new Point(x,y);
        }
        // The traced outline closes gaps between rays. Use uniform irradiance
        // across its area for strong defocus, where the pupil image dominates.
        var outline = hull(rays);
        if (outline.length < 3) return;
        var rotated = new Point[outline.length];
        for (int i = 0; i < rotations.length; i++) {
            double angle = CameraMath.TAU*i/ROTATIONS, cos = Math.cos(angle), sin = Math.sin(angle);
            for (int j = 0; j < outline.length; j++) {
                var p = outline[j];
                rotated[j] = new Point(cos*p.x-sin*p.y,sin*p.x+cos*p.y);
            }
            rotations[i] = kernel(rotated,strips);
        }
    }

    private static Point[] hull(Point[] points) {
        Arrays.sort(points,Comparator.comparingDouble(Point::x).thenComparingDouble(Point::y));
        var hull = new ArrayList<Point>();
        for (Point point : points) append(hull,point,0);
        int lower = hull.size()-1;
        for (int i = points.length-2; i >= 0; i--) append(hull,points[i],lower);
        hull.remove(hull.size() - 1);
        return hull.toArray(Point[]::new);
    }

    private static void append(ArrayList<Point> hull, Point p, int start) {
        while (hull.size() >= start+2) {
            var a = hull.get(hull.size()-2);
            var b = hull.get(hull.size() - 1);
            if ((b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x) > 0) break;
            hull.remove(hull.size() - 1);
        }
        hull.add(p);
    }

    private static Kernel kernel(Point[] outline, int strips) {
        double top = Double.POSITIVE_INFINITY, bottom = Double.NEGATIVE_INFINITY;
        for (Point p : outline) {
            top = Math.min(top,p.y);
            bottom = Math.max(bottom,p.y);
        }
        double step = (bottom-top)/strips;
        if (step <= 1e-6) return null;
        double minLeft = Double.POSITIVE_INFINITY, maxRight = Double.NEGATIVE_INFINITY;
        var edges = new float[2*strips];
        for (int row = 0; row < strips; row++) {
            double y = top+(row+.5)*step;
            double left = Double.POSITIVE_INFINITY, right = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < outline.length; i++) {
                var a = outline[i];
                var b = outline[(i+1)%outline.length];
                if ((a.y > y) == (b.y > y)) continue;
                double x = a.x+(y-a.y)*(b.x-a.x)/(b.y-a.y);
                left = Math.min(left,x);
                right = Math.max(right,x);
            }
            edges[2*row] = (float)left;
            edges[2*row+1] = (float)right;
            minLeft = Math.min(minLeft,left);
            maxRight = Math.max(maxRight,right);
        }
        return new Kernel(edges,minLeft,maxRight,top,bottom);
    }
}
