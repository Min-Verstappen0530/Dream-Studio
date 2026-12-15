package dev.physicalcamera;

import java.util.ArrayList;
import java.util.stream.IntStream;

/** Linear-colour prefilter for sparse pupil samples. Depth ranges protect silhouettes. */
final class PhotoPyramid {
    private final Level[] levels;
    private final RadianceIntegral integral;
    private final RadianceIntegral background;
    private final double backgroundLimit;

    PhotoPyramid(Z8Frame frame, double focusInverse) {
        int factor = (long)frame.width()*frame.height() > 16_000_000 ? 4 : 2;
        var result = new ArrayList<Level>();
        Level previous = null;
        for (int scale = factor; scale <= 256 && Math.min(frame.width(),frame.height())/scale >= 8; scale *= 2) {
            var next = new Level(frame,previous,scale);
            result.add(next);
            previous = next;
        }
        levels = result.toArray(Level[]::new);
        integral = levels.length == 0 ? null : new RadianceIntegral(levels[0]);
        // At close focus these depths are all strongly defocused. Their circles
        // of confusion differ by at most this fraction of the infinity value.
        backgroundLimit = focusInverse*.16;
        var coarse = levels.length == 0 ? null : levels[levels.length-1];
        background = coarse != null && coarse.overlapsDepthCut(backgroundLimit)
                ? new RadianceIntegral(frame,factor*2,backgroundLimit) : null;
        for (Level level : levels) level.mergeDepthFootprints();
    }

    Level at(double footprint) {
        for (int i = levels.length-1; i >= 0; i--) {
            if (levels[i].scale <= Math.min(16,footprint)) return levels[i];
        }
        return null;
    }

    double integrate(PupilArea.Kernel a, PupilArea.Kernel b, double blend,
                     double u, double v, double rx, double ry, int band, double depth) {
        if (integral == null || a == null || b == null) return -1;
        double left = u+rx*mix(a.left(),b.left(),blend), right = u+rx*mix(a.right(),b.right(),blend);
        double kernelTop = mix(a.top(),b.top(),blend), kernelBottom = mix(a.bottom(),b.bottom(),blend);
        double top = v+ry*kernelTop, bottom = v+ry*kernelBottom;
        boolean clipped = left < 0 || right > 1 || top < 0 || bottom > 1;
        left = Math.max(0,left);
        right = Math.min(1,right);
        top = Math.max(0,top);
        bottom = Math.min(1,bottom);
        if (left >= right || top >= bottom) return -1;
        var filter = integral;
        if (levels[0].minDepth != null) {
            Level check = levels[levels.length-1];
            for (Level level : levels) {
                if ((right-left)*level.width <= 1.8 && (bottom-top)*level.height <= 1.8) {
                    check = level;
                    break;
                }
            }
            if (depth <= backgroundLimit) {
                if (!check.withinBackground(left,top,right,bottom,backgroundLimit)) filter = background;
            } else if (!check.sameDepth(left,top,right,bottom,depth)) {
                return -1;
            }
        }
        if (filter == null) return -1;
        return filter.mean(a.edges(),b.edges(),blend,kernelTop,kernelBottom,u,v,rx,ry,band,clipped);
    }

    private static double mix(double a, double b, double blend) {
        return Math.fma(b-a,blend,a);
    }

    /** Continuous summed-area lookup over piecewise-constant linear radiance. */
    private static final class RadianceIntegral {
        private final int width, height, stride;
        private final double[][] values;
        private final double[] coverage;

        RadianceIntegral(Level base) {
            width = base.width;
            height = base.height;
            stride = width+1;
            values = new double[3][stride*(height+1)];
            coverage = null;
            IntStream.range(0,3).parallel().forEach(band -> {
                var plane = values[band];
                for (int y = 0; y < height; y++) {
                    double sum = 0;
                    for (int x = 0; x < width; x++) {
                        int to = (y+1)*stride+x+1;
                        sum += base.light[3*(y*width+x)+band];
                        plane[to] = sum+plane[to-stride];
                    }
                }
            });
        }

