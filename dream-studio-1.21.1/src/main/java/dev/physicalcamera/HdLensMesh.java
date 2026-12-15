package dev.physicalcamera;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import org.joml.Vector3f;

/** Stream lens-space coordinates without retaining the raw mesh alongside the baked model. */
public final class HdLensMesh {
    private static final float POSITION_SCALE = .1f / 16;
    private static final float UV_SCALE = 1f / 65535;
    private static final System.Logger LOGGER = System.getLogger(HdLensMesh.class.getName());

    public static HdLensMesh forTexture(String texture) {
        return switch (texture) {
            case "item/z8_hd" -> Body.MESH;
            case "item/z14_hd" -> Meshes.ULTRAWIDE;
            case "item/z24_hd" -> Meshes.STANDARD;
            case "item/z100_hd" -> LongZoom.LENS;
            case "item/z600_hd" -> Supertelephoto.LENS;
            default -> null;
        };
    }

    private static final class Body {
        static final HdLensMesh MESH=load("z8_hd",5.50f);
    }
    private static final class Meshes {
        static final HdLensMesh ULTRAWIDE = load("z14_hd",14.02f);
        static final HdLensMesh STANDARD = load("z24_hd",13.69f);
    }
    private static final class LongZoom {
        static final HdLensMesh LENS = load("z100_hd",19.1f);
    }
    private static final class Supertelephoto {
        static final HdLensMesh LENS = load("z600_hd",29.85f);
    }

    private final String name;
    private final float freeFlange;

    private HdLensMesh(String name,float freeFlange) {
        this.name=name;
        this.freeFlange=freeFlange;
    }

    private static HdLensMesh load(String name,float flange) { return new HdLensMesh(name,flange); }

    @FunctionalInterface
    public interface FaceConsumer {
        void accept(Vector3f[] corners, float[] u, float[] v, Vector3f normal);
    }

    public void bake(boolean mounted, int part, boolean glass, FaceConsumer consumer) {
        FaceConsumer[] sections=new FaceConsumer[6];
        int base=glass ? 3:0;
        if (part>=0) sections[base+part]=consumer;
        else {
            sections[base]=consumer;
            sections[base+(part==-2?2:1)]=consumer;
        }
        decode(mounted,sections,false);
    }

    // Internal consumers copy vertex data directly into the native version's BakedQuad.
    boolean decode(boolean mounted, FaceConsumer[] sections, boolean reuse) {
        float x=(mounted?6.47f:8)/16, y=(mounted?6.69f:8)/16, z=(mounted?5.5f:freeFlange)/16;
        String resource="/assets/physical_camera/models/mesh/"+name+".bin";
        try (var data=HdLensMesh.class.getResourceAsStream(resource)) {
            if (data==null) throw new IOException("Missing "+resource);
            var in=new DataInputStream(new BufferedInputStream(data));
            if (in.readInt()!=0x44534c33) throw new IOException("Invalid model header");
            int[] counts=new int[6];
            int remaining=name.equals("z600_hd")?1_100_000:800_000;
            for (int i=0;i<counts.length;i++) {
                int count=in.readInt();
                if(count<0 || count>remaining) throw new IOException("Invalid model size");
                counts[i]=count;
                remaining-=count;
            }
            var block=java.nio.ByteBuffer.allocate(64*1024);
            var normal=new Vector3f();
            var side=new Vector3f();
            var positions=corners();
            float[] u=new float[4],v=new float[4];
            for(int i=0;i<counts.length;i++) {
                var consumer=sections[i];
                int left=counts[i];
                if (consumer==null) {
                    in.skipNBytes(64L*left);
                    continue;
                }
                while(left>0) {
                    int n=Math.min(left,1024);
                    in.readFully(block.array(),0,n*64);
                    block.clear();
                    for(int q=0;q<n;q++) {
                        if (!reuse) {
                            positions=corners();
                            u=new float[4];
                            v=new float[4];
                            normal=new Vector3f();
                        }
                        for(int j=0;j<4;j++) {
                            float pz=z+block.getFloat()*POSITION_SCALE;
                            positions[j].set(x+block.getFloat()*POSITION_SCALE,y+block.getFloat()*POSITION_SCALE,pz);
                            u[j]=(block.getShort()&0xffff)*UV_SCALE;
                            v[j]=1-(block.getShort()&0xffff)*UV_SCALE;
                        }
                        positions[1].sub(positions[0],normal).cross(positions[2].sub(positions[0],side));
                        if(normal.lengthSquared()<1e-24f) {
                            positions[2].sub(positions[0],normal).cross(positions[3].sub(positions[0],side));
                            if(normal.lengthSquared()<1e-24f) continue;
                        }
                        consumer.accept(positions,u,v,normal);
                    }
                    left-=n;
                }
            }
            if(in.read()!=-1) throw new IOException("Unexpected trailing mesh data");
            return true;
        } catch (IOException error) {
            LOGGER.log(System.Logger.Level.ERROR,"Could not load "+resource,error);
            return false;
        }
    }

    private static Vector3f[] corners() {
        return new Vector3f[]{new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
    }
}
