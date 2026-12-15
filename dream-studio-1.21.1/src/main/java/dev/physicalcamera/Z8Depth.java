package dev.physicalcamera;

record Z8Depth(int width, int height, float[] inverseMetres, float offsetX, float offsetY) {

    record Viewport(float scaleX, float scaleY, float offsetU, float offsetV) {
        static final Viewport FULL = new Viewport(1,1,0,0);
        boolean remapped() { return scaleX != 1 || scaleY != 1 || offsetU != 0 || offsetV != 0; }

        Z8ReadRegion depthRegion(int width, int height, Z8ReadRegion colour) {
            float xOffset = offsetU*width, yOffset = offsetV*height;
            int left = CameraMath.clamp(Math.round(colour.x()*scaleX+xOffset),0,width-1);
            int bottom = CameraMath.clamp(Math.round(colour.bottom(height)*scaleY+yOffset),0,height-1);
            int right = CameraMath.clamp(Math.round((colour.x()+colour.width())*scaleX+xOffset),left+1,width);
            int top = CameraMath.clamp(Math.round((height-colour.y())*scaleY+yOffset),bottom+1,height);
            return new Z8ReadRegion(left,height-top,right-left,top-bottom);
        }
    }

    Z8Depth(int width, int height, float[] inverseMetres) { this(width,height,inverseMetres,0,0); }

    double at(double u, double v) {
        return inverseMetres[indexAt(u,v)];
    }

    int indexAt(double u, double v) {
        int x = CameraMath.clamp((int)(u*width+offsetX),0,width-1);
        int y = CameraMath.clamp((int)(v*height+offsetY),0,height-1);
        return y*width+x;
    }
}
