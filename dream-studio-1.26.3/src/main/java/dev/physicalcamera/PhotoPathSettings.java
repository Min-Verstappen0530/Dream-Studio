package dev.physicalcamera;

record PhotoPathSettings(boolean enabled, int bounces, int rays, int strength, boolean cudaAcceleration) {
    static final int MAX_BOUNCES = 5, MAX_RAYS = 64;
    static final PhotoPathSettings DEFAULT = new PhotoPathSettings(false,2,8,40,true);

    PhotoPathSettings {
        bounces = Math.clamp(bounces,1,MAX_BOUNCES);
        rays = Math.clamp(rays,1,MAX_RAYS);
        strength = Math.clamp(strength,0,100);
    }

    PhotoPathSettings withQuality(boolean enabled, int bounces, int rays) {
        return new PhotoPathSettings(enabled,bounces,rays,strength,cudaAcceleration);
    }

    PhotoPathSettings withStrength(int strength) {
        return new PhotoPathSettings(enabled,bounces,rays,strength,cudaAcceleration);
    }

    PhotoPathSettings withCuda(boolean acceleration) {
        return new PhotoPathSettings(enabled,bounces,rays,strength,acceleration);
    }
}
