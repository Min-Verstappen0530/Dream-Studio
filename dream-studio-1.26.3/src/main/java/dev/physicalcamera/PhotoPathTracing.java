package dev.physicalcamera;

import java.util.HashMap;
import java.util.Optional;
import java.util.stream.IntStream;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Composites locally traced detail over the shader frame before exposure integration. */
final class PhotoPathTracing {
    private static final int PROBE_WIDTH = 80;
    private static final double RANGE = 64;
    private static final int INPUT = CudaPhotoBackend.PIXEL_FLOATS, OUTPUT = CudaPhotoBackend.OUTPUT_FLOATS;

    record Result(long changedPixels, String status) {}
    private record BlockFace(long position, Direction direction) {}
    private record View(Vec3 origin, Vec3 right, Vec3 up, Vec3 forward) {
        Vec3 transform(Vec3 v) { return new Vec3(v.dot(right),v.dot(up),v.dot(forward)); }
    }
    // Scratch storage belongs to one sampling loop, never to a shared Surface.
    private static final class MaterialPoint {
        double u, v, z;
    }
    private record Lights(float sky, float sun, float local, float emission) {}

    private record Surface(LabPbrMaterials.Face face, Vec3 normal, Vec3 anchor, Vec3 b, Vec3 c,
                           Vec3 tangent, Vec3 bitangent, double plane, int tint, int fallback,
                           boolean translucent, Lights light) {
        boolean intersect(double vx, double vy, double visibleDepth, MaterialPoint point) {
            double denominator = normal.x*vx+normal.y*vy+normal.z;
            if (denominator >= -1e-5) return false;
            double z = plane/denominator;
            if (z < .25 || (translucent ? visibleDepth > 0 && visibleDepth < z-.04-.008*z
                    : !(visibleDepth > 0 && Math.abs(visibleDepth-z) <= .035+.008*z))) return false;
            double x = vx*z-anchor.x, y = vy*z-anchor.y, rz = z-anchor.z;
            double s = x*b.x+y*b.y+rz*b.z, t = x*c.x+y*c.y+rz*c.z;
            if (s < -.001 || s > 1.001 || t < -.001 || t > 1.001) return false;
            point.u = face == null ? s : face.u()+s*face.ub()+t*face.uc();
            point.v = face == null ? t : face.v()+s*face.vb()+t*face.vc();
            point.z = z;
            return true;
        }

        int albedo(MaterialPoint p) {
            int base = face == null ? fallback : face.maps().albedo(p.u,p.v);
            if (base < 0 || tint == 0xffffff) return base;
            return ((base>>>16)*(tint>>>16)/255)<<16 | (((base>>>8)&255)*((tint>>>8)&255)/255)<<8
                    | (base&255)*(tint&255)/255;
        }

        boolean write(float[] input, int i, MaterialPoint p) {
            int rgb = albedo(p);
            if (rgb < 0) return false;
            input[i+1] = (float)p.z;
            input[i+2] = input[i+12] = (float)normal.x;
            input[i+3] = input[i+13] = (float)normal.y;
            input[i+4] = input[i+14] = (float)normal.z;
            for (int channel = 0; channel < 3; channel++) input[i+5+channel] = (float)Z8Frame.linearRgb(rgb,channel);
            input[i+8] = translucent ? .075f : .68f;
            input[i+9] = input[i+10] = input[i+11] = translucent ? .025f : .04f;
            boolean labPbr = face != null && face.maps().write(input,i,p.u,p.v,normal,tangent,bitangent);
            input[i+15] = light.sky;
            input[i+16] = light.sun;
            input[i+17] = light.local;
            input[i+18] = Math.max(light.emission,labPbr ? face.maps().emission(p.u,p.v) : 0);
            return true;
        }
    }

    private final int rows;
    private final double tanX, tanY;
    private final Surface[] probes;

