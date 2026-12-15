package dev.physicalcamera;

public final class HdLensBakedModel {
    private static boolean inventoryPortrait;

    private HdLensBakedModel() {}

    public static boolean inventoryPortrait() { return inventoryPortrait; }

    public static void drawInventoryPortrait(Runnable draw) {
        boolean previous = inventoryPortrait;
        inventoryPortrait = true;
        try {
            draw.run();
        } finally {
            inventoryPortrait = previous;
        }
    }
}
