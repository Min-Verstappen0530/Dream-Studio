package dev.physicalcamera;

import java.lang.reflect.Proxy;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import org.slf4j.LoggerFactory;

/** Let the camera rig own the arms without drawing another local player over the viewfinder. */
final class FirstPersonCompatibility {
    private FirstPersonCompatibility() {}

    static void install() {
        if (!FabricLoader.getInstance().isModLoaded("firstperson")) return;
        try {
            var api = Class.forName("dev.tr7zw.firstperson.api.FirstPersonAPI");
            var type = Class.forName("dev.tr7zw.firstperson.api.ActivationHandler");
            var prevent = type.getMethod("preventFirstperson");
            if (!type.isInterface() || prevent.getReturnType() != boolean.class) return;
            var handler = Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(proxy,method,args) -> {
                if (method.equals(prevent)) {
                    var player = Minecraft.getInstance().player;
                    return player != null && (ownsHands(player.getMainHandItem()) || ownsHands(player.getOffhandItem()));
                }
                if (method.isDefault()) return java.lang.reflect.InvocationHandler.invokeDefault(proxy,method,args);
                return switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "Dream Studio camera hands";
                    default -> false;
                };
            });
            api.getMethod("registerPlayerHandler",Object.class).invoke(null,handler);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LoggerFactory.getLogger("physical_camera").debug("First-person model integration unavailable",e);
        }
    }

    private static boolean ownsHands(ItemStack stack) {
        return !stack.isEmpty() && (CameraEquipment.isBody(stack) || CameraEquipment.isHdLens(stack));
    }
}