    private PhotoPathTracing(int rows, double tanX, double tanY, Surface[] probes) {
        this.rows = rows;
        this.tanX = tanX;
        this.tanY = tanY;
        this.probes = probes;
    }

    static PhotoPathTracing capture(ClientLevel level, Camera camera, double halfTan, double aspect,
                                    LabPbrMaterials materials) {
        if (!(halfTan > 0 && halfTan < 10 && aspect > 0 && Double.isFinite(aspect))) return null;
        var view = new View(camera.position(),new Vec3(camera.leftVector()).scale(-1),
                new Vec3(camera.upVector()),new Vec3(camera.forwardVector()));
        int rows = Math.clamp((int)Math.round(PROBE_WIDTH/aspect),16,80);
        var probes = new Surface[PROBE_WIDTH*rows];
        var surfaces = new HashMap<BlockFace,Optional<Surface>>();
        boolean sky = level.dimensionType().hasSkyLight();
        long time = level.getOverworldClockTime();
        double angle = Math.TAU*(Math.floorMod(time,24000)-6000)/24000;
        var sun = new Vec3(-Math.sin(angle),Math.cos(angle),0);
        double daylight = sky ? SceneRadiometry.skyScale(time,level.getRainLevel(1),level.getThunderLevel(1)) : 0;
        boolean found = false;
        for (int y = 0; y < rows; y++) {
            for (int x = 0; x < PROBE_WIDTH; x++) {
                double vx = (2*(x+.5)/PROBE_WIDTH-1)*halfTan*aspect;
                double vy = (1-2*(y+.5)/rows)*halfTan;
                var ray = view.forward.add(view.right.scale(vx)).add(view.up.scale(vy)).normalize();
                var hit = level.clip(new ClipContext(view.origin,view.origin.add(ray.scale(RANGE)),
                        ClipContext.Block.OUTLINE,ClipContext.Fluid.ANY,CollisionContext.empty()));
                if (hit.getType() != HitResult.Type.BLOCK) continue;
                var pos = hit.getBlockPos();
                var side = hit.getDirection();
                var surface = surfaces.computeIfAbsent(new BlockFace(pos.asLong(),side),ignored ->
                        Optional.ofNullable(surface(level,view,materials,hit,sun,daylight))).orElse(null);
                probes[y*PROBE_WIDTH+x] = surface;
                found |= surface != null;
            }
        }
        return found ? new PhotoPathTracing(rows,halfTan*aspect,halfTan,probes) : null;
    }

    private static Surface surface(ClientLevel level, View view, LabPbrMaterials materials,
                                   BlockHitResult hit, Vec3 sun, double daylight) {
        BlockPos pos = hit.getBlockPos();
        BlockState state = level.getBlockState(pos);
        Direction side = hit.getDirection();
        boolean water = state.is(Blocks.WATER) && side == Direction.UP;
        boolean ice = state.is(Blocks.ICE);
        boolean translucent = water || ice;
        if (!translucent && (!state.canOcclude() || !state.isCollisionShapeFullBlock(level,pos))) return null;
        var face = translucent ? null : materials.face(state,pos,side);
        if (face == null && !translucent) return null;
        var n = new Vec3(side.getStepX(),side.getStepY(),side.getStepZ());
        Vec3 local = face == null ? new Vec3(side.getStepX()>0 ? 1 : 0,
                water ? hit.getLocation().y-pos.getY() : side.getStepY()>0 ? 1 : 0,side.getStepZ()>0 ? 1 : 0)
                : face.origin();
        Vec3 b = face == null ? (side.getAxis() == Direction.Axis.X ? new Vec3(0,0,1) : new Vec3(1,0,0)) : face.b();
        Vec3 c = face == null ? (side.getAxis() == Direction.Axis.Y ? new Vec3(0,0,1) : new Vec3(0,1,0)) : face.c();
        Vec3 anchor = Vec3.atLowerCornerOf(pos).add(local).subtract(view.origin);
        int tint = 0xffffff;
        if (face != null && face.tint() >= 0) {
            var color = Minecraft.getInstance().getBlockColors().getTintSource(state,face.tint());
            if (color != null) tint = color.colorInWorld(state,level,pos)&0xffffff;
        }
        int base = water ? level.getBlockTint(pos,net.minecraft.client.renderer.BiomeColors.WATER_COLOR_RESOLVER)&0xffffff
                : 0x8bb7dc;
        Vec3 normal = view.transform(n);
        return new Surface(face,normal,view.transform(anchor),view.transform(b),view.transform(c),
                face == null ? null : view.transform(face.tangent()),face == null ? null : view.transform(face.bitangent()),
                anchor.dot(n),tint,base,translucent,lights(level,pos,side,state,n,sun,daylight,water,local.y));
    }

