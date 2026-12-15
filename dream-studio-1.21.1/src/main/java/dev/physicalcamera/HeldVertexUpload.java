package dev.physicalcamera;

import com.mojang.blaze3d.vertex.*;
import java.util.List;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.OverlayTexture;

final class HeldVertexUpload {
    private static final int CHUNK=32768;
    private HeldVertexUpload() {}
    static void upload(List<VertexBuffer> output,List<BakedQuad> faces,PoseStack.Pose pose,boolean tint) {
        try (var bytes=new ByteBufferBuilder(CHUNK*4*36+256)) {
            for(int start=0;start<faces.size();start+=CHUNK) {
                int end=Math.min(start+CHUNK,faces.size());
                BufferBuilder builder=null;
                for(int i=start;i<end;i++) {
                    var face=faces.get(i);
                    if(face.isTinted()!=tint) continue;
                    if(builder==null) {
                        builder=new BufferBuilder(bytes,VertexFormat.Mode.QUADS,DefaultVertexFormat.NEW_ENTITY);
                    }
                    builder.putBulkData(pose,face,1,1,1,1,0,OverlayTexture.NO_OVERLAY);
                }
                if(builder==null) continue;
                var buffer=new VertexBuffer(VertexBuffer.Usage.STATIC);
                output.add(buffer);
                buffer.bind();
                buffer.upload(builder.buildOrThrow());
            }
        }
    }
}