        RadianceIntegral(Z8Frame frame, int scale, double inverseLimit) {
            width = (frame.width()+scale-1)/scale;
            height = (frame.height()+scale-1)/scale;
            stride = width+1;
            values = new double[3][stride*(height+1)];
            coverage = new double[stride*(height+1)];
            var depth = frame.depth();
            var light = frame.integrated();
            double gain = frame.radiometry().scale();
            IntStream.range(0,height).parallel().forEach(y -> {
                int firstY = y*scale, endY = Math.min(firstY+scale,frame.height());
                double redSum = 0, greenSum = 0, blueSum = 0, areaSum = 0;
                for (int x = 0; x < width; x++) {
                    int firstX = x*scale, endX = Math.min(firstX+scale,frame.width());
                    double red = 0, green = 0, blue = 0, count = 0;
                    for (int row = firstY; row < endY; row++) {
                        double v = (row+.5)/frame.height();
                        for (int col = firstX; col < endX; col++) {
                            if (depth.at((col+.5)/frame.width(),v) > inverseLimit) continue;
                            int index = row*frame.width()+col;
                            if (light != null) {
                                red += light[3*index];
                                green += light[3*index+1];
                                blue += light[3*index+2];
                            } else {
                                int rgb = frame.pixels()[index];
                                red += gain*Z8Frame.linearRgb(rgb,0);
                                green += gain*Z8Frame.linearRgb(rgb,1);
                                blue += gain*Z8Frame.linearRgb(rgb,2);
                            }
                            count++;
                        }
                    }
                    double cellArea = (endX-firstX)*(endY-firstY);
                    redSum += red/cellArea;
                    greenSum += green/cellArea;
                    blueSum += blue/cellArea;
                    areaSum += count/cellArea;
                    int index = (y+1)*stride+x+1;
                    values[0][index] = redSum;
                    values[1][index] = greenSum;
                    values[2][index] = blueSum;
                    coverage[index] = areaSum;
                }
            });
            for (int row = 1; row < height; row++) {
                for (int x = 1; x <= width; x++) {
                    int index = (row+1)*stride+x;
                    for (double[] band : values) band[index] += band[index-stride];
                    coverage[index] += coverage[index-stride];
                }
            }
        }

        double mean(float[] a, float[] b, double blend, double top, double bottom,
                    double u, double v, double rx, double ry, int band, boolean clipped) {
            double cx = u*width, cy = v*height, sx = rx*width, sy = ry*height;
            double diameter = sy*(bottom-top);
            // The masked integral is already coarser than the full radiance
            // integral. Avoid evaluating redundant narrow rows on that grid.
            double fineThreshold = coverage == null ? 42 : 88;
            int rowsPerStep = diameter < 19 ? 4 : diameter < fineThreshold ? 2 : 1;
            double y = cy+sy*top, step = diameter*rowsPerStep/(a.length/2);
            double sum = 0, area = 0, visible = 0;
            var plane = values[band];
            for (int row = rowsPerStep; row < a.length; row += 2*rowsPerStep) {
                int pair = row&~1;
                double sl = mix(a[pair],b[pair],blend), sr = mix(a[pair+1],b[pair+1],blend);
                if (rowsPerStep > 1) {
                    sl = .5*(sl+mix(a[pair-2],b[pair-2],blend));
                    sr = .5*(sr+mix(a[pair-1],b[pair-1],blend));
                }
                double left = cx+sx*sl, right = cx+sx*sr;
                double first = y, last = y+step;
                y = last;
                if (clipped) {
                    left = Math.max(0,left);
                    right = Math.min(width,right);
                    first = Math.max(0,first);
                    last = Math.min(height,last);
                    if (left >= right || first >= last) continue;
                }
                sum += rowIntegral(plane,right,first,last)-rowIntegral(plane,left,first,last);
                area += (right-left)*(last-first);
                if (coverage != null) {
                    visible += rowIntegral(coverage,right,first,last)-rowIntegral(coverage,left,first,last);
                }
            }
            if (coverage == null) visible = area;
            return visible > 0 && visible >= .25*area ? Math.max(0,sum/visible) : -1;
        }

        private double rowIntegral(double[] plane, double x, double a, double b) {
            int ix = CameraMath.clamp((int)x,0,width-1);
            int iy = CameraMath.clamp((int)a,0,height-1), end = CameraMath.clamp((int)b,0,height-1);
            int lo = iy*stride+ix, hi = end*stride+ix;
            double f = x-ix, fa = a-iy, fb = b-end;
            double left = plane[hi]-plane[lo]+fb*(plane[hi+stride]-plane[hi])-fa*(plane[lo+stride]-plane[lo]);
            double right = plane[hi+1]-plane[lo+1]
                    +fb*(plane[hi+stride+1]-plane[hi+1])-fa*(plane[lo+stride+1]-plane[lo+1]);
            return Math.fma(right-left,f,left);
        }
    }

    static final class Level {
        private final int width, height, scale;
        private final float[] light, minDepth, maxDepth;

