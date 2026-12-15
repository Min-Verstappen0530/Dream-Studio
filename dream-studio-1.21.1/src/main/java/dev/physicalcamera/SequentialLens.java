package dev.physicalcamera;

/** Rotationally symmetric sequential optics. Lengths are in millimetres. */
final class SequentialLens {
    record Surface(double z, double curvature, double conic, double[] even, double indexAfter) {
        // conic is the coefficient multiplying c²r² under the radical. A sphere uses 1.
        double sag(double r2, double root) {
            double polynomial = 0;
            for (int i = even.length-1; i >= 0; i--) polynomial = polynomial*r2+even[i];
            return curvature*r2/(1+root)+r2*r2*polynomial;
        }

        double radialDerivative(double r2, double root) {
            double polynomial = 0;
            for (int i = even.length-1; i >= 0; i--) polynomial = polynomial*r2+(2*i+4)*even[i];
            return curvature/root+r2*polynomial;
        }
    }

    /** Mutable scratch used only by the optical table builder. Directions are unit vectors. */
    static final class Ray {
        double x, y, z, dx, dy, dz, transmission;

        void launch(double x, double y, double z, double sx, double sy) {
            double norm = Math.sqrt(1+sx*sx+sy*sy);
            this.x = x;
            this.y = y;
            this.z = z;
            dx = sx/norm;
            dy = sy/norm;
            dz = -1/norm;
            transmission = 1;
        }
    }

    static boolean reverse(Ray ray, Surface[] surfaces, int first, int last, double coating) {
        for (int i = first; i >= last; i--) {
            double before = surfaces[i].indexAfter;
            double after = i == 0 ? 1 : surfaces[i-1].indexAfter;
            if (!cross(ray,surfaces[i],before,after,coating)) return false;
        }
        return true;
    }

    private static boolean cross(Ray ray, Surface s, double before, double after, double coating) {
        double t = intersection(ray,s);
        if (!(t >= -1e-7 && t < 500)) return false;
        ray.x += t*ray.dx;
        ray.y += t*ray.dy;
        ray.z += t*ray.dz;
        if (before == after) return true;

        double r2 = ray.x*ray.x+ray.y*ray.y;
        double root = Math.sqrt(1-s.conic*s.curvature*s.curvature*r2);
        double gradient = s.radialDerivative(r2,root);
        double nx = -gradient*ray.x, ny = -gradient*ray.y;
        double norm = 1/Math.sqrt(1+nx*nx+ny*ny);
        nx *= norm;
        ny *= norm;
        double cosI = -(nx*ray.dx+ny*ray.dy+norm*ray.dz);
        if (!(cosI > 0)) return false;
        double eta = before/after;
        double k = 1-eta*eta*(1-cosI*cosI);
        if (!(k > 0)) return false;
        double cosT = Math.sqrt(k);
        double a = (before*cosI-after*cosT)/(before*cosI+after*cosT);
        double b = (after*cosI-before*cosT)/(after*cosI+before*cosT);
        double factor = eta*cosI-cosT;
        ray.transmission *= 1-coating*.5*(a*a+b*b);
        ray.dx = eta*ray.dx+factor*nx;
        ray.dy = eta*ray.dy+factor*ny;
        ray.dz = eta*ray.dz+factor*norm;
        return ray.dz < -1e-7;
    }

    private static double intersection(Ray ray, Surface s) {
        double dz = ray.z-s.z;
        if (s.even.length == 0 && s.conic == 1) {
            if (s.curvature == 0) return -dz/ray.dz;
            // Sphere centred at z = vertex + radius. Solve in vertex coordinates
            // to avoid subtracting squared radii for nearly flat surfaces.
            double c = s.curvature;
            double b = c*(ray.x*ray.dx+ray.y*ray.dy+dz*ray.dz)-ray.dz;
            double d = c*(ray.x*ray.x+ray.y*ray.y+dz*dz)-2*dz;
            double discriminant = b*b-c*d;
            return discriminant >= 0 ? -d/(b+Math.sqrt(discriminant)) : Double.NaN;
        }
        double t = -dz/ray.dz;
        for (int iteration = 0; iteration < 16; iteration++) {
            double x = ray.x+t*ray.dx, y = ray.y+t*ray.dy;
            double r2 = x*x+y*y;
            double root = Math.sqrt(1-s.conic*s.curvature*s.curvature*r2);
            double error = dz+t*ray.dz-s.sag(r2,root);
            if (Math.abs(error) < 1e-8) return t;
            double derivative = ray.dz-s.radialDerivative(r2,root)*(x*ray.dx+y*ray.dy);
            double step = error/derivative;
            if (!Double.isFinite(step)) break;
            t -= CameraMath.clamp(step,-12,12);
        }
        return Double.NaN;
    }

    private SequentialLens() {}
}