    private static Lights lights(ClientLevel level, BlockPos pos, Direction side, BlockState state, Vec3 normal,
                                 Vec3 sun, double daylight, boolean water, double faceY) {
        var outside = pos.relative(side);
        boolean hasSky = level.dimensionType().hasSkyLight();
        double sky = hasSky ? level.getBrightness(LightLayer.SKY,outside)/15.0 : 0;
        double local = level.getBrightness(LightLayer.BLOCK,outside)/15.0;
        double incidence = Math.max(0,normal.dot(sun));
        double direct = 0;
        if (daylight > .015 && sun.y > 0 && incidence > 0 && sky > 0) {
            Vec3 first = water ? Vec3.atLowerCornerOf(pos).add(.5,faceY+.028,.5)
                    : Vec3.atCenterOf(pos).add(normal.scale(.528));
            var shadow = level.clip(new ClipContext(first,first.add(sun.scale(RANGE)),ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE,CollisionContext.empty()));
            if (shadow.getType() == HitResult.Type.MISS) direct = daylight*incidence*.86;
        }
        return new Lights((float)(daylight*.38*sky*sky+.018*sky), (float)direct,
                (float)(.34*local*local+(hasSky ? .012 : .035)),
                (float)Math.pow(state.getLightEmission()/15.0,2)*2.25f);
    }

    Result apply(Z8Frame frame, PhotoPathSettings settings) {
        if (frame.depth() == null) return new Result(0,"depth unavailable");
        boolean gpu = CudaPhotoBackend.availability() == CudaPhotoBackend.Availability.READY;
        int edge = gpu ? 416 : 288;
        double scale = Math.min(1,edge/(double)Math.max(frame.width(),frame.height()));
        int width = Math.max(2,(int)(frame.width()*scale)), height = Math.max(2,(int)(frame.height()*scale));
        var input = new float[width*height*INPUT];
        var surfaces = new Surface[width*height];
        int coverage = sample(frame,width,height,input,surfaces);
        if (coverage == 0) return new Result(0,"no depth-matched material");
        var result = gpu ? CudaPhotoBackend.trace(input,width,height,(float)tanX,(float)tanY,settings) : null;
        String backend = result == null ? "CPU" : CudaPhotoBackend.lastTracer().name();
        if (result == null) result = CpuPhotoPaths.trace(input,width,height,(float)tanX,(float)tanY,settings);
        result = filter(input,surfaces,result,width,height);
        long changed = render(frame,input,surfaces,result,width,height,settings.strength()/100.0);
        return new Result(changed,backend+", "+coverage+"/"+(width*height)+" surface samples");
    }

