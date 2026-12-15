package dev.physicalcamera;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public interface CameraPlayerRig {
    String ARM = "physical_camera_arm";
    String FOREARM = "forearm";
    String SLEEVE = "sleeve";
    int BONE_LENGTH = 5;

    Frame physicalCamera$frame();
    void physicalCamera$pose(PlayerCameraPose.Hold hold, float pitch, float yaw, float stride, float walk);

    record Frame(PlayerCameraPose.Hold hold, Matrix4f item) {}

    static void addArms(MeshDefinition mesh, CubeDeformation skin, boolean slim) {
        var root = mesh.getRoot();
        for (String name : new String[]{"right_arm","left_arm"}) {
            boolean right = name.equals("right_arm");
            var arm = root.getChild(name);
            float x = right ? (slim ? -2 : -3) : -1;
            float width = slim ? 3 : 4;
            int u = right ? 40 : 32, v = right ? 16 : 48;
            int sleeveU = right ? 40 : 48, sleeveV = right ? 32 : 48;
            var cuff = skin.extend(.25f);
            var upper = arm.addOrReplaceChild(ARM,cube(x,-2,width,7,u,v,skin),PartPose.ZERO);
            var lower = upper.addOrReplaceChild(FOREARM,cube(x,0,width,5,u,v+7,skin.extend(.16f)),
                    PartPose.offset(0,BONE_LENGTH,0));
            upper.addOrReplaceChild(SLEEVE,cube(x,-2,width,7,sleeveU,sleeveV,cuff),PartPose.ZERO);
            lower.addOrReplaceChild(SLEEVE,cube(x,0,width,5,sleeveU,sleeveV+7,cuff.extend(.16f)),PartPose.ZERO);
        }
    }

    private static CubeListBuilder cube(float x, float y, float width, float height, int u, int v, CubeDeformation skin) {
        return CubeListBuilder.create().texOffs(u,v).addBox(x,y,-2,width,height,4,skin);
    }

    static void reset(ModelPart arm, ModelPart sleeve) {
        if (!arm.hasChild(ARM)) return;
        arm.getChild(ARM).visible = false;
        arm.skipDraw = false;
        sleeve.skipDraw = false;
    }

    static Frame pose(PlayerCameraPose.Hold held, ModelPart right, ModelPart left,
                      ModelPart rightSleeve, ModelPart leftSleeve, ModelPart body,
                      float lookPitch, float lookYaw, float stride, float walk) {
        if (held == null || !right.hasChild(ARM) || !left.hasChild(ARM)) return null;
        float lift = held.lift(), rest = 1-lift;
        float gait = (float)Math.cos(stride*.6662)*Math.min(1,walk)*rest;
        float release = held.release();
        float reach = .78f;
        float x = -.034f*rest + .015f*gait;
        float y = .346f*rest-.143f*lift + (body.y/16f) + .015f*gait+.008f*release;
        float z = -.263f*rest-.345f*lift-.027f*body.xRot;
        float pitch = .36f*rest + CameraMath.clamp(lookPitch,-1.15f,1.15f)*(.15f+.55f*lift);
        // Follow the view direction when raised, including the body's counter-rotation during walking.
        float yaw = CameraMath.clamp(lookYaw,-1.45f,1.45f)*lift
                + (CameraMath.clamp(lookYaw,-.8f,.8f)*.12f+.065f)*rest;
        float roll = -.10f*rest+.035f*gait+.023f*release;
        var matrix = new Matrix4f().translation(x,y,z).rotateYXZ(yaw,pitch,roll)
                .rotateZ((float)Math.PI).scale(reach);
        var grip = matrix.transformPosition(Z8Presentation.gripPoint(release));
        var support = matrix.transformPosition(Z8Presentation.supportPoint(held.focal(),held.zoom()));
        // Keep both palms on the rig when a long lens or steep aim stretches an arm.
        limitReach(matrix,grip,support,left);
        limitReach(matrix,support,grip,right);
        bend(right,rightSleeve,grip,-1);
        bend(left,leftSleeve,support,1);
        return new Frame(held,matrix.scale(Z8Presentation.SCALE));
    }

    private static void limitReach(Matrix4f matrix, Vector3f other, Vector3f hand, ModelPart arm) {
        var offset = new Vector3f(arm.x/16,arm.y/16,arm.z/16).sub(hand);
        float distance = offset.length();
        float reach = (2*BONE_LENGTH-.25f)/16;
        if (distance <= reach) return;
        offset.mul((distance-reach)/distance);
        matrix.translateLocal(offset.x,offset.y,offset.z);
        hand.add(offset);
        other.add(offset);
    }

    private static void bend(ModelPart arm, ModelPart sleeve, Vector3f hand, float side) {
        // Solve in player-model coordinates. The elbows bend downward and away from the ribs.
        var shoulder = new Vector3f(arm.x,arm.y,arm.z);
        var toHand = new Vector3f(hand).mul(16).sub(shoulder);
        float length = toHand.length();
        var axis = new Vector3f(toHand).div(Math.max(.001f,length));
        var pole = new Vector3f(side*.56f,1,.13f);
        pole.fma(-pole.dot(axis),axis).normalize();
        float halfSpan = CameraMath.clamp(length*.5f,.4f,BONE_LENGTH-.02f);
        float bend = (float)Math.sqrt(BONE_LENGTH*BONE_LENGTH-halfSpan*halfSpan);
        var upperVector = new Vector3f(axis).mul(halfSpan).fma(bend,pole);
        var lowerVector = new Vector3f(toHand).sub(upperVector);
        var upperRotation = new Quaternionf().rotationTo(0,1,0,upperVector.x,upperVector.y,upperVector.z);
        var lowerRotation = new Quaternionf().rotationTo(0,1,0,lowerVector.x,lowerVector.y,lowerVector.z);
        rotate(arm,upperRotation);
        var upper = arm.getChild(ARM);
        var lower = upper.getChild(FOREARM);
        rotate(lower,new Quaternionf(upperRotation).conjugate().mul(lowerRotation));
        lower.yScale = CameraMath.clamp(lowerVector.length()/BONE_LENGTH,.88f,1.10f);
        upper.visible = true;
        upper.getChild(SLEEVE).visible = sleeve.visible;
        lower.getChild(SLEEVE).visible = sleeve.visible;
        arm.skipDraw = true;
        sleeve.skipDraw = true;
    }

    private static void rotate(ModelPart part, Quaternionf rotation) {
        var xyz = rotation.getEulerAnglesZYX(new Vector3f());
        part.setRotation(xyz.x,xyz.y,xyz.z);
    }

}
