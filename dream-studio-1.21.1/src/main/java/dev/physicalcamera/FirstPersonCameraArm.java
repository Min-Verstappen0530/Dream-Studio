package dev.physicalcamera;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Skin geometry for the two segments of each first-person camera arm. */
public final class FirstPersonCameraArm {
    private static final float UPPER_LENGTH = 7;
    private static final float FOREARM_LENGTH = 5;
    private static final float WIDTH_SCALE = .70f;
    private static final Mesh[] MESHES = new Mesh[8];

    public record Mesh(ModelPart upper,ModelPart forearm) {}
    public record Pose(Matrix4f upper,Matrix4f forearm) {}

    private FirstPersonCameraArm() {}

    public static Mesh mesh(boolean right,boolean slim,boolean sleeve) {
        int index = (right ? 1 : 0) | (slim ? 2 : 0) | (sleeve ? 4 : 0);
        if (MESHES[index] == null) {
            var definition = new MeshDefinition();
            var root = definition.getRoot();
            float width = slim ? 3 : 4;
            int u = right ? 40 : 32, v = right ? 16 : 48;
            int sleeveU = right ? 40 : 48, sleeveV = right ? 32 : 48;
            var cuff = new CubeDeformation(.18f,0,.18f);
            var upper = root.addOrReplaceChild("upper",segment(width,UPPER_LENGTH,u,v,CubeDeformation.NONE),PartPose.ZERO);
            var lower = root.addOrReplaceChild("forearm",segment(width,FOREARM_LENGTH,u,v+7,CubeDeformation.NONE),PartPose.ZERO);
            if (sleeve) {
                upper.addOrReplaceChild("sleeve",segment(width,UPPER_LENGTH,sleeveU,sleeveV,cuff),PartPose.ZERO);
                lower.addOrReplaceChild("sleeve",segment(width,FOREARM_LENGTH,sleeveU,sleeveV+7,cuff),PartPose.ZERO);
            }
            var model = LayerDefinition.create(definition,64,64).bakeRoot();
            MESHES[index] = new Mesh(model.getChild("upper"),model.getChild("forearm"));
        }
        return MESHES[index];
    }

    private static CubeListBuilder segment(float width,float length,int u,int v,CubeDeformation skin) {
        return CubeListBuilder.create().texOffs(u,v).addBox(-width/2,0,-2,width,length,4,skin);
    }

    public static Pose pose(Matrix4f camera,boolean right,int focal,double zoom,float lift,float release) {
        float side = right ? 1 : -1;
        // The shoulder stays just behind the screen edge. Both wrists share the item's transform.
        float rest = 1-lift;
        float shoulderWidth = right ? .34f : .35f+.12f*rest;
        var shoulder = new Vector3f(side*shoulderWidth,-.66f+.11f*lift,-.26f);
        var grip = right ? Z8Presentation.gripPoint(release) : Z8Presentation.supportPoint(focal,zoom);
        var wrist = camera.transformPosition(grip);
        var direction = new Vector3f(wrist).sub(shoulder).normalize();
        var outward = new Vector3f(side*(right ? .55f : .72f+1.35f*rest),right ? -1 : -.58f+1.93f*rest,.1f-.27f*rest);
        outward.fma(-outward.dot(direction),direction).normalize();
        float bend = right ? .12f : .15f+.20f*rest;
        var elbow = new Vector3f(shoulder).lerp(wrist,.52f).fma(bend,outward);

        // Let both skin segments overlap at the elbow as the forearm bends.
        return new Pose(bone(shoulder,elbow,UPPER_LENGTH,0,.030f),
                bone(elbow,wrist,FOREARM_LENGTH,.027f,.045f));
    }

    private static Matrix4f bone(Vector3f start,Vector3f end,float modelLength,float overlapStart,float overlapEnd) {
        var axis = new Vector3f(end).sub(start);
        float length = axis.length();
        axis.div(length);
        var origin = new Vector3f(start).fma(-overlapStart,axis);
        var rotation = new Quaternionf().rotationTo(0,1,0,axis.x,axis.y,axis.z);
        return new Matrix4f().translation(origin).rotate(rotation)
                .scale(WIDTH_SCALE,(length+overlapStart+overlapEnd)*16/modelLength,WIDTH_SCALE);
    }
}
