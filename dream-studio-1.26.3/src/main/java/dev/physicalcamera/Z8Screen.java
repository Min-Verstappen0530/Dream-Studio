package dev.physicalcamera;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.physicalcamera.mixin.Z8CameraFov;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;

final class Z8Screen extends Screen {
    private static final int WHITE = 0xfff3f2ed;
    private static final int PLACEHOLDER = 0xff898c86;
    private static final int RED = 0xffef6655;
    private static final int GREEN = 0xff92db95;
    private static final int BLACK = 0xff101215;
    private static final int BAR = 0xe0101215;
    private static final int UI_HEIGHT = 204;
    private static final int MAX_FOCUS_RANGE = 512;
    private static final double FINITE_FOCUS_RAIL = .985;
    private static final Identifier PLAYBACK = Identifier.fromNamespaceAndPath("physical_camera", "z8_playback");
    private static final List<String> COMPENSATIONS = labels(19,i -> evLabel((i-9)/3.0));
    private static final List<String> FORMATS = labels(PhotoFormat.values().length,i -> PhotoFormat.values()[i].label);

    private static final FontDescription Z8_FONT = new FontDescription.Resource(Identifier.fromNamespaceAndPath("physical_camera","z8_readout"));
    private static final FontDescription Z8_BOLD_FONT = new FontDescription.Resource(
            Identifier.fromNamespaceAndPath("physical_camera","z8_readout_bold"));

    private enum Page { LIVE, QUICK }

    private static final IEntry[] I_MENU = IEntry.values();

    private enum IEntry {
        PICTURE("PC","--"), WB("WB","--"), QUALITY("QUAL",Parameter.FORMAT), SIZE("SIZE",Parameter.SIZE),
        AF_AREA("AF","--"), FOCUS("",Parameter.FOCUS), TONE("TONE","SDR"), VR("VR","--"),
        BANK("BANK","--"), CUSTOM("CUSTOM","f2"), AIR("AIR","--"), CARD("CARD","--");

        final String mark, fixedValue;
        final Parameter parameter;

        IEntry(String mark, String value) {
            this(mark,value,null);
        }

        IEntry(String mark, Parameter parameter) {
            this(mark,"",parameter);
        }

        IEntry(String mark, String value, Parameter parameter) {
            this.mark = mark;
            this.fixedValue = value;
            this.parameter = parameter;
        }
    }

    enum Parameter {
        MODE, SHUTTER, APERTURE, ISO, FOCUS, DISTANCE, METER, FOCAL, COMPENSATION, GRID, LEVEL, SIZE, FORMAT;

