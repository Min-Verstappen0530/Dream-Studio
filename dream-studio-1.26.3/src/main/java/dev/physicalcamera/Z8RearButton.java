package dev.physicalcamera;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Rear controls calibrated against the active LCD in the raised HD model rear view. */
enum Z8RearButton {
    DELETE(708,517,36,29), AF_ON(1500,525,43,34), QUICK(1492,808,33,33),
    SETTINGS(1614,1084,34,34), ALBUM(1614,1191,33,32),
    PLUS(1491,1083,34,33), MINUS(1491,1191,33,32),
    UP(0,-1), RIGHT(1,0), DOWN(0,1), LEFT(-1,0), OK(1555,947,29,29);

    static final Z8RearButton[] BUTTONS = values();
    static final double LCD_X = 600, LCD_Y = 745, LCD_W = 651, LCD_H = 434;
    final int dx, dy;
    private final int cx, cy, rx, ry;
    private final List<Span> mask;
    private record Span(int x, int y, int end) {}

    Z8RearButton(int dx, int dy) { this(1555,947,87,82,dx,dy); }
    Z8RearButton(int x, int y, int w, int h) { this(x,y,w,h,0,0); }
    Z8RearButton(int x, int y, int w, int h, int dx, int dy) {
        this.cx=x; this.cy=y; this.rx=w; this.ry=h; this.dx=dx; this.dy=dy;
        mask = new ArrayList<>();
        for (int row=y-h; row<y+h; row++) {
            int start = 0;
            boolean inside = false;
            for (int col=x-w; col<=x+w; col++) {
                boolean hit = contains(col+.5,row+.5);
                if (hit && !inside) start = col;
                if (!hit && inside) mask.add(new Span(start,row,col));
                inside = hit;
            }
        }
    }

    boolean contains(double x, double y) {
        double u=(x-cx)/rx, v=(y-cy)/ry;
        if (u*u+v*v > 1) return false;
        if (dx == 0 && dy == 0) return true;
        if (Math.hypot(x-cx,y-cy) <= 30) return false;
        return Math.abs(u) > Math.abs(v) ? u*dx > 0 : v*dy > 0;
    }

    void highlight(GuiGraphicsExtractor g, double left, double top, double width, double height, int color) {
        double sx=width/LCD_W, sy=height/LCD_H;
        for (var span : mask) {
            int y=(int)Math.round(top+(span.y-LCD_Y)*sy);
            int endY=(int)Math.round(top+(span.y+1-LCD_Y)*sy);
            if (endY > y) g.fill((int)Math.round(left+(span.x-LCD_X)*sx),y,
                    (int)Math.round(left+(span.end-LCD_X)*sx),endY,color);
        }
    }
}
