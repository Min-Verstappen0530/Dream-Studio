package dev.physicalcamera;

import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class Z8Presentation {
    public static final float SCALE = .74f;
    public static final float DEPTH = -.63f;
    // Rear glass bounds measured in the exported 16-unit item coordinates.
    private static final Panel Z8 = new Panel(2.04,10.03,8.35,3.01,10.965);
    private static final Panel Z8_HD = new Panel(2.5683,9.2249,7.9930,3.5456,10.6419);
    private static final Panel X2D_II = new Panel(1.59,9.74,9.56,3.44,13.028);

    private Z8Presentation() {}

    public static float x(float lift) { return .052f*(1-lift); }
    public static float y(float lift) { return -.035f-.261f*(1-lift); }

    public static Matrix4f pose(float lift,float equip) {
        float rest = 1-lift;
        return new Matrix4f().translation(x(lift),y(lift)-.18f*(1-equip)*rest,DEPTH-.185f*rest)
                .rotateXYZ(-.30f*rest,.34f*rest,-.12f*rest);
    }

    // Wrist anchors are in camera-local coordinates, outside the model scale.
    static Vector3f gripPoint(float release) {
        return new Vector3f(.350f,-.045f-.009f*release,.138f);
    }

    static Vector3f supportPoint(int focal, double zoom) {
        float travel = (float)Math.clamp(zoom,0,1);
        // Tripod feet are on the fixed barrel, even when the zoom sleeve moves.
        return switch (focal) {
            case 0 -> new Vector3f(-.22f,-.315f,.035f);
            case 14 -> new Vector3f(-.16f,-.315f,-.318f);
            case 35 -> new Vector3f(-.17f,-.34f,-.333f-.05f*travel);
            case 58 -> supportFoot(6.47,.92,-1.12);
            case 100 -> supportFoot(6.90,1.99,-.50);
            case 600 -> supportFoot(7.22,2.93,-1.87);
            default -> new Vector3f(-.16f,-.304f,-.315f-.075f*travel);
        };
    }

    private static Vector3f supportFoot(double x, double y, double z) {
        return new Vector3f((float)itemOffset(x)-.066f,(float)itemOffset(y)-.032f,(float)itemOffset(z));
    }

    static Glass project(int width, int height, float fov) {
        return project(width,height,fov,SensorFormat.Z8_FX);
    }

    static Glass project(int width, int height, float fov, SensorFormat sensor) {
        return project(width,height,fov,sensor,false);
    }

    static Glass project(int width, int height, float fov, SensorFormat sensor, boolean hdBody) {
        Panel panel = sensor == SensorFormat.X2D_II ? X2D_II : hdBody ? Z8_HD : Z8;
        double pixelsPerUnit = height/(-2*(DEPTH+itemOffset(panel.depth))*Math.tan(Math.toRadians(fov/2)));
        double left = width*.5+(x(1)+itemOffset(panel.left))*pixelsPerUnit;
        double right = width*.5+(x(1)+itemOffset(panel.right))*pixelsPerUnit;
        double top = height*.5-(y(1)+itemOffset(panel.top))*pixelsPerUnit;
        double bottom = height*.5-(y(1)+itemOffset(panel.bottom))*pixelsPerUnit;
        return new Glass(left,top,right-left,bottom-top);
    }

    private static double itemOffset(double coordinate) { return (coordinate/16-.5)*SCALE; }
    private record Panel(double left, double right, double top, double bottom, double depth) {}
    record Glass(double x, double y, double width, double height) {}
}