        Level(Z8Frame frame, Level previous, int scale) {
            this.scale = scale;
            int step = previous == null ? scale : 2;
            int sourceWidth = previous == null ? frame.width() : previous.width;
            int sourceHeight = previous == null ? frame.height() : previous.height;
            width = (sourceWidth+step-1)/step;
            height = (sourceHeight+step-1)/step;
            light = new float[3*width*height];
            minDepth = frame.depth() == null ? null : new float[width*height];
            maxDepth = frame.depth() == null ? null : new float[width*height];
            IntStream.range(0,height).parallel().forEach(y -> {
                for (int x = 0; x < width; x++) {
                    double red = 0, green = 0, blue = 0;
                    float lo = Float.POSITIVE_INFINITY, hi = 0;
                    int endX = Math.min(sourceWidth,(x+1)*step);
                    int endY = Math.min(sourceHeight,(y+1)*step);
                    int n = (endX-x*step)*(endY-y*step);
                    for (int row = y*step; row < endY; row++) {
                        for (int col = x*step; col < endX; col++) {
                            int i = row*sourceWidth+col;
                            if (previous != null) {
                                red += previous.light[3*i];
                                green += previous.light[3*i+1];
                                blue += previous.light[3*i+2];
                            } else if (frame.integrated() != null) {
                                red += frame.integrated()[3*i];
                                green += frame.integrated()[3*i+1];
                                blue += frame.integrated()[3*i+2];
                            } else {
                                int rgb = frame.pixels()[i];
                                double gain = frame.radiometry().scale();
                                red += gain*Z8Frame.linearRgb(rgb,0);
                                green += gain*Z8Frame.linearRgb(rgb,1);
                                blue += gain*Z8Frame.linearRgb(rgb,2);
                            }
                            if (minDepth != null) {
                                if (previous == null) {
                                    float z = (float)frame.depth().at((col+.5)/sourceWidth,(row+.5)/sourceHeight);
                                    lo = Math.min(lo,z);
                                    hi = Math.max(hi,z);
                                } else {
                                    lo = Math.min(lo,previous.minDepth[i]);
                                    hi = Math.max(hi,previous.maxDepth[i]);
                                }
                            }
                        }
                    }
                    int i = y*width+x;
                    light[3*i] = (float)(red/n);
                    light[3*i+1] = (float)(green/n);
                    light[3*i+2] = (float)(blue/n);
                    if (minDepth != null) {
                        minDepth[i] = lo;
                        maxDepth[i] = hi;
                    }
                }
            });
        }

        double sample(double u, double v, int band, double depth) {
            double x = CameraMath.clamp(u*width-.5,0,width-1), y = CameraMath.clamp(v*height-.5,0,height-1);
            int ix = (int)x, iy = (int)y;
            int a = iy*width+ix;
            int b = a+(ix+1 < width ? 1 : 0);
            int c = a+(iy+1 < height ? width : 0);
            int d = b+c-a;
            if (minDepth != null && (!Z8DepthEdge.sameSurface(depth,minDepth[a])
                    || !Z8DepthEdge.sameSurface(depth,maxDepth[a]))) return -1;
            double top = Math.fma(light[3*b+band]-light[3*a+band],x-ix,light[3*a+band]);
            double bottom = Math.fma(light[3*d+band]-light[3*c+band],x-ix,light[3*c+band]);
            return Math.fma(bottom-top,y-iy,top);
        }

        boolean sameDepth(double left, double top, double right, double bottom, double inverse) {
            int lastX = Math.min(width-1,(int)(right*width));
            int lastY = Math.min(height-1,(int)(bottom*height));
            int firstX = (int)(left*width);
            for (int y = (int)(top*height); y <= lastY; y++) {
                for (int x = firstX; x <= lastX; x++) {
                    int i = y*width+x;
                    if (!Z8DepthEdge.sameSurface(inverse,minDepth[i]) || !Z8DepthEdge.sameSurface(inverse,maxDepth[i])) {
                        return false;
                    }
                }
            }
            return true;
        }

        boolean withinBackground(double left, double top, double right, double bottom, double limit) {
            int lastX = Math.min(width-1,(int)(right*width));
            int lastY = Math.min(height-1,(int)(bottom*height));
            int firstX = (int)(left*width);
            for (int y = (int)(top*height); y <= lastY; y++) {
                for (int x = firstX; x <= lastX; x++) {
                    if (maxDepth[y*width+x] > limit) return false;
                }
            }
            return true;
        }

        boolean overlapsDepthCut(double limit) {
            if (minDepth == null || !(limit > 0)) return false;
            boolean farther = false, nearer = false;
            for (int i = 0; i < minDepth.length; i++) {
                farther |= minDepth[i] <= limit;
                nearer |= maxDepth[i] > limit;
                if (farther && nearer) return true;
            }
            return false;
        }

        private void mergeDepthFootprints() {
            if (minDepth == null) return;
            // Sweep forward so the neighbours to the right and below are
            // still their own depth ranges when the bilinear support is merged.
            for (int y = 0; y < height; y++) {
                int stride = y+1 < height ? width : 0;
                for (int x = 0; x < width; x++) {
                    int a = y*width+x, b = a+(x+1 < width ? 1 : 0), c = a+stride, d = b+stride;
                    minDepth[a] = Math.min(Math.min(minDepth[a],minDepth[b]),Math.min(minDepth[c],minDepth[d]));
                    maxDepth[a] = Math.max(Math.max(maxDepth[a],maxDepth[b]),Math.max(maxDepth[c],maxDepth[d]));
                }
            }
        }
    }
}