    private static float[] filter(float[] input, Surface[] surfaces, float[] lighting, int width, int height) {
        var filtered = lighting.clone();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y*width+x;
                var current = surfaces[index];
                if (current == null) continue;
                int dst = index*OUTPUT, src = index*INPUT;
                float diffuseWeight = 4, specularWeight = 4;
                for (int c = 0; c < 3; c++) {
                    filtered[dst+c] *= 4;
                    filtered[dst+4+c] *= 4;
                }
                filtered[dst+7] *= 4;
                for (int yy = Math.max(0,y-1); yy <= Math.min(height-1,y+1); yy++) {
                    for (int xx = Math.max(0,x-1); xx <= Math.min(width-1,x+1); xx++) {
                        int neighbor = yy*width+xx;
                        if (neighbor == index || !alike(input,current,surfaces[neighbor],index,neighbor)) continue;
                        int i = neighbor*INPUT, j = neighbor*OUTPUT;
                        if (Math.abs(input[src+18]-input[i+18]) > .15f) continue;
                        float specular = input[src+8] < .12f ? .35f : 1;
                        if (Math.abs(input[src+8]-input[i+8]) > .12f) specular = 0;
                        for (int c = 0; c < 3; c++) {
                            filtered[dst+c] += lighting[j+c];
                            filtered[dst+4+c] += lighting[j+4+c]*specular;
                        }
                        filtered[dst+7] += lighting[j+7];
                        diffuseWeight++;
                        specularWeight += specular;
                    }
                }
                for (int c = 0; c < 3; c++) {
                    filtered[dst+c] /= diffuseWeight;
                    filtered[dst+4+c] /= specularWeight;
                }
                filtered[dst+7] /= diffuseWeight;
            }
        }
        return filtered;
    }

    private int sample(Z8Frame frame, int width, int height, float[] input, Surface[] surfaces) {
        int covered = 0;
        var point = new MaterialPoint();
        for (int y = 0; y < height; y++) {
            double v = (y+.5)/height;
            double vy = (1-2*v)*tanY;
            double py = Math.clamp(v*rows-.5,0,rows-1.000001);
            int top = (int)py;
            for (int x = 0; x < width; x++) {
                double u = (x+.5)/width;
                double vx = (2*u-1)*tanX;
                int index = y*width+x, i = index*INPUT;
                double depth = visibleDepth(frame,u,v);
                input[i] = (float)depth;
                double px = Math.clamp(u*PROBE_WIDTH-.5,0,PROBE_WIDTH-1.000001);
                int left = (int)px;
                int nearest = (px-left > .5 ? 1 : 0) | (py-top > .5 ? 2 : 0);
                for (int j = 0; j < 4; j++) {
                    int cell = nearest^j;
                    var s = probes[(top+(cell>>>1))*PROBE_WIDTH+left+(cell&1)];
                    if (s != null && s.intersect(vx,vy,depth,point) && s.write(input,i,point)) {
                        surfaces[index] = s;
                        covered++;
                        break;
                    }
                }
            }
        }
        return covered;
    }

    private static double visibleDepth(Z8Frame frame, double u, double v) {
        double inverse = frame.depth().at(u,v);
        return inverse > 0 ? 1/inverse : 0;
    }

    private long render(Z8Frame frame, float[] input, Surface[] surfaces, float[] results, int width, int height, double strength) {
        return IntStream.range(0,frame.height()).parallel().mapToLong(y -> {
            var point = new MaterialPoint();
            double v = (y+.5)/frame.height(), vy = (1-2*v)*tanY;
            double py = Math.clamp(v*height-.5,0,height-1);
            int y0 = (int)py, y1 = Math.min(height-1,y0+1), row = y*frame.width();
            long changed = 0;
            for (int x = 0; x < frame.width(); x++) {
                double u = (x+.5)/frame.width(), vx = (2*u-1)*tanX;
                double px = Math.clamp(u*width-.5,0,width-1);
                int x0 = (int)px, x1 = Math.min(width-1,x0+1);
                int nearest = (px-x0 > .5 ? 1 : 0) | (py-y0 > .5 ? 2 : 0);
                double depth = visibleDepth(frame,u,v);
                int albedo = -1, selected = -1;
                // An adjacent trace sample may own the exact boundary pixel even if the closest one does not.
                for (int j = 0; j < 4; j++) {
                    int cell = nearest^j;
                    int candidate = ((cell&2) == 0 ? y0 : y1)*width+((cell&1) == 0 ? x0 : x1);
                    var surface = surfaces[candidate];
                    if (surface != null && surface.intersect(vx,vy,depth,point) && (albedo=surface.albedo(point)) >= 0) {
                        selected = candidate;
                        break;
                    }
                }
                if (selected < 0) continue;
                int a = y0*width+x0, b = y0*width+x1, c = y1*width+x0, d = y1*width+x1;
                boolean smooth = smooth(input,surfaces,selected,a,b,c,d);
                if (!smooth) a = b = c = d = selected;
                double tx = px-x0, ty = py-y0;
                double red = detail(results,albedo,a,b,c,d,0,tx,ty);
                double green = detail(results,albedo,a,b,c,d,1,tx,ty);
                double blue = detail(results,albedo,a,b,c,d,2,tx,ty);
                double occlusion = bilinear(results,a,b,c,d,7,tx,ty);
                int old = frame.pixels()[row+x];
                int rgb = blendDetail(old,red,green,blue,occlusion,strength*Math.clamp((RANGE-point.z)/8,0,1));
                if (rgb != old) {
                    frame.pixels()[row+x] = rgb;
                    changed++;
                }
            }
            return changed;
        }).sum();
    }

    private static double detail(float[] results, int albedo, int a, int b, int c, int d, int band, double x, double y) {
        return .20*Z8Frame.linearRgb(albedo,band)*bilinear(results,a,b,c,d,band,x,y)
                + .35*bilinear(results,a,b,c,d,band+4,x,y);
    }

    static int blendDetail(int rgb, double red, double green, double blue, double occlusion, double strength) {
        if (strength <= 0 || !(red > 0 || green > 0 || blue > 0 || occlusion > 0)) return rgb;
        double r = Z8Frame.linearRgb(rgb,0), g = Z8Frame.linearRgb(rgb,1), b = Z8Frame.linearRgb(rgb,2);
        double luma = .2126*r+.7152*g+.0722*b;
        double weight = Math.clamp(strength,0,1)*Math.clamp((1-luma)/.25,0,1);
        double shadow = 1-.12*weight*Math.clamp(occlusion,0,1);
        // Cap the positive delta together to retain the tint of the reflected or bounced light.
        double peak = Math.max(red,Math.max(green,blue));
        double addition = peak > 0 ? weight*Math.min(1,.18*luma/peak) : 0;
        int rr = RecordingMedia.encodeSrgb(Math.fma(red,addition,r*shadow));
        int gg = RecordingMedia.encodeSrgb(Math.fma(green,addition,g*shadow));
        int bb = RecordingMedia.encodeSrgb(Math.fma(blue,addition,b*shadow));
        return (rgb&0xff000000) | rr<<16 | gg<<8 | bb;
    }

    private static boolean smooth(float[] input, Surface[] surfaces, int center, int a, int b, int c, int d) {
        var s = surfaces[center];
        return alike(input,s,surfaces[a],center,a) && alike(input,s,surfaces[b],center,b)
                && alike(input,s,surfaces[c],center,c) && alike(input,s,surfaces[d],center,d);
    }

    private static boolean alike(float[] input, Surface s, Surface t, int a, int b) {
        if (s == t) return true;
        if (t == null || s.face != t.face || s.normal.dot(t.normal) < .999 || Math.abs(s.plane-t.plane) > .018) return false;
        return Math.abs(input[a*INPUT+16]-input[b*INPUT+16]) < .02;
    }

    private static double bilinear(float[] r, int a, int b, int c, int d, int channel, double x, double y) {
        double l = Math.fma(x,r[b*OUTPUT+channel]-r[a*OUTPUT+channel],r[a*OUTPUT+channel]);
        double h = Math.fma(x,r[d*OUTPUT+channel]-r[c*OUTPUT+channel],r[c*OUTPUT+channel]);
        return Math.fma(y,h-l,l);
    }
}