        String label() {
            return I18n.get("screen.physical_camera.viewfinder."+name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    private record Area(double x, double y, double width, double height) {
        boolean contains(double px, double py) {
            return px >= x && px < x+width && py >= y && py < y+height;
        }
    }

    private record View(Area area, int width) {
        double scale() { return area.height / UI_HEIGHT; }
        double x(double mouseX) { return (mouseX-area.x)/scale(); }
        double y(double mouseY) { return (mouseY-area.y)/scale(); }
    }

    private record Readout(Parameter parameter, String label, Area area, boolean enabled) {}
    private record Options(Readout readout, List<String> items, int current) {}
    private record Popup(Options options, int scroll, int x, int y, int width, int rows, Component pinnedLabel) {
        private static final int HEADER = 16;
        private static final int ROW = 13;
        private static final int VISIBLE = 5;

        Area item(int row) {
            return new Area(x+3,itemsY()+row*ROW,width-10,ROW);
        }
        int itemsY() { return y+HEADER+(pinnedLabel == null ? 0 : ROW); }
        Area pinnedItem() { return new Area(x+3,y+HEADER,width-6,ROW); }
        Area bounds() { return new Area(x,y,width,itemsY()-y+rows*ROW+3); }
    }

    private final CameraClient controller;
    private final Z8Settings settings;
    private final Z8FrameBuffer frame = new Z8FrameBuffer();
    private boolean evf;
    private Parameter openList;
    private Page page = Page.LIVE;
    private long iOpened;
    private int quickSelection, choiceIndex;
    private boolean draggingView, draggingZoom, draggingFocus, movedView;
    private double pressX, pressY, focusU = .5, focusV = .5;
    private int scroll, statusTicks;
    private boolean awaitingLight;
    private String status = "";
    private boolean restoreHud;
    private CameraType oldCameraType;
    private boolean playback;
    private DynamicTexture playbackTexture;
    private ToneHistogram photoHistogram;
    private int photoIndex, playbackWidth, playbackHeight, lastCount;
    private boolean rawPlayback;
    private int albumTicket, albumCount;
    private boolean albumLoading, albumError;
    private final InspectionCrop liveCrop = new InspectionCrop(), photoCrop = new InspectionCrop();
    private Z8RearButton pressedRear, flashedRear;
    private long flashUntil;
    private boolean confirmDelete;

    Z8Screen(CameraClient controller, Z8Settings settings, boolean evf) {
        super(Component.translatable(settings.mediumFormat() ? "item.physical_camera.hasselblad_x2d_ii" : "item.physical_camera.nikon_z8"));
        this.controller = controller;
        this.settings = settings;
        this.evf = evf;
        lastCount = controller.photos().size();
    }

    boolean viewing() { return minecraft.options.getCameraType().isFirstPerson(); }
    boolean monitor() { return !evf || lift() < 1; }


    private boolean hasLens() { return CameraClient.heldCamera(minecraft) > 0; }
    double projectionHalfTan(double aspect) { return viewing() && hasLens() ? settings.photoSize.viewportHalfTan(settings.projectionFocal(),aspect) : 0; }
    private Z8Settings.Exposure exposure() {
        frame.prepareMeter();
        boolean attached = hasLens();
        var result = settings.exposure(stop -> frame.meter(settings.photoSize,settings.meter,focusU,focusV,
                !attached,settings.lens,settings.focal,stop),!attached);
        if (frame.hasMeterSample()) settings.rememberExposure(attached,result);
        return result;
    }

    float lift() { return PlayerCameraPose.lift(); }

    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean isInGameUi() { return true; }
    @Override public void extractBackground(GuiGraphicsExtractor g, int x, int y, float tick) {}

    @Override public void added() {
        super.added();
        PlayerCameraPose.aim(true);
        oldCameraType = minecraft.options.getCameraType();
        restoreHud = !CameraPlatform.hudHidden(minecraft);
        if (restoreHud) {
            CameraPlatform.toggleHud(minecraft);
        }
        if (playback) {
            if (controller.usesWorldAlbum()) requestAlbum(photoIndex);
            else loadPhoto();
        }
    }

    @Override public void removed() {
        updateMovement(false);
        pressedRear = flashedRear = null;
        confirmDelete = false;
        PlayerCameraPose.aim(false);
        clearPhoto();
        awaitingLight = false;
        controller.cancelPendingFrame();
        frame.close();
        if (restoreHud && CameraPlatform.hudHidden(minecraft)) {
            CameraPlatform.toggleHud(minecraft);
        }
        minecraft.options.setCameraType(oldCameraType);
        super.removed();
    }

    void worldRendered(RenderTarget target, double halfTan, float farMetres, boolean nativePhoto) {
        if (!viewing()) return;
        if (!nativePhoto && !playback && !controller.busy()) {
            frame.copy(target,halfTan,farMetres,minecraft,hasLens() ? settings.projectionFocal() : 0,settings.photoSize,monitor() ? 768 : 1152);
        }
        controller.recordFrame(minecraft,target,halfTan,farMetres,nativePhoto);
    }

    double zoomFraction() { return settings.lens.fraction(settings.focal); }


    @Override public void tick() {
        updateMovement(allowMovement());
        if (minecraft.level == null || CameraClient.heldCamera(minecraft) < 0) {
            onClose();
            return;
        }
        // From third person, show the player raising the rig before entering the optical view.
        if (!viewing()) {
            if (lift() < 1) return;
            minecraft.options.setCameraType(CameraType.FIRST_PERSON);
        }
        if (settings.mediumFormat() && page != Page.LIVE) showPage(Page.LIVE);
        if (awaitingLight && !playback) {
            frame.prepareMeter();
            if (frame.hasMeterSample() || statusTicks == 0) {
                awaitingLight = false;
                if (frame.hasMeterSample()) shoot();
            }
        }
        if (statusTicks > 0) {
            statusTicks--;
        }
        int count = controller.photos().size();
        if (count > lastCount) {
            feedback(I18n.get("screen.physical_camera.viewfinder.saved"));
            if (playback && !controller.usesWorldAlbum()) {
                photoIndex = count-1;
                loadPhoto();
            }
        }
        lastCount = count;
    }

    private View view() {
        if (evf && !settings.mediumFormat()) {
            double panelWidth = Math.min(width,4.0*height/3);
            double contentHeight = panelWidth*2/3;
            return new View(new Area((width-panelWidth)/2,(height-contentHeight)/2,panelWidth,contentHeight),306);
        }
        if (evf) {
            double scale = Math.min(height/(double)UI_HEIGHT,width/272.0);
            double viewHeight = scale*UI_HEIGHT;
            return new View(new Area(0,(height-viewHeight)/2,width,viewHeight),(int)Math.round(width/scale));
        }
        var camera = CameraPlatform.camera(minecraft);
        float fov = ((Z8CameraFov)camera).physicalCamera$hudFov();
        boolean hdBody = CameraEquipment.isHdBody(CameraClient.heldCameraStack(minecraft));
        var glass = Z8Presentation.project(width,height,fov > 1 ? fov : 70,settings.photoSize.sensor(),hdBody);
        var inset = new Area(glass.x()+1,glass.y()+1,glass.width()-2,glass.height()-2);
        return new View(inset,(int)Math.round(inset.width/(inset.height/UI_HEIGHT)));
    }

    private static Readout at(Parameter parameter, String label, double fraction, int y, int cellWidth,
                              int width, boolean enabled) {
        return new Readout(parameter,label,readoutArea(width,fraction,y,cellWidth),enabled);
    }

    private static Area readoutArea(int width, double fraction, int y, int cellWidth) {
        return new Area((int)Math.round(width*fraction)-cellWidth/2,y,cellWidth,14);
    }

    private Area focalArea(int width) {
        if (!settings.mediumFormat()) return slot(width,103,427,92,42);
        return readoutArea(width,.88,settings.mediumFormat() ? 19 : 34,width/24*5);
    }

    private List<Readout> readouts(int width, Z8Settings.Exposure exposure) {
        int unit = width/24;
        boolean lens = hasLens();
        if (!settings.mediumFormat()) return z8Readouts(width,exposure,lens);
        return List.of(
                at(Parameter.MODE,settings.mode.toString(),.06,1,unit*2,width,true),
                at(Parameter.FOCUS,lens ? settings.usesAutofocus() ? "AF-S" : "MF" : I18n.get("screen.physical_camera.viewfinder.body"),
                        .20,1,unit*3,width,lens && settings.lens.supportsAutofocus()),
                at(Parameter.GRID,settings.grid ? "▦" : "⊞",.08,19,unit*3,width,true),
                at(Parameter.SIZE,settings.photoSize.label,.52,1,unit*8,width,true),
                at(Parameter.LEVEL,settings.horizon ? "⊕" : "⊖",.08,34,unit*3,width,true),
                new Readout(Parameter.FOCAL,lens ? zoomLabel() : "-- mm",focalArea(width),lens && settings.lens.zoomable()),
                at(Parameter.FORMAT,settings.photoFormat.label,.88,1,unit*5,width,true),
                at(Parameter.DISTANCE,lens ? distanceLabel(settings.distance()) : "--",.50,UI_HEIGHT-38,unit*5,width,lens),
                at(Parameter.METER,meterSymbol(),.066,UI_HEIGHT-15,unit*3,width,true),
                at(Parameter.SHUTTER,Z8Settings.shutterLabel(exposure.seconds()),.223,UI_HEIGHT-15,unit*4,width,
                        settings.mode == Z8Settings.Mode.M || settings.mode == Z8Settings.Mode.S),
                at(Parameter.APERTURE,lens ? Z8Settings.apertureLabel(exposure.aperture()) : "F--",.394,UI_HEIGHT-15,unit*4,width,
                        lens && (settings.mode == Z8Settings.Mode.M || settings.mode == Z8Settings.Mode.A)),
                at(Parameter.COMPENSATION,evLabel(settings.compensationThirds/3.0),.56,UI_HEIGHT-15,unit*4,width,
                        settings.mode != Z8Settings.Mode.M || settings.autoIso),
                at(Parameter.ISO,(settings.autoIso ? "A " : "ISO ")+exposure.iso(),.75,UI_HEIGHT-15,unit*5,width,true));
    }

    private static String ui(String key) {
        return I18n.get("screen.physical_camera.z8."+key);
    }

    private static MutableComponent condensed(String value) {
        return Component.literal(value).withStyle(style -> style.withFont(Z8_FONT));
    }

    // These rectangles use the photo monitor's 1024 × 680 reference canvas.
    private static Area slot(int width, double x, double y, double w, double h) {
        return new Area(x*width/1024,y*.3,w*width/1024,h*.3);
    }

    private static Area iButton(int width) { return slot(width,948,556,52,52); }
    private static Area viewButton(int width) { return slot(width,28,60,54,31); }
    private static Area iSet(int width) { return slot(width,870,646,130,28); }
    private static Area iHelp(int width) { return slot(width,28,646,132,28); }

    private static Area iCell(int width, int index) {
        double columnWidth = 1024.0/6;
        return slot(width,index%6*columnWidth,480+index/6*80,columnWidth,80);
    }

    private static String sizeMark(Z8PhotoSize size) {
        return switch (size.sizeIndex()) {
            case 0 -> "S";
            case 1 -> "M";
            default -> "L";
        };
    }

    private static String qualityMark(PhotoFormat format) {
        return format == PhotoFormat.BOTH ? "RAW+" : format.label;
    }

    private static String photoShutter(double seconds) {
        return Z8Settings.shutterLabel(seconds).replace("s","\"");
    }

    private String photoFocus() {
        return !hasLens() ? "" : settings.usesAutofocus() ? "AF-S" : "MF";
    }

    private List<Readout> z8Readouts(int width, Z8Settings.Exposure exp, boolean lens) {
        boolean manual = settings.mode == Z8Settings.Mode.M;
        return List.of(
                new Readout(Parameter.MODE,settings.mode.name(),
                        slot(width,28,0,62,52),true),
                new Readout(Parameter.SHUTTER,photoShutter(exp.seconds()),slot(width,176,596,202,67),
                        manual || settings.mode == Z8Settings.Mode.S),
                new Readout(Parameter.APERTURE,lens ? Z8Settings.apertureLabel(exp.aperture()) : "F--",
                        slot(width,390,596,150,66),lens && (manual || settings.mode == Z8Settings.Mode.A)),
                new Readout(Parameter.ISO,Integer.toString(exp.iso()),slot(width,600,602,146,60),true),
                new Readout(Parameter.COMPENSATION,evLabel(settings.compensationThirds/3.0),
                        slot(width,550,412,374,53),!manual || settings.autoIso),
                new Readout(Parameter.METER,meterLabel(),slot(width,23,592,49,48),true),
                new Readout(Parameter.FOCUS,photoFocus(),slot(width,170,7,105,43),lens && settings.lens.supportsAutofocus()),
                new Readout(Parameter.FOCAL,lens ? zoomLabel().replace(" ","") : "",focalArea(width),
                        lens && settings.lens.zoomable()),
                new Readout(Parameter.DISTANCE,lens ? distanceLabel(settings.distance()).replace(" ","") : "--",
                        slot(width,441,465,155,25),lens),
                new Readout(Parameter.SIZE,sizeMark(settings.photoSize),slot(width,812,2,44,44),true),
                new Readout(Parameter.FORMAT,qualityMark(settings.photoFormat),slot(width,707,5,104,43),true),
                new Readout(Parameter.GRID,onOff(settings.grid),slot(width,0,0,0,0),true),
                new Readout(Parameter.LEVEL,onOff(settings.horizon),slot(width,0,0,0,0),true));
    }

    private static String onOff(boolean enabled) {
        return I18n.get(enabled ? "options.on" : "options.off");
    }

    private String meterLabel() {
        return I18n.get("screen.physical_camera.viewfinder."+settings.meter.name().toLowerCase(Locale.ROOT));
    }

    private static Readout readout(List<Readout> values, Parameter parameter) {
        for (Readout value : values) {
            if (value.parameter == parameter) return value;
        }
        return null;
    }

    private List<Readout> menuReadouts(List<Readout> values, int width) {
        if (page != Page.QUICK || settings.mediumFormat()) return values;
        var entries = I_MENU;
        var result = new java.util.ArrayList<Readout>(3);
        for (int i = 0; i < entries.length; i++) {
            var value = readout(values,entries[i].parameter);
            if (value != null) result.add(new Readout(value.parameter,value.label,iCell(width,i),value.enabled));
        }
        return result;
    }

    private static String iTitle(IEntry entry) {
        return ui("i_"+entry.name().toLowerCase(Locale.ROOT));
    }

    private void openIMenu() {
        if (page == Page.QUICK) {
            showPage(Page.LIVE);
        } else {
            iOpened = System.nanoTime();
            showPage(Page.QUICK);
        }
    }

    private void selectIEntry(List<Readout> values) {
        var entry = I_MENU[quickSelection];
        if (entry == IEntry.CUSTOM) {
            openList = null;
            setDragging(false);
            CameraPlatform.show(minecraft,new CameraSettingsScreen(controller,this,true));
        } else {
            var value = readout(values,entry.parameter);
            if (value == null) feedback(ui("unavailable"));
            else openChoice(value);
        }
    }

    private boolean moveISelection(int key) {
        int row = quickSelection/6, col = quickSelection%6;
        switch (key) {
            case InputConstants.KEY_LEFT -> col = Math.floorMod(col-1,6);
            case InputConstants.KEY_RIGHT -> col = (col+1)%6;
            case InputConstants.KEY_UP, InputConstants.KEY_DOWN -> row = 1-row;
            default -> { return false; }
        }
        quickSelection = 6*row+col;
        return true;
    }

    private boolean moveAfPoint(int key) {
        if (settings.mediumFormat() || page != Page.LIVE || openList != null || playback || !hasLens()) return false;
        switch (key) {
            case InputConstants.KEY_LEFT -> focusU = Math.max(.02,focusU-.025);
            case InputConstants.KEY_RIGHT -> focusU = Math.min(.98,focusU+.025);
            case InputConstants.KEY_UP -> focusV = Math.max(.02,focusV-.025);
            case InputConstants.KEY_DOWN -> focusV = Math.min(.98,focusV+.025);
            default -> { return false; }
        }
        settings.clearFocus();
        return true;
    }

    private void showPage(Page next) {
        if (playback) togglePlayback();
        page = next;
        openList = null;
        draggingView = draggingZoom = draggingFocus = false;
        setDragging(false);
    }

    private void openChoice(Readout value) {
        if (!value.enabled) {
            if (!settings.mediumFormat()) {
                feedback(switch (value.parameter) {
                    case SHUTTER, APERTURE, COMPENSATION -> value.parameter == Parameter.APERTURE && !hasLens()
                            ? ui("attach_lens") : ui("exposure_controls");
                    case FOCAL, FOCUS, DISTANCE -> !hasLens() ? ui("attach_lens")
                            : ui(value.parameter == Parameter.FOCAL ? "prime_lens" : "manual_lens");
                    default -> ui("unavailable");
                });
            }
            return;
        }
        openList = value.parameter;
        if (openList != Parameter.FOCAL) {
            var choices = options(value);
            choiceIndex = choices.current;
            scroll = Math.clamp(choiceIndex-Popup.VISIBLE/2,0,Math.max(0,choices.items.size()-Popup.VISIBLE));
        }
    }

    private void toggleIsoExtension() {
        try {
            controller.setIsoExtension(!controller.preferences().extendedIso);
        } catch (IOException error) {
            feedback(I18n.get("screen.physical_camera.viewfinder.iso_save_failed"));
        }
        scroll = Math.clamp(scroll,0,Math.max(0,settings.isoCount()+1-Popup.VISIBLE));
    }

    private boolean menuKey(int key) {
        if (settings.mediumFormat() || playback || controller.busy()) return false;
        if (openList != null) {
            boolean confirm = key == InputConstants.KEY_RETURN || key == InputConstants.KEY_J;
            int delta = switch (key) {
                case InputConstants.KEY_LEFT, InputConstants.KEY_UP -> -1;
                case InputConstants.KEY_RIGHT, InputConstants.KEY_DOWN -> 1;
                case InputConstants.KEY_PAGEUP -> -Popup.VISIBLE;
                case InputConstants.KEY_PAGEDOWN -> Popup.VISIBLE;
                default -> 0;
            };
            if (!confirm && delta == 0) return false;
            var value = readout(readouts(view().width,exposure()),openList);
            if (value == null || !value.enabled) {
                openList = null;
                return true;
            }
            if (openList == Parameter.FOCAL) {
                if (!confirm) setZoom(settings.lens.stepFocal(settings.focal,Integer.signum(delta)));
            } else {
                var choices = options(value);
                int first = openList == Parameter.ISO ? -1 : 0;
                choiceIndex = Math.clamp(choiceIndex+delta,first,choices.items.size()-1);
                if (confirm && choiceIndex == -1) {
                    toggleIsoExtension();
                    return true;
                }
                scroll = Math.clamp(Math.min(Math.max(scroll,choiceIndex-Popup.VISIBLE+1),choiceIndex),
                        0,Math.max(0,choices.items.size()-Popup.VISIBLE));
                if (confirm) select(openList,choiceIndex);
            }
            if (confirm) openList = null;
            return true;
        }
        if (page != Page.QUICK) return false;
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_J) {
            selectIEntry(readouts(view().width,exposure()));
            return true;
        }
        return moveISelection(key);
    }

    private void menuClick(double x, double y, int width, List<Readout> values) {
        for (int i = 0; i < I_MENU.length; i++) {
            if (iCell(width,i).contains(x,y)) {
                if (quickSelection == i) selectIEntry(values);
                quickSelection = i;
                return;
            }
        }
        if (iSet(width).contains(x,y)) selectIEntry(values);
        else if (iHelp(width).contains(x,y)) feedback(iTitle(I_MENU[quickSelection]));
        else if (slot(width,0,0,1024,434).contains(x,y)) openIMenu();
    }

    private static final int LCD_WHITE = 0xffffffff;
    private static final int LCD_MUTED = 0xffaaaaaa;
    private static final int LCD_YELLOW = 0xffffd400;
    private static final int LCD_RED = 0xffe71f19;
    private static final int LCD_GREEN = 0xff00c853;

    private enum Align { LEFT, CENTER, RIGHT }

    private void lcdText(GuiGraphicsExtractor g, String value, Area anchor, int size, Align alignment, int color,
                         boolean outlined) {
        if (value.isEmpty()) return;
        var text = size >= 36 ? Component.literal(value).withStyle(style -> style.withFont(Z8_BOLD_FONT)) : condensed(value);
        int width = font.width(text);
        float scale = (float)Math.min(.3*size/10,anchor.width > 0 ? anchor.width/Math.max(1,width) : 100);
        float x = (float)anchor.x;
        if (alignment == Align.CENTER) x += ((float)anchor.width-width*scale)/2;
        else if (alignment == Align.RIGHT) x += (float)anchor.width-width*scale;
        float y = (float)(anchor.y+(anchor.height-8*scale)/2);
        g.pose().pushMatrix();
        g.pose().translate(x,y).scale(scale);
        if (outlined) {
            g.text(font,text,-1,0,BLACK,false);
            g.text(font,text,1,0,BLACK,false);
            g.text(font,text,0,-1,BLACK,false);
            g.text(font,text,0,1,BLACK,false);
        }
        g.text(font,text,0,0,color,false);
        g.pose().popMatrix();
    }

    private void lcdButton(GuiGraphicsExtractor g, Area bounds, String label, int size, boolean filled) {
        fill(g,bounds,filled ? 0xffe8e8e8 : 0xcb000000);
        outline(g,bounds,LCD_WHITE);
        lcdText(g,label,bounds,size,Align.CENTER,filled ? 0xff000000 : LCD_WHITE,false);
    }

    private void pointIcon(GuiGraphicsExtractor g, Area box, int color) {
        outline(g,box,color);
        fill(g,new Area(box.x+box.width/2-1,box.y+box.height/2-1,2,2),color);
    }

    private void drawLiveZ8(GuiGraphicsExtractor g, int width, double mx, double my,
                            Z8Settings.Exposure exp, List<Readout> values) {
        boolean lens = hasLens(), af = lens && settings.usesAutofocus();
        int focusColor = settings.confirmed() ? LCD_GREEN : af ? LCD_RED : LCD_WHITE;
        Area image = sceneArea(width);
        if (settings.grid) {
            for (int i = 1; i <= 2; i++) {
                int x = (int)(image.x+i*image.width/3), y = (int)(image.y+i*image.height/3);
                g.fill(x,(int)image.y,x+1,(int)(image.y+image.height),0x4dffffff);
                g.fill((int)image.x,y,(int)(image.x+image.width),y+1,0x4dffffff);
            }
        }
        if (settings.horizon) {
            int x = width/2, center = UI_HEIGHT/2;
            float pitch = CameraPlatform.camera(minecraft).xRot();
            int y = center-Math.clamp(Math.round(pitch),-32,32);
            int color = Math.abs(pitch) < 2 ? LCD_GREEN : LCD_WHITE;
            g.fill(x-38,center,x-25,center+1,0x8affffff);
            g.fill(x+25,center,x+38,center+1,0x8affffff);
            g.fill(x-26,y,x-9,y+1,color);
            g.fill(x+9,y,x+26,y+1,color);
        }
        if (frame.histogram() != null) {
            renderHistogram(g,frame.histogram(),width-86,29,33,LCD_WHITE);
        }
        if (af) drawAfBrackets(g,width,focusColor);
        if (lens) {
            drawLivePoint(g,image,focusColor);
            drawFocusDistance(g,width,focusColor,readout(values,Parameter.DISTANCE).label);
        }
        for (var value : values) {
            if (value.enabled && (value.area.contains(mx,my) && openList == null || openList == value.parameter)
                    && value.parameter != Parameter.COMPENSATION) {
                fill(g,value.area,0x4affffff);
            }
        }
        lcdText(g,settings.mode.name(),readout(values,Parameter.MODE).area,52,Align.LEFT,LCD_WHITE,true);
        lcdButton(g,slot(width,96,13,39,28),"S",28,false);
        lcdText(g,photoFocus(),readout(values,Parameter.FOCUS).area,32,Align.LEFT,LCD_WHITE,true);
        if (af) pointIcon(g,slot(width,286,11,29,24),LCD_WHITE);
        if (!lens) lcdText(g,ui("no_lens"),slot(width,170,60,250,32),25,Align.LEFT,LCD_YELLOW,true);
        if (settings.usesFocusLimit() && lens) {
            var box = slot(width,500,58,66,34);
            outline(g,box,LCD_WHITE);
            lcdText(g,"FOCUS",slot(width,500,59,66,15),14,Align.CENTER,LCD_WHITE,true);
            lcdText(g,"LIMIT",slot(width,500,75,66,15),14,Align.CENTER,LCD_WHITE,true);
        }
        if (lens && settings.lens.converterEngaged(settings.focal)) {
            lcdButton(g,slot(width,28,104,33,26),"TC",17,false);
        }
        lcdText(g,qualityMark(settings.photoFormat),readout(values,Parameter.FORMAT).area,26,Align.RIGHT,LCD_WHITE,true);
        if (settings.photoFormat.png) lcdButton(g,slot(width,815,13,32,25),sizeMark(settings.photoSize),24,false);
        lcdButton(g,slot(width,855,13,39,25),"FX",20,false);
        lcdButton(g,viewButton(width),"VIEW",17,false);
        lcdButton(g,iButton(width),"i",43,false);
        drawSettingsGear(g,width,mx,my,LCD_WHITE);
        if (lens && af && controller.preferences().touchFocus) {
            var touch = slot(width,28,470,58,36);
            fill(g,touch,0xcb000000);
            outline(g,touch,LCD_WHITE);
            pointIcon(g,slot(width,38,479,15,14),LCD_WHITE);
            lcdText(g,"AF",slot(width,55,479,21,18),15,Align.CENTER,LCD_WHITE,false);
        }
        lcdText(g,readout(values,Parameter.FOCAL).label,focalArea(width),17,Align.LEFT,LCD_WHITE,true);
        lcdText(g,readout(values,Parameter.SHUTTER).label,readout(values,Parameter.SHUTTER).area,50,Align.LEFT,LCD_WHITE,true);
        lcdText(g,readout(values,Parameter.APERTURE).label,readout(values,Parameter.APERTURE).area,48,Align.LEFT,LCD_WHITE,true);
        drawIso(g,width,exp.iso(),600,602,146,60,46);
        drawPhotoMeter(g,width,exp.ev());
        drawMeterIcon(g,slot(width,28,603,32,32));
        if (settings.confirmed() && lens && af) pointIcon(g,slot(width,83,608,23,23),LCD_GREEN);
        if (settings.compensationThirds != 0 || openList == Parameter.COMPENSATION
                || readout(values,Parameter.COMPENSATION).area.contains(mx,my)) {
            drawCompensation(g,width,550,418);
        }
    }

    private void drawLivePoint(GuiGraphicsExtractor g, Area image, int color) {
        double u = liveCrop.displayX(focusU), v = liveCrop.displayY(focusV);
        if (u < 0 || u > 1 || v < 0 || v > 1) return;
        double x = image.x+image.width*u, y = image.y+image.height*v;
        pointIcon(g,new Area(x-3,y-3,7,7),color);
    }

    private void drawAfBrackets(GuiGraphicsExtractor g, int width, int color) {
        for (int x : new int[]{70,954}) {
            for (int y : new int[]{150,560}) {
                fill(g,slot(width,x == 70 ? x : x-34,y,34,4),color);
                fill(g,slot(width,x,y == 150 ? y : y-34,4,34),color);
            }
        }
    }

    private void drawFocusDistance(GuiGraphicsExtractor g, int width, int color, String label) {
        var rail = focusRail(width);
        int x = (int)rail.x, y = (int)(rail.y+rail.height/2), end = (int)(rail.x+rail.width);
        g.fill(x,y,end,y+1,LCD_WHITE);
        g.fill(x,y-4,x+1,y+1,LCD_WHITE);
        g.fill(end,y-4,end+1,y+1,LCD_WHITE);
        double near = settings.lens.minFocus(settings.focal), distance = settings.distance();
        double fraction = Double.isInfinite(distance) ? 1 : FINITE_FOCUS_RAIL
                *Math.log(Math.clamp(distance,near,focusRailLimit())/near)/Math.log(focusRailLimit()/near);
        int mark = (int)Math.round(x+(end-x)*fraction);
        g.fill(mark-1,y-4,mark+2,y+1,color);
        lcdText(g,label,slot(width,441,468,155,22),19,Align.CENTER,LCD_WHITE,true);
        lcdText(g,"∞",slot(width,704,491,32,37),25,Align.LEFT,LCD_WHITE,true);
    }

    private void drawMeterIcon(GuiGraphicsExtractor g, Area bounds) {
        outline(g,bounds,LCD_WHITE);
        var inset = new Area(bounds.x+2,bounds.y+2,bounds.width-4,bounds.height-4);
        switch (settings.meter) {
            case MATRIX -> {
                outline(g,inset,LCD_WHITE);
                fill(g,new Area(inset.x+2,inset.y+2,2,2),LCD_WHITE);
            }
            case CENTER -> outline(g,inset,LCD_WHITE);
            case SPOT -> fill(g,new Area(bounds.x+bounds.width/2-1,bounds.y+bounds.height/2-1,2,2),LCD_WHITE);
        }
    }

    private void drawPhotoMeter(GuiGraphicsExtractor g, int width, double ev) {
        int x = (int)slot(width,990,0,0,0).x;
        int y = 72, steps = 18;
        g.fill(x,y,x+1,y+73,LCD_WHITE);
        for (int i = 0; i <= steps; i++) {
            int length = i%3 == 0 ? 4 : 2;
            g.fill(x,y+i*4,x+length,y+i*4+1,LCD_WHITE);
        }
        int mark = (int)Math.round(y+(3-Math.clamp(ev,-3,3))*12);
        g.fill(x-4,mark-1,x,mark+2,LCD_WHITE);
        lcdText(g,"+",slot(width,999,225,20,23),16,Align.LEFT,LCD_WHITE,true);
        lcdText(g,"-",slot(width,999,459,20,22),16,Align.LEFT,LCD_WHITE,true);
    }

    private void drawIso(GuiGraphicsExtractor g, int width, int iso, int x, int y, int w, int h, int size) {
        Area box = slot(width,x,y,w,h);
        fill(g,box,0xe5000000);
        outline(g,box,LCD_WHITE);
        int labelWidth = h > 65 ? 46 : 36;
        lcdText(g,"ISO",slot(width,x+8,y+3,labelWidth,h/2),17,Align.LEFT,LCD_WHITE,false);
        if (settings.autoIso) {
            lcdText(g,"AUTO",slot(width,x+8,y+h/2,labelWidth,h/2-3),15,Align.LEFT,LCD_WHITE,false);
        }
        lcdText(g,Integer.toString(iso),slot(width,x+labelWidth+6,y,w-labelWidth-14,h),size,Align.RIGHT,LCD_WHITE,false);
    }

    private void drawCompensation(GuiGraphicsExtractor g, int width, int x, int y) {
        String label = evLabel(settings.compensationThirds/3.0).replace(" EV","");
        lcdText(g,label,slot(width,x,y,70,32),24,Align.LEFT,LCD_WHITE,true);
        int start = (int)slot(width,x+72,0,0,0).x, line = (int)((y+28)*.3);
        int end = (int)slot(width,x+324,0,0,0).x;
        g.fill(start,line,end+1,line+1,LCD_WHITE);
        for (int i = 0; i <= 18; i++) {
            int tick = start+(end-start)*i/18;
            g.fill(tick,line-(i%3 == 0 ? 4 : 2),tick+1,line,LCD_WHITE);
        }
        int tick = start+(end-start)*(settings.compensationThirds+9)/18;
        g.fill(tick-1,line-6,tick+2,line-3,LCD_WHITE);
        lcdText(g,"-",slot(width,x+54,y+19,17,19),16,Align.CENTER,LCD_WHITE,true);
        lcdText(g,"+",slot(width,x+327,y+19,19,19),16,Align.CENTER,LCD_WHITE,true);
        lcdText(g,"0",slot(width,x+188,y-3,19,19),16,Align.CENTER,LCD_WHITE,true);
    }

    private void drawQuick(GuiGraphicsExtractor g, int width, double mx, double my, List<Readout> values) {
        g.fill(0,0,width,UI_HEIGHT,0x8c000000);
        float time = (float)Math.clamp((System.nanoTime()-iOpened)/120_000_000.0,0,1);
        float slide = 21*(1-time)*(1-time);
        g.pose().pushMatrix();
        g.pose().translate(0,slide);
        var entries = I_MENU;
        fill(g,slot(width,0,434,1024,46),0xa8000000);
        var selected = entries[quickSelection];
        lcdText(g,iTitle(selected),slot(width,28,434,968,46),27,Align.CENTER,LCD_WHITE,true);
        for (int i = 0; i < entries.length; i++) {
            IEntry entry = entries[i];
            Area cell = iCell(width,i);
            var value = readout(values,entry.parameter);
            boolean enabled = entry == IEntry.CUSTOM || value != null && value.enabled;
            boolean active = quickSelection == i;
            fill(g,cell,active ? LCD_YELLOW : 0xf0151515);
            if (!active && cell.contains(mx,my) && openList == null) outline(g,cell,0xff666666);
            int color = active ? enabled ? 0xff000000 : 0xff494000 : enabled ? LCD_WHITE : 0xff888888;
            if (!entry.mark.isEmpty()) {
                lcdText(g,entry.mark,new Area(cell.x,cell.y+4,cell.width,7),17,Align.CENTER,color,false);
            }
            String shown = value == null ? entry.fixedValue : value.label;
            var valueArea = entry.mark.isEmpty() ? cell : new Area(cell.x,cell.y+11,cell.width,11);
            lcdText(g,shown,valueArea,26,Align.CENTER,color,false);
        }
        fill(g,slot(width,0,640,1024,40),0xe0202020);
        lcdText(g,ui("help"),iHelp(width),19,Align.LEFT,LCD_MUTED,false);
        lcdText(g,ui("set"),iSet(width),19,Align.CENTER,LCD_WHITE,true);
        g.pose().popMatrix();
    }

    private Options options(Readout readout) {
        return switch (readout.parameter) {
            case MODE -> new Options(readout,List.of(I18n.get("screen.physical_camera.viewfinder.program"),I18n.get("screen.physical_camera.viewfinder.shutter_priority"),I18n.get("screen.physical_camera.viewfinder.aperture_priority"),I18n.get("screen.physical_camera.viewfinder.manual")),settings.mode.ordinal());
            case SHUTTER -> {
                var steps = settings.shutterSteps();
                yield new Options(readout,labels(steps.length,i -> settings.mediumFormat() ? Z8Settings.shutterLabel(steps[i]) : photoShutter(steps[i])),settings.shutter);
            }
            case APERTURE -> {
                int first = settings.firstAperture();
                var apertures = labels(settings.lastAperture()-first+1,
                        i -> Z8Settings.apertureLabel(settings.lens.apertures()[first+i]));
                yield new Options(readout,apertures,settings.apertureIndex()-first);
            }
            case ISO -> new Options(readout,labels(settings.isoCount()+1,
                    i -> i == 0 ? I18n.get("screen.physical_camera.viewfinder.auto_iso") : "ISO "+settings.isoSteps()[i-1]),settings.autoIso ? 0 : settings.sensitivity+1);
            case FOCUS -> settings.lens.focusLimitMeters() > 0
                    ? new Options(readout,List.of(I18n.get("screen.physical_camera.viewfinder.af_full"),"AF-S  ∞–"+settings.lens.focusLimitMeters()+" m",I18n.get("screen.physical_camera.viewfinder.mf")),
                            settings.usesAutofocus() ? settings.usesFocusLimit() ? 1 : 0 : 2)
                    : new Options(readout,List.of(I18n.get("screen.physical_camera.viewfinder.af_single"),I18n.get("screen.physical_camera.viewfinder.mf")),
                            settings.autofocus ? 0 : 1);
            case DISTANCE -> {
                int first = settings.firstDistance();
                var distances = labels(Z8Settings.DISTANCES.length-first,
                        i -> distanceLabel(Math.max(settings.lens.minFocus(settings.focal),Z8Settings.DISTANCES[first+i])));
                int nearest = first;
                double distance = settings.distance();
                if (Double.isInfinite(distance)) nearest = Z8Settings.DISTANCES.length-1;
                else for (int i = first+1; i < Z8Settings.DISTANCES.length-1; i++) {
                    if (distance >= Math.sqrt(Z8Settings.DISTANCES[i-1]*Z8Settings.DISTANCES[i])) nearest = i;
                }
                yield new Options(readout,distances,nearest-first);
            }
            case METER -> new Options(readout,List.of(I18n.get("screen.physical_camera.viewfinder.matrix"),I18n.get("screen.physical_camera.viewfinder.center"),I18n.get("screen.physical_camera.viewfinder.spot")),settings.meter.ordinal());
            case FOCAL -> throw new IllegalStateException("Zoom uses a continuous control");
            case COMPENSATION -> new Options(readout,COMPENSATIONS,settings.compensationThirds+9);
            case GRID -> new Options(readout,List.of(I18n.get("options.off"),I18n.get("options.on")),settings.grid ? 1 : 0);
            case LEVEL -> new Options(readout,List.of(I18n.get("options.off"),I18n.get("options.on")),settings.horizon ? 1 : 0);
            case SIZE -> {
                var sizes = Z8PhotoSize.forSensor(settings.photoSize.sensor());
                yield new Options(readout,labels(sizes.length,i -> sizes[i].label),settings.photoSize.sizeIndex());
            }
            case FORMAT -> new Options(readout,settings.mediumFormat() ? FORMATS
                    : labels(PhotoFormat.values().length,i -> qualityMark(PhotoFormat.values()[i])),
                    settings.photoFormat.ordinal());
        };
    }

    private Popup popup(List<Readout> readouts, int width) {
        for (Readout readout : readouts) {
            if (readout.parameter != openList || !readout.enabled) {
                continue;
            }
            Options choices = options(readout);
            Component pinned = readout.parameter == Parameter.ISO && !settings.mediumFormat()
                    ? Component.translatable(controller.preferences().extendedIso
                    ? "screen.physical_camera.iso_extension.on" : "screen.physical_camera.iso_extension.off") : null;
            int rows = Math.min(Popup.VISIBLE,choices.items.size());
            int labelWidth = choices.items.stream().mapToInt(font::width).max().orElse(0);
            labelWidth = Math.max(labelWidth,font.width(readout.parameter.label()));
            int w = Math.min(width-4,Math.max(81,Math.max(labelWidth,pinned == null ? 0 : font.width(pinned))+22));
            int h = Popup.HEADER+(rows+(pinned == null ? 0 : 1))*Popup.ROW+3;
            int x = Math.clamp((int)(readout.area.x+readout.area.width/2)-w/2,2,width-w-2);
            int y = Math.clamp((int)(readout.area.y+readout.area.height+2),2,UI_HEIGHT-h-2);
            if (readout.area.y > UI_HEIGHT/2) {
                y = Math.max(2,(int)readout.area.y-h-2);
            }
            int offset = Math.clamp(scroll,0,choices.items.size()-rows);
            return new Popup(choices,offset,x,y,w,rows,pinned);
        }
        return null;
    }

    private void select(Parameter parameter, int index) {
        switch (parameter) {
            case MODE -> settings.mode = Z8Settings.Mode.values()[index];
            case SHUTTER -> settings.shutter = index;
            case APERTURE -> settings.aperture = index+settings.firstAperture();
            case ISO -> {
                settings.autoIso = index == 0;
                if (index > 0) settings.sensitivity = index-1;
            }
            case FOCUS -> {
                double distance = settings.distance();
                boolean hasLimit = settings.lens.focusLimitMeters() > 0;
                settings.autofocus = index == 0 || hasLimit && index == 1;
                if (hasLimit) settings.focusLimit = index == 1;
                settings.clearFocus();
                if (settings.usesAutofocus()) settings.clearTouchDistance();
                else settings.manualFocus(distance);
            }
            case DISTANCE -> {
                settings.manualDistance = index+settings.firstDistance();
                settings.manualFocus(Z8Settings.DISTANCES[settings.manualDistance]);
            }
            case METER -> settings.meter = Z8Settings.Meter.values()[index];
            case FOCAL -> throw new IllegalStateException("Zoom uses a continuous control");
            case COMPENSATION -> settings.compensationThirds = index-9;
            case GRID -> settings.grid = index == 1;
            case LEVEL -> settings.horizon = index == 1;
            case SIZE -> settings.photoSize = Z8PhotoSize.forSensor(settings.photoSize.sensor())[index];
            case FORMAT -> settings.photoFormat = PhotoFormat.values()[index];
        }
    }

    private void focus() {
        var camera = CameraPlatform.camera(minecraft);
        if (!hasLens() || !settings.lens.supportsAutofocus() || playback
                || minecraft.level == null || !camera.isInitialized()) {
            return;
        }
        var origin = camera.position();
        var viewport = CameraPlatform.target(minecraft);
        var ray = frame.focusRay(camera,focusU,focusV,settings.photoSize,
                viewport.width/(double)viewport.height);
        int focusRange = Math.clamp(16*minecraft.options.getEffectiveRenderDistance(),128,MAX_FOCUS_RANGE);
        var target = origin.add(ray.scale(focusRange));
        var forward = camera.forwardVector();
        double axial = ray.x*forward.x()+ray.y*forward.y()+ray.z*forward.z();
        var start = settings.usesFocusLimit() ? origin.add(ray.scale(settings.autofocusNear()/Math.max(.1,axial))) : origin;
        var hit = minecraft.level.clip(new ClipContext(start,target,ClipContext.Block.OUTLINE,
                ClipContext.Fluid.ANY,CollisionContext.empty()));
        HitResult closest = hit;
        if (camera.entity() != null) {
            double range = hit.getType() == HitResult.Type.MISS ? start.distanceToSqr(target) : hit.getLocation().distanceToSqr(start);
            var entity = ProjectileUtil.getEntityHitResult(camera.entity(),start,target,new AABB(start,target).inflate(1),
                    e -> e.isPickable() && !e.isSpectator(),range);
            if (entity != null) closest = entity;
        }
        if (closest.getType() == HitResult.Type.MISS) {
            double visible = frame.displayedFocusDistance(focusU,focusV,settings.photoSize,settings.lens,settings.focal);
            settings.touchFocus(visible >= settings.autofocusNear() && visible <= focusRange ? visible : Double.POSITIVE_INFINITY);
        } else {
            var delta = closest.getLocation().subtract(origin);
            settings.touchFocus(delta.x*forward.x()+delta.y*forward.y()+delta.z*forward.z());
        }
    }

    private void shoot() {
        if (!viewing() || lift() < 1) return;
        if (playback) {
            togglePlayback();
            return;
        }
        if (controller.busy()) {
            return;
        }
        var captureExposure = exposure();
        if (settings.autoIso && !frame.hasMeterSample()) {
            awaitingLight = true;
            feedback(I18n.get("screen.physical_camera.viewfinder.metering"));
            return;
        }
        awaitingLight = false;
        showPage(Page.LIVE);
        if (settings.usesAutofocus() && !settings.confirmed()) {
            focus();
        }
        if (controller.shootZ8(minecraft,settings,captureExposure)) {
            PlayerCameraPose.shutter();
            frame.close();
        } else {
            feedback(I18n.get("screen.physical_camera.viewfinder.unavailable"));
        }
    }

    private void feedback(String text) { status = text; statusTicks = 65; }

    private boolean allowMovement() {
        return minecraft.isWindowActive() && !playback && page == Page.LIVE && openList == null;
    }

    private net.minecraft.client.KeyMapping[] moveKeys;
    private net.minecraft.client.KeyMapping[] movementKeys() {
        if (moveKeys == null) {
            var options = minecraft.options;
            moveKeys = new net.minecraft.client.KeyMapping[]{options.keyUp,options.keyDown,options.keyLeft,options.keyRight};
        }
        return moveKeys;
    }

    private void updateMovement(boolean enabled) {
        for (var binding : movementKeys()) {
            if (enabled) CameraPlatform.syncMovement(minecraft,binding);
            else binding.setDown(false);
        }
    }

    @Override public boolean keyReleased(KeyEvent event) {
        for (var binding : movementKeys()) {
            if (binding.matches(event)) binding.setDown(false);
        }
        return super.keyReleased(event);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (allowMovement()) {
            for (var binding : movementKeys()) {
                if (binding.matches(event)) { binding.setDown(true); return true; }
            }
        }
        if (!settings.mediumFormat() && controller.busy() && event.key() != InputConstants.KEY_ESCAPE) return true;
        if (menuKey(event.key())) return true;
        if (hasRearControls() && (playback || liveCrop.enlarged()) && !event.hasShiftDown()) {
            var direction = switch (event.key()) {
                case InputConstants.KEY_LEFT -> Z8RearButton.LEFT;
                case InputConstants.KEY_RIGHT -> Z8RearButton.RIGHT;
                case InputConstants.KEY_UP -> Z8RearButton.UP;
                case InputConstants.KEY_DOWN -> Z8RearButton.DOWN;
                default -> null;
            };
            if (direction != null) {
                if (available(direction)) pressRear(direction);
                return true;
            }
        }
        if (event.hasShiftDown() && !controller.busy() && moveAfPoint(event.key())) return true;
        if (event.key() != InputConstants.KEY_ESCAPE) {
            for (var action : CameraKeys.Action.values()) {
                if (controller.keys().get(action).matches(event) && useShortcut(action)) return true;
            }
        }
        switch (event.key()) {
            case InputConstants.KEY_ESCAPE -> {
                if (openList != null) {
                    openList = null;
                } else if (playback) {
                    togglePlayback();
                } else if (page == Page.QUICK) {
                    openIMenu();
                } else {
                    onClose();
                }
            }
            case InputConstants.KEY_LEFT -> { if (playback) browse(-1); }
            case InputConstants.KEY_RIGHT -> { if (playback) browse(1); }
            default -> { return super.keyPressed(event); }
        }
        return true;
    }

    private boolean useShortcut(CameraKeys.Action action) {
        if (playback && hasRearControls() && (action == CameraKeys.Action.ZOOM_IN || action == CameraKeys.Action.ZOOM_OUT)) {
            var button = action == CameraKeys.Action.ZOOM_IN ? Z8RearButton.PLUS : Z8RearButton.MINUS;
            if (available(button)) pressRear(button);
            return true;
        }
        switch (action) {
            case RAISE -> onClose();
            case VIEW -> switchView(!evf);
            case RELEASE -> shoot();
            case FOCUS -> {
                if (!playback && !settings.mediumFormat() && (page != Page.LIVE || openList != null)) showPage(Page.LIVE);
                focus();
            }
            case Z8_QUICK -> {
                if (settings.mediumFormat() || playback) return false;
                openIMenu();
            }
            case PLAYBACK -> togglePlayback();
            case SETTINGS -> openSettings();
            case ASSEMBLY -> controller.openAssembly(minecraft);
            default -> {
                if (playback || page != Page.LIVE || !settings.mediumFormat() && openList != null) return false;
                switch (action) {
                    case SHUTTER_FASTER -> step(Parameter.SHUTTER,-1);
                    case SHUTTER_SLOWER -> step(Parameter.SHUTTER,1);
                    case ISO_UP -> stepIso(1);
                    case ISO_DOWN -> stepIso(-1);
                    case F_UP -> step(Parameter.APERTURE,1);
                    case F_DOWN -> step(Parameter.APERTURE,-1);
                    case ZOOM_IN -> setZoom(settings.lens.stepFocal(settings.focal,1));
                    case ZOOM_OUT -> setZoom(settings.lens.stepFocal(settings.focal,-1));
                    case FOCUS_NEAR -> step(Parameter.DISTANCE,-1);
                    case FOCUS_FAR -> step(Parameter.DISTANCE,1);
                    case EV_UP -> step(Parameter.COMPENSATION,1);
                    case EV_DOWN -> step(Parameter.COMPENSATION,-1);
                    case EXPOSURE_MODE -> change(Parameter.MODE,1,true);
                    case FOCUS_MODE -> change(Parameter.FOCUS,1,true);
                    case METER_MODE -> change(Parameter.METER,1,true);
                    case PHOTO_SIZE -> change(Parameter.SIZE,1,true);
                    case GRID -> change(Parameter.GRID,1,true);
                    case LEVEL -> change(Parameter.LEVEL,1,true);
                    default -> { return false; }
                }
            }
        }
        return true;
    }

    private void step(Parameter parameter, int step) {
        change(parameter,step,false);
    }

    private void stepIso(int step) {
        select(Parameter.ISO,1+Math.clamp(settings.sensitivity+step,0,settings.isoCount()-1));
    }

    private void change(Parameter parameter, int step, boolean wrap) {
        for (var readout : readouts(view().width,exposure())) {
            if (readout.parameter != parameter || !readout.enabled) continue;
            var options = options(readout);
            stepChoice(options,step,wrap);
            return;
        }
    }

    private void stepChoice(Options options, int step, boolean wrap) {
        int target = options.current+step;
        select(options.readout.parameter,wrap ? Math.floorMod(target,options.items.size())
                : Math.clamp(target,0,options.items.size()-1));
    }

    private void switchView(boolean toEvf) {
        liveCrop.reset();
        evf = toEvf;
        showPage(Page.LIVE);
    }

    private void openSettings() {
        openList = null;
        draggingView = draggingZoom = draggingFocus = false;
        setDragging(false);
        CameraPlatform.show(minecraft,new CameraSettingsScreen(controller,this));
    }

    private boolean hasRearControls() {
        return !evf && viewing() && lift() >= 1 && CameraEquipment.isHdBody(CameraClient.heldCameraStack(minecraft));
    }

    private boolean available(Z8RearButton button) {
        return switch (button) {
            case DELETE -> playback && playbackTexture != null && !albumLoading && controller.canDeleteAlbumPhoto();
            case AF_ON -> !playback && hasLens() && settings.lens.supportsAutofocus();
            case PLUS, MINUS -> playback ? playbackTexture != null && !albumLoading : page == Page.LIVE && openList == null;
            case OK -> !playback && (page == Page.QUICK || openList != null);
            case LEFT, RIGHT, UP, DOWN -> playback ? playbackCount() > 0 && !albumLoading
                    : page == Page.QUICK || openList != null || liveCrop.enlarged() || hasLens();
            default -> true;
        };
    }

    private Z8RearButton rearAt(View view, double mx, double my) {
        if (!hasRearControls() || controller.busy()) return null;
        var a = view.area;
        double x = Z8RearButton.LCD_X+(mx-a.x)*Z8RearButton.LCD_W/a.width;
        double y = Z8RearButton.LCD_Y+(my-a.y)*Z8RearButton.LCD_H/a.height;
        for (var button : Z8RearButton.BUTTONS) {
            if (button.contains(x,y) && available(button)) return button;
        }
        return null;
    }

    private void pressRear(Z8RearButton button) {
        if (button != Z8RearButton.DELETE) confirmDelete = false;
        var crop = playback ? photoCrop : liveCrop;
        switch (button) {
            case DELETE -> {
                if (confirmDelete) {
                    confirmDelete = false;
                    albumLoading = true;
                    albumTicket = controller.deleteAlbumPhoto(albumTicket);
                } else confirmDelete = true;
            }
            case AF_ON -> { showPage(Page.LIVE); focus(); }
            case QUICK -> openIMenu();
            case SETTINGS -> openSettings();
            case ALBUM -> togglePlayback();
            case PLUS, MINUS -> crop.zoom(button == Z8RearButton.PLUS ? 1 : -1,
                    playback ? .5 : focusU,playback ? .5 : focusV);
            case OK -> menuKey(InputConstants.KEY_RETURN);
            case LEFT, RIGHT, UP, DOWN -> {
                int key = switch (button) {
                    case LEFT -> InputConstants.KEY_LEFT;
                    case RIGHT -> InputConstants.KEY_RIGHT;
                    case UP -> InputConstants.KEY_UP;
                    default -> InputConstants.KEY_DOWN;
                };
                if (menuKey(key)) return;
                if (crop.enlarged()) crop.pan(button.dx,button.dy);
                else if (playback) browse(button.dx+button.dy);
                else moveAfPoint(key);
            }
        }
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!settings.mediumFormat() && controller.busy()) return true;
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            if (openList != null && !settings.mediumFormat()) openList = null;
            else if (page == Page.QUICK) openIMenu();
            else if (playback) togglePlayback();
            else if (evf) onClose();
            else switchView(true);
            return true;
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            for (var action : CameraKeys.Action.values()) {
                if (controller.keys().get(action).matchesMouse(event) && useShortcut(action)) return true;
            }
        }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || lift() < 1) {
            return false;
        }
        View view = view();
        double x = view.x(event.x()), y = view.y(event.y());
        pressedRear = rearAt(view,event.x(),event.y());
        if (pressedRear != null) return true;
        confirmDelete = false;
        if (playback) {
            return playbackClick(x,y,view.width);
        }
        List<Readout> readouts = menuReadouts(readouts(view.width,exposure()),view.width);
        if (openList == Parameter.FOCAL) {
            Area rail = zoomRail(view.width);
            if (zoomHitArea(rail).contains(x,y)) {
                moveZoom(x,rail);
                draggingZoom = true;
                setDragging(true);
            } else {
                openList = null;
            }
            return true;
        }
        if (openList != null) {
            Popup popup = popup(readouts,view.width);
            if (popup != null) {
                if (popup.pinnedLabel != null && popup.pinnedItem().contains(x,y)) {
                    toggleIsoExtension();
                    return true;
                }
                for (int i = 0; i < popup.rows; i++) {
                    if (popup.item(i).contains(x,y)) {
                        select(openList,popup.scroll+i);
                        break;
                    }
                }
            }
            openList = null;
            return true;
        }
        if (page != Page.LIVE) {
            menuClick(x,y,view.width,readouts(view.width,exposure()));
            return true;
        }
        if (gear(view.width).contains(x,y)) {
            openSettings();
            return true;
        }
        if (!settings.mediumFormat()) {
            if (iButton(view.width).contains(x,y)) { openIMenu(); return true; }
            if (viewButton(view.width).contains(x,y)) { switchView(!evf); return true; }
        }
        if (hasLens() && focusRail(view.width).contains(x,y)) {
            moveFocus(x,view.width);
            draggingFocus = true;
            setDragging(true);
            return true;
        }
        for (Readout readout : readouts) {
            if (!(readout.parameter == Parameter.SIZE && !settings.mediumFormat() && !settings.photoFormat.png)
                    && readout.area.contains(x,y)) {
                openChoice(readout);
                return true;
            }
        }
        if (sceneArea(view.width).contains(x,y) && y >= 16 && y < UI_HEIGHT-16) {
            pressX = event.x();
            pressY = event.y();
            movedView = false;
            draggingView = true;
            setDragging(true);
            return true;
        }
        return false;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (playback || controller.busy() || dy == 0) return false;
        View view = view();
        double localX = view.x(x), localY = view.y(y);
        if (!settings.mediumFormat() && openList == null) {
            for (var value : menuReadouts(readouts(view.width,exposure()),view.width)) {
                if (!value.area.contains(localX,localY)) continue;
                if (value.enabled) {
                    int direction = dy > 0 ? 1 : -1;
                    if (value.parameter == Parameter.FOCAL) setZoom(settings.lens.stepFocal(settings.focal,direction));
                    else stepChoice(options(value),direction,false);
                }
                return true;
            }
        }
        if (hasLens() && settings.lens.zoomable()
                && (settings.mediumFormat() && openList == null && focalArea(view.width).contains(localX,localY)
                        || openList == Parameter.FOCAL && zoomHitArea(zoomRail(view.width)).contains(localX,localY))) {
            setZoom(settings.lens.stepFocal(settings.focal,dy > 0 ? 1 : -1));
            return true;
        }
        if (openList == null || openList == Parameter.FOCAL) return false;
        Popup popup = popup(menuReadouts(readouts(view.width,exposure()),view.width),view.width);
        if (popup == null || !popup.bounds().contains(localX,localY)) {
            return false;
        }
        int step = (int)Math.copySign(Math.max(1,Math.round(Math.abs(dy))),dy);
        scroll = Math.clamp(scroll-step,0,popup.options.items.size()-popup.rows);
        return true;
    }

    @Override public boolean mouseReleased(MouseButtonEvent event) {
        if (pressedRear != null && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            var pressed = pressedRear;
            pressedRear = null;
            if (pressed == rearAt(view(),event.x(),event.y())) {
                flashedRear = pressed;
                flashUntil = System.nanoTime()+150_000_000;
                pressRear(pressed);
            }
            return true;
        }
        if (draggingFocus && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            draggingFocus = false;
            setDragging(false);
            return true;
        }
        if (draggingZoom && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            draggingZoom = false;
            setDragging(false);
            return true;
        }
        if (draggingView && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            draggingView = false;
            setDragging(false);
            var view = view();
            var scene = sceneArea(view.width);
            double x = view.x(event.x()), y = view.y(event.y());
            if (!movedView && Math.hypot(event.x()-pressX,event.y()-pressY) < 3
                    && settings.lens.supportsAutofocus()
                    && hasLens() && controller.preferences().touchFocus && scene.contains(x,y)) {
                focusU = liveCrop.sourceX((x-scene.x)/scene.width);
                focusV = liveCrop.sourceY((y-scene.y)/scene.height);
                focus();
            }
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (draggingFocus && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            View view = view();
            moveFocus(view.x(event.x()),view.width);
            return true;
        }
        if (draggingZoom && openList == Parameter.FOCAL && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            View view = view();
            moveZoom(view.x(event.x()),zoomRail(view.width));
            return true;
        }
        if (draggingView && event.button() == InputConstants.MOUSE_BUTTON_LEFT && minecraft.player != null) {
            if (movedView || Math.hypot(event.x()-pressX,event.y()-pressY) >= 3) {
                movedView = true;
                minecraft.player.turn(dx*1.7,dy*1.7);
                settings.clearFocus();
            }
            return true;
        }
        return super.mouseDragged(event,dx,dy);
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float dt) {
        if (!viewing() || lift() < 1) return;
        if (evf && !settings.mediumFormat()) {
            g.fill(0,0,width,height,0xff000000);
            g.nextStratum();
        }
        View view = view();
        double x = view.x(mx), y = view.y(my);
        if (!settings.mediumFormat()) g.enableScissor((int)Math.floor(view.area.x),(int)Math.floor(view.area.y),
                (int)Math.ceil(view.area.x+view.area.width),(int)Math.ceil(view.area.y+view.area.height));
        g.pose().pushMatrix();
        float scale = (float)view.scale();
        g.pose().translate((float)view.area.x,(float)view.area.y).scale(scale);
        if (controller.busy()) {
            g.fill(0,0,view.width,UI_HEIGHT,0xff000000);
            g.centeredText(font,controller.progress(),view.width/2,UI_HEIGHT/2-4,WHITE);
        } else if (playback) {
            renderPlayback(g,view.width,x,y);
        } else {
            var exposure = exposure();
            List<Readout> values = readouts(view.width,exposure);
            drawScene(g,view.width,exposure);
            g.nextStratum();
            renderLive(g,view.width,x,y,exposure,values);
            if (page == Page.QUICK && !settings.mediumFormat()) {
                g.nextStratum();
                drawQuick(g,view.width,x,y,values);
            }
            values = menuReadouts(values,view.width);
            if (openList == Parameter.FOCAL) {
                g.nextStratum();
                renderZoom(g,view.width);
            } else {
                var popup = popup(values,view.width);
                if (popup != null) {
                    g.nextStratum();
                    renderPopup(g,popup,x,y);
                }
            }
            if (statusTicks > 0) {
                g.nextStratum();
                int statusY = page == Page.LIVE ? 31 : 120;
                if (settings.mediumFormat()) g.centeredText(font,status,view.width/2,29,WHITE);
                else lcdText(g,status,new Area(6,statusY,view.width-12,13),22,Align.CENTER,LCD_YELLOW,true);
            }
        }
        g.pose().popMatrix();
        if (!settings.mediumFormat()) g.disableScissor();
        if (hasRearControls() && !controller.busy()) {
            var hovered = rearAt(view,mx,my);
            boolean flash = flashedRear != null && System.nanoTime() < flashUntil;
            var button = flash ? flashedRear : hovered;
            if (button != null) {
                g.nextStratum();
                var a = view.area;
                button.highlight(g,a.x,a.y,a.width,a.height,
                        flash || button == pressedRear ? 0xbe70ff80 : 0x802cdf55);
            }
        }
    }

    private String zoomLabel() { return settings.lens.snapFocal(settings.focal)+" mm"; }

    private Area zoomRail(int width) {
        if (!settings.mediumFormat()) return slot(width,102,410,218,6);
        var focal = focalArea(width);
        int length = Math.min(56,width/6);
        return new Area(focal.x-length-6,focal.y+6,length,2);
    }

    private static Area zoomHitArea(Area rail) { return new Area(rail.x-4,rail.y-5,rail.width+8,12); }


    private Area focusRail(int width) {
        if (!settings.mediumFormat()) return slot(width,360,497,320,30);
        return new Area(width/2-width/7,UI_HEIGHT-27,2*(width/7),9);
    }

    private void moveFocus(double x, int width) {
        var rail = focusRail(width);
        double fraction = Math.clamp((x-rail.x)/rail.width,0,1);
        double near = settings.lens.minFocus(settings.focal);
        settings.manualFocus(fraction > FINITE_FOCUS_RAIL ? Double.POSITIVE_INFINITY
                : near*Math.pow(focusRailLimit()/near,fraction/FINITE_FOCUS_RAIL));
    }

    private int focusRailLimit() { return settings.lens.hasBuiltInConverter() ? MAX_FOCUS_RANGE : 128; }

    private void moveZoom(double x, Area rail) {
        setZoom(settings.lens.focal((x-rail.x)/rail.width));
    }

    private void setZoom(double focal) {
        if (!hasLens() || !settings.lens.zoomable()) return;
        settings.changeFocal(focal);
    }

    private void renderZoom(GuiGraphicsExtractor g, int width) {
        Area rail = zoomRail(width);
        if (!settings.mediumFormat()) {
            fill(g,new Area(rail.x-5,rail.y-17,rail.width+10,27),0xf317202a);
            center(g,zoomLabel(),new Area(rail.x,rail.y-15,rail.width,11),WHITE);
        }
        fill(g,new Area(rail.x-3,rail.y-3,rail.width+6,8),0xb0101215);
        fill(g,rail,0xffa3aba1);
        if (settings.lens.hasBuiltInConverter()) {
            for (double x : new double[]{rail.x,rail.x+rail.width}) {
                fill(g,new Area(x,rail.y-1,1,4),WHITE);
            }
        }
        int position = (int)Math.round(rail.x+zoomFraction()*rail.width);
        fill(g,new Area(position-1,rail.y-2,3,6),GREEN);
    }

    private void drawScene(GuiGraphicsExtractor g, int width, Z8Settings.Exposure exposure) {
        var area = sceneArea(width);
        g.fill(0,0,width,UI_HEIGHT,BLACK);
        frame.draw(g,(int)area.x,(int)area.y,(int)area.width,(int)area.height,
                settings.photoSize,exposure,!hasLens(),settings.lens,settings.focal,settings.distance(),
                controller.preferences().previewWorkers(),controller.preferences().starlightView,liveCrop);
        if (liveCrop.enlarged() && page == Page.LIVE)
            g.text(font,liveCrop.magnification()+"×",(int)area.x+6,40,WHITE);
    }

    private Area sceneArea(int width) {
        if (settings.mediumFormat()) {
            int units = Math.min(width/4,(UI_HEIGHT-32)/3);
            return new Area((width-units*4)/2,(UI_HEIGHT-units*3)/2,units*4,units*3);
        }
        int units = Math.min(width/3,UI_HEIGHT/2);
        int sceneWidth = units*3, sceneHeight = units*2;
        return new Area((width-sceneWidth)/2,(UI_HEIGHT-sceneHeight)/2,sceneWidth,sceneHeight);
    }

    private void renderLive(GuiGraphicsExtractor g, int w, double mx, double my, Z8Settings.Exposure exp,
                            List<Readout> readouts) {
        if (!settings.mediumFormat()) {
            drawLiveZ8(g,w,mx,my,exp,readouts);
            return;
        }
        g.fill(0,0,w,16,BAR);
        g.fill(0,UI_HEIGHT-16,w,UI_HEIGHT,BAR);
        if (settings.mediumFormat()) {
            g.fill(0,15,w,16,0xff9e571d);
            indicator(g,"4:3",w,.72,4,WHITE);

        }

        int cx = w/2, cy = UI_HEIGHT/2;
        if (settings.grid) {
            var area = settings.mediumFormat() ? sceneArea(w) : new Area(0,16,w,UI_HEIGHT-32);
            for (int i = 1; i <= 2; i++) {
                int gx = (int)(area.x+i*area.width/3), gy = settings.mediumFormat()
                        ? (int)(area.y+i*area.height/3) : i*UI_HEIGHT/3;
                g.fill(gx,(int)area.y,gx+1,(int)(area.y+area.height),0x88ffffff);
                g.fill((int)area.x,gy,(int)(area.x+area.width),gy+1,0x88ffffff);
            }
        }
        if (settings.horizon) {
            float pitch = CameraPlatform.camera(minecraft).xRot();
            int y = cy-Math.clamp((int)(pitch*.7),-44,44);
            int color = Math.abs(pitch)<2 ? GREEN : WHITE;
            g.fill(cx-36,y,cx-12,y+1,color);
            g.fill(cx+12,y,cx+36,y+1,color);
        }
        drawMeter(g,exp.ev(),w-9,cy);
        if (frame.histogram() != null) {
            var scene = sceneArea(w);
            int right = (int)(scene.x+scene.width);
            renderHistogram(g,frame.histogram(),right-76,UI_HEIGHT-58,32,WHITE);
        }
        if (hasLens()) {
            int focus = settings.confirmed() ? GREEN : RED;
            var area = sceneArea(w);
            int fx = (int)Math.round(area.x+focusU*area.width);
            int fy = (int)Math.round(area.y+focusV*area.height);
            g.outline(fx-6,fy-6,12,12,focus);
            int half = w/7;
            int y = UI_HEIGHT-23;
            g.fill(cx-half,y,cx+half,y+1,WHITE);
            g.fill(cx-half,y-3,cx-half+1,y+2,WHITE);
            g.fill(cx+half-1,y-3,cx+half,y+2,WHITE);
            double near = settings.lens.minFocus(settings.focal);
            double distance = settings.distance();
            double fraction = Double.isInfinite(distance) ? 1 : FINITE_FOCUS_RAIL
                    *Math.log(Math.clamp(distance,near,focusRailLimit())/near)/Math.log(focusRailLimit()/near);
            int mark = cx-half+(int)(2*half*fraction);
            g.fill(mark,y-3,mark+2,y+2,focus);
        }

        for (Readout value : readouts) {
            boolean hovered = value.area.contains(mx,my) && openList == null;
            if (hovered && value.enabled || openList == value.parameter) {
                fill(g,value.area,0xe0394944);
                outline(g,value.area,0xffb6cbbd);
            } else if (value.parameter == Parameter.MODE) {
                outline(g,value.area,0xffb5b7b1);
            }
            center(g,value.label,value.area,value.enabled || hasLens() && (value.parameter == Parameter.FOCUS
                    || value.parameter == Parameter.FOCAL) ? WHITE : PLACEHOLDER);
        }
        drawSettingsGear(g,w,mx,my,WHITE);
    }

    private void drawSettingsGear(GuiGraphicsExtractor g, int width, double mx, double my, int color) {
        Area gear = gear(width);
        fill(g,gear,gear.contains(mx,my) && openList == null ? 0xa8444b49 : 0x72000000);
        int gx = (int)(gear.x+gear.width/2), gy = (int)(gear.y+gear.height/2);
        g.outline(gx-3,gy-3,7,7,color);
        g.fill(gx-1,gy-5,gx+2,gy-2,color);
        g.fill(gx-1,gy+3,gx+2,gy+6,color);
        g.fill(gx-5,gy-1,gx-2,gy+2,color);
        g.fill(gx+3,gy-1,gx+6,gy+2,color);
    }

    private void renderPopup(GuiGraphicsExtractor g, Popup popup, double x, double y) {
        boolean nikon = !settings.mediumFormat();
        fill(g,popup.bounds(),nikon ? 0xf50b0b0b : 0xff151a1c);
        outline(g,popup.bounds(),nikon ? 0xff888888 : 0xffa3aba1);
        g.fill(popup.x+1,popup.y+1,popup.x+popup.width-1,popup.y+13,nikon ? 0xff252525 : 0xff303634);
        var parameter = popup.options.readout.parameter;
        g.text(font,readoutFont(parameter.label()),popup.x+5,popup.y+3,WHITE,false);
        if (popup.pinnedLabel != null) {
            Area row = popup.pinnedItem();
            boolean active = !settings.mediumFormat() && choiceIndex == -1;
            fill(g,row,nikon && (row.contains(x,y) || active) ? LCD_YELLOW
                    : row.contains(x,y) || active ? 0xff4c6557 : 0xff303634);
            g.text(font,readoutFont(popup.pinnedLabel.getString()),(int)row.x+4,(int)row.y+2,
                    nikon && (active || row.contains(x,y)) ? 0xff000000
                            : controller.preferences().extendedIso ? GREEN : WHITE,false);
        }
        for (int i = 0; i < popup.rows; i++) {
            Area row = popup.item(i);
            int index = popup.scroll+i;
            boolean selected = popup.options.current == index;
            boolean active = !settings.mediumFormat() && choiceIndex == index;
            boolean highlighted = row.contains(x,y) || active;
            if (highlighted || selected) {
                fill(g,row,nikon ? highlighted ? LCD_YELLOW : 0xff555555 : highlighted ? 0xff4c6557 : 0xff293b34);
            }
            g.text(font,readoutFont(popup.options.items.get(index)),(int)row.x+4,(int)row.y+2,nikon ? highlighted ? 0xff000000 : LCD_WHITE : selected ? GREEN : WHITE,false);
        }
        int extra = popup.options.items.size()-popup.rows;
        if (extra > 0) {
            int laneX = popup.x+popup.width-6, laneY = popup.itemsY()+1;
            int laneH = popup.rows*Popup.ROW-2;
            int thumbH = Math.max(5,laneH*popup.rows/popup.options.items.size());
            int thumbY = laneY+(laneH-thumbH)*popup.scroll/extra;
            g.fill(laneX,laneY,laneX+3,laneY+laneH,0xff303634);
            g.fill(laneX,thumbY,laneX+3,thumbY+thumbH,0xff92a69a);
        }
    }

    private String meterSymbol() {
        return switch (settings.meter) {
            case MATRIX -> "[::]";
            case CENTER -> "[( )]";
            case SPOT -> "[·]";
        };
    }

    private void drawMeter(GuiGraphicsExtractor g, double ev, int x, int y) {
        int value = (int)Math.round(Math.clamp(ev,-3,3)*3);
        for (int i = -9; i <= 9; i++) {
            int mark = i%3 == 0 ? 4 : 2;
            g.fill(x-mark,y-i*3,x,y-i*3+1,i == value ? RED : WHITE);
        }
    }

    private static void renderHistogram(GuiGraphicsExtractor g, ToneHistogram.Curve curve, int x, int y,
                                        int height, int color) {
        int width = ToneHistogram.BINS;
        int base = y+height-2;
        g.fill(x,y,x+width+4,y+height,0xc4101215);
        g.outline(x,y,width+4,height,0xaa929991);
        for (int tick = 1; tick < 4; tick++) {
            int line = x+2+tick*width/4;
            g.fill(line,y+3,line+1,base,0x44899188);
        }
        for (int i = 0; i < width; i++) {
            int count = curve.counts()[i];
            if (count == 0) continue;
            int bar = Math.max(1,Math.round((height-6)*count/(float)curve.peak()));
            g.fill(x+2+i,base-bar,x+3+i,base,color);
        }
        if (curve.blackClipped()) g.fill(x+2,y+2,x+5,y+4,0xff90bce8);
        if (curve.whiteClipped()) g.fill(x+width-1,y+2,x+width+2,y+4,0xffffc264);
    }

    private Area gear(int width) {
        return settings.mediumFormat() ? new Area(width*.88,UI_HEIGHT-15,width*.105,14) : slot(width,948,620,52,51);
    }

    private void indicator(GuiGraphicsExtractor g, String label, int w, double fraction, int y, int color) {
        g.centeredText(font,label,(int)(w*fraction),y,color);
    }

    private void center(GuiGraphicsExtractor g, String label, Area area, int color) {
        g.centeredText(font,readoutFont(label),(int)(area.x+area.width/2),(int)(area.y+(area.height-8)/2),color);
    }

    private Component readoutFont(String value) {
        return settings.mediumFormat() ? Component.literal(value) : condensed(value);
    }

    private static void fill(GuiGraphicsExtractor g, Area a, int color) {
        g.fill((int)a.x,(int)a.y,(int)(a.x+a.width),(int)(a.y+a.height),color);
    }

    private static void outline(GuiGraphicsExtractor g, Area a, int color) {
        g.outline((int)a.x,(int)a.y,(int)a.width,(int)a.height,color);
    }

    private static List<String> labels(int size, IntFunction<String> label) {
        return IntStream.range(0,size).mapToObj(label).toList();
    }

    private static String distanceLabel(double distance) {
        return Double.isInfinite(distance) ? "∞" : String.format(Locale.ROOT,"%.2f m",distance);
    }

    private static String evLabel(double ev) {
        return String.format(Locale.ROOT,"%+.1f EV",ev);
    }

    private void togglePlayback() {
        photoCrop.reset();
        confirmDelete = false;
        page = Page.LIVE;
        openList = null;
        playback = !playback;
        if (playback) {
            if (controller.usesWorldAlbum()) {
                albumCount = 0;
                requestAlbum(-1);
            } else {
                photoIndex = Math.max(0,controller.photos().size()-1);
                loadPhoto();
            }
        } else {
            albumLoading = false;
            clearPhoto();
        }
    }

    private void browse(int step) {
        int size = playbackCount();
        if (size > 0) {
            int index = Math.floorMod(photoIndex+step,size);
            if (controller.usesWorldAlbum()) {
                if (!albumLoading) requestAlbum(index);
            } else {
                photoIndex = index;
                loadPhoto();
            }
        }
    }

    private int playbackCount() { return controller.usesWorldAlbum() ? albumCount : controller.photos().size(); }

    private void requestAlbum(int index) {
        confirmDelete = false;
        albumLoading = true;
        albumError = false;
        albumTicket = controller.requestAlbumPhoto(index);
    }

    void albumSaved() {
        if (playback && controller.usesWorldAlbum()) requestAlbum(-1);
    }

    void showAlbumPhoto(CameraAlbumPacket.Page page) {
        if (!playback || !albumLoading || page.ticket() != albumTicket) return;
        albumLoading = false;
        clearPhoto();
        if (page.count() < 0) {
            albumError = true;
            return;
        }
        albumCount = page.count();
        photoIndex = page.index();
        if (albumCount == 0) return;
        try {
            var photo = AlbumPhoto.decode(page.jpeg());
            int width = photo.getWidth(), height = photo.getHeight();
            var pixels = photo.getRGB(0,0,width,height,null,0,width);
            var image = new NativeImage(width,height,false);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) image.setPixel(x,y,pixels[y*width+x]);
            }
            displayPhoto(image);
        } catch (IOException error) {
            albumError = true;
        }
    }

    private boolean playbackClick(double x, double y, int w) {
        if (y < UI_HEIGHT-16 || y >= UI_HEIGHT || x < 0 || x >= w) {
            return false;
        }
        switch ((int)(x*3/w)) {
            case 0 -> browse(-1);
            case 1 -> browse(1);
            case 2 -> togglePlayback();
            default -> {}
        }
        return true;
    }

    private void loadPhoto() {
        clearPhoto();
        rawPlayback = false;
        if (controller.photos().isEmpty()) {
            return;
        }
        var stem = controller.photos().get(photoIndex);
        var file = CameraClient.photoFile(stem,"png");
        rawPlayback = !Files.isRegularFile(file) && Files.isRegularFile(CameraClient.photoFile(stem,"dng"));
        if (rawPlayback) return;
        try (var input = Files.newInputStream(file)) {
            displayPhoto(NativeImage.read(input));
        } catch (IOException error) {
            feedback(I18n.get("screen.physical_camera.viewfinder.read_failed"));
        }
    }

    private void displayPhoto(NativeImage image) {
        playbackWidth = image.getWidth();
        playbackHeight = image.getHeight();
        playbackTexture = new DynamicTexture(() -> "Camera playback",image);
        minecraft.getTextureManager().register(PLAYBACK,playbackTexture);
    }

    private void clearPhoto() {
        confirmDelete = false;
        photoCrop.reset();
        if (playbackTexture != null) {
            minecraft.getTextureManager().release(PLAYBACK);
            playbackTexture = null;
        }
        photoHistogram = null;
    }

    private void renderPlayback(GuiGraphicsExtractor g, int w, double mx, double my) {
        g.fill(0,0,w,UI_HEIGHT,BLACK);
        if (playbackTexture != null) {
            int imageSpace = w-83;
            int width = Math.min(imageSpace,(UI_HEIGHT-28)*playbackWidth/playbackHeight);
            int height = width*playbackHeight/playbackWidth;
            int sourceWidth = Math.max(1,playbackWidth/photoCrop.magnification());
            int sourceHeight = Math.max(1,playbackHeight/photoCrop.magnification());
            g.blit(RenderPipelines.GUI_TEXTURED,PLAYBACK,(imageSpace-width)/2,(UI_HEIGHT-8-height)/2,
                    (float)(photoCrop.sourceX(0)*playbackWidth),(float)(photoCrop.sourceY(0)*playbackHeight),
                    width,height,sourceWidth,sourceHeight,playbackWidth,playbackHeight);
            g.text(font,(photoIndex+1)+" / "+playbackCount()+(photoCrop.enlarged() ? "   "+photoCrop.magnification()+"×" : ""),6,3,WHITE);
            renderPhotoHistogram(g,w);
            if (confirmDelete) {
                g.nextStratum();
                g.centeredText(font,ui("confirm_delete"),w/2,UI_HEIGHT-30,LCD_YELLOW);
            }
        } else {
            String key;
            if (controller.usesWorldAlbum()) {
                key = albumLoading ? "album_loading" : albumError ? "read_failed" : "album_empty";
            } else {
                key = controller.photos().isEmpty() ? "no_photos" : rawPlayback ? "raw_external" : "no_preview";
            }
            g.centeredText(font,I18n.get("screen.physical_camera.viewfinder."+key),w/2,UI_HEIGHT/2,WHITE);
        }
        String[] labels = {"‹","›",I18n.get("screen.physical_camera.viewfinder.back")};
        for (int i = 0; i < labels.length; i++) {
            Area cell = new Area(w*i/3,UI_HEIGHT-16,w/3,16);
            fill(g,cell,cell.contains(mx,my) ? 0xff38403c : BAR);
            center(g,labels[i],cell,WHITE);
        }
    }

    private void renderPhotoHistogram(GuiGraphicsExtractor g, int width) {
        if (photoHistogram == null) {
            var pixels = playbackTexture.getPixels();
            photoHistogram = ToneHistogram.playback(playbackWidth,playbackHeight,pixels::getPixel);
        }
        renderHistogram(g,photoHistogram.luminance(),width-74,16,37,WHITE);
        renderHistogram(g,photoHistogram.red(),width-74,58,37,RED);
        renderHistogram(g,photoHistogram.green(),width-74,100,37,GREEN);
        renderHistogram(g,photoHistogram.blue(),width-74,142,37,0xff80abf0);
    }
}
