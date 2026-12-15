package dev.physicalcamera;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;

final class CameraSettingsScreen extends Screen {
    private final CameraClient controller;
    private final Screen parent;
    private final CameraPreferences settings;
    private enum Menu { MAIN, QUALITY, PATH_TRACING, SHORTCUTS }
    private Menu menu = Menu.MAIN;
    private boolean saveFailed;
    private boolean valuesChanged;
    private int page;
    private CameraKeys.Action listening;

    CameraSettingsScreen(CameraClient controller, Screen parent) {
        this(controller,parent,false);
    }

    CameraSettingsScreen(CameraClient controller, Screen parent, boolean shortcuts) {
        super(Component.translatable("screen.physical_camera.settings"));
        if (shortcuts) menu = Menu.SHORTCUTS;
        this.controller = controller;
        this.parent = parent;
        settings = controller.preferences();
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        switch (menu) {
            case MAIN -> initMain();
            case QUALITY -> initQuality();
            case PATH_TRACING -> initPathTracing();
            case SHORTCUTS -> initShortcuts();
        }
    }

    private void initMain() {
        int w = Math.min(width-16,300), x = (width-w)/2;
        int spacing = Math.clamp((height-51)/4,20,24);
        int y = Math.max(30,(height-4*spacing-20)/2);
        button(Component.translatable("screen.physical_camera.settings.quality"),x,y,w,() -> {
            menu = Menu.QUALITY;
            rebuildWidgets();
        });
        button(Component.translatable("screen.physical_camera.settings.touch_focus", onOff(settings.touchFocus)),x,y+spacing,w,
                () -> { settings.touchFocus = !settings.touchFocus; save(); });
        var album = button(Component.translatable("screen.physical_camera.settings.album_resolution",
                settings.albumResolution()+"p"),x,y+2*spacing,w,() -> {
            settings.setAlbumResolution(switch (settings.albumResolution()) {
                case 360 -> 540;
                case 540 -> 720;
                case 720 -> AlbumPhoto.MAX_HEIGHT;
                default -> 360;
            });
            save();
        });
        album.setTooltip(Tooltip.create(Component.translatable("screen.physical_camera.settings.album_resolution.help")));
        button(Component.translatable("screen.physical_camera.settings.language"),x,y+3*spacing,w,() -> {
            if (valuesChanged) persist();
            minecraft.gui.setScreen(new LanguageSelectScreen(this,minecraft.options,minecraft.getLanguageManager()));
        });
        int half = (w-4)/2;
        button(Component.translatable("screen.physical_camera.settings.shortcuts"),x,y+4*spacing,half,() -> {
            menu = Menu.SHORTCUTS;
            page = 0;
            rebuildWidgets();
        });
        button(Component.translatable("screen.physical_camera.settings.back"),x+half+4,y+4*spacing,w-half-4,this::onClose);
    }

    private void initQuality() {
        int w = Math.min(width-16,300), x = (width-w)/2;
        boolean iris = settings.renderMode == CameraPreferences.RenderMode.IRIS;
        int lastRow = iris ? 7 : 6;
        int spacing = Math.clamp((height-51)/lastRow,20,24);
        int y = Math.max(30,(height-lastRow*spacing-20)/2);
        addSamplingControls(x,y,w);
        button(Component.translatable("screen.physical_camera.settings.capture_cpu", settings.allCores ? Component.translatable("screen.physical_camera.settings.cpu_all") : Component.translatable("screen.physical_camera.settings.cpu_reserve"), settings.workers()),
                x,y+spacing,w,() -> { settings.allCores = !settings.allCores; save(); });
        addRenderableWidget(new PreviewWorkersSlider(x,y+2*spacing,w));
        Component renderLabel = switch (settings.renderMode) {
            case VIEWPORT -> Component.translatable("screen.physical_camera.settings.render.viewport");
            case NATIVE -> Component.translatable("screen.physical_camera.settings.render.native");
            case IRIS -> Component.translatable("screen.physical_camera.settings.render.iris");
        };
        button(Component.translatable("screen.physical_camera.settings.render", renderLabel),x,y+3*spacing,w,() -> {
            var modes = CameraPreferences.RenderMode.values();
            settings.renderMode = modes[(settings.renderMode.ordinal()+1)%modes.length];
            save();
        });
        button(Component.translatable("screen.physical_camera.settings.starlight", onOff(settings.starlightView)),x,y+4*spacing,w,
                () -> { settings.starlightView = !settings.starlightView; save(); });
        if (iris) {
            var profile = IrisCompatibility.captureProfile();
            button(Component.translatable("screen.physical_camera.settings.iris_history", settings.irisHistory.label(profile)),x,y+5*spacing,w,
                    () -> { settings.irisHistory = settings.irisHistory.next(); save(); });
        }
        var status = CudaPhotoBackend.availability();
        int half = (w-4)/2;
        button(Component.translatable("screen.physical_camera.settings.path"),
                x,y+(lastRow-1)*spacing,half,() -> { menu = Menu.PATH_TRACING; rebuildWidgets(); });
        var cuda = button(Component.translatable("screen.physical_camera.settings.cuda",onOff(settings.pathTracing.cudaAcceleration())),
                x+half+4,y+(lastRow-1)*spacing,w-half-4,() -> {
                    settings.pathTracing = settings.pathTracing.withCuda(!settings.pathTracing.cudaAcceleration());
                    save();
                });
        cuda.active = status == CudaPhotoBackend.Availability.READY;
        cuda.setTooltip(Tooltip.create(Component.translatable(switch (status) {
            case READY -> "screen.physical_camera.settings.cuda.help";
            case CHECKING -> "screen.physical_camera.settings.cuda.checking";
            case UNAVAILABLE -> "screen.physical_camera.settings.cuda.unavailable";
        })));
        if (status == CudaPhotoBackend.Availability.CHECKING) {
            var client = minecraft;
            CudaPhotoBackend.afterProbe(() -> client.execute(() -> {
                if (client.gui.screen() == this && menu == Menu.QUALITY) rebuildWidgets();
            }));
        }
        button(Component.translatable("screen.physical_camera.settings.back"),x,y+lastRow*spacing,w,this::onClose);
    }

    private void initPathTracing() {
        int w = Math.min(width-16,300), x = (width-w)/2;
        int y = Math.max(30,(height-116)/2);
        var quality = settings.pathTracing;
        var enabled = button(Component.translatable("screen.physical_camera.settings.path.enabled",onOff(quality.enabled())),
                x,y,w,() -> setPathTracing(!quality.enabled(),quality.bounces(),quality.rays()));
        enabled.setTooltip(Tooltip.create(Component.translatable("screen.physical_camera.settings.path.help")));
        button(Component.translatable("screen.physical_camera.settings.path.bounces",quality.bounces()),x,y+24,w,
                () -> setPathTracing(quality.enabled(),quality.bounces()%PhotoPathSettings.MAX_BOUNCES+1,quality.rays()));
        button(Component.translatable("screen.physical_camera.settings.path.rays",quality.rays()),x,y+48,w,() -> {
            int next = switch (quality.rays()) {
                case 4 -> 8;
                case 8 -> 16;
                case 16 -> 32;
                case 32 -> 64;
                default -> 4;
            };
            setPathTracing(quality.enabled(),quality.bounces(),next);
        });
        var strength = new AbstractSliderButton(x,y+72,w,20,Component.empty(),quality.strength()/100.0) {
            @Override protected void updateMessage() {
                setMessage(Component.translatable("screen.physical_camera.settings.path.strength",settings.pathTracing.strength()));
            }

            @Override protected void applyValue() {
                var current = settings.pathTracing;
                int amount = (int)Math.round(value*100);
                if (amount == current.strength()) return;
                settings.pathTracing = current.withStrength(amount);
                valuesChanged = true;
            }
        };
        strength.updateMessage();
        strength.setTooltip(Tooltip.create(Component.translatable("screen.physical_camera.settings.path.strength.help")));
        addRenderableWidget(strength);
        button(Component.translatable("screen.physical_camera.settings.back"),x,y+96,w,this::onClose);
    }

    private void setPathTracing(boolean enabled, int bounces, int rays) {
        settings.pathTracing = settings.pathTracing.withQuality(enabled,bounces,rays);
        save();
    }

    private final class PreviewWorkersSlider extends AbstractSliderButton {
        private final int maximum = CameraPreferences.availableProcessors();

        PreviewWorkersSlider(int x, int y, int width) {
            super(x,y,width,20,Component.empty(),settings.previewThreadLimit()/(double)CameraPreferences.availableProcessors());
            updateMessage();
        }

        @Override protected void updateMessage() {
            var count = settings.previewThreadLimit() == 0 ? Component.translatable("screen.physical_camera.settings.cpu_auto", settings.previewWorkers())
                    : Component.literal(Integer.toString(settings.previewWorkers()));
            setMessage(Component.translatable("screen.physical_camera.settings.preview_cpu", count, maximum));
        }

        @Override protected void applyValue() {
            int limit = (int)Math.round(value*maximum);
            if (limit != settings.previewThreadLimit()) {
                settings.setPreviewThreadLimit(limit);
                valuesChanged = true;
            }
        }
    }

    private void addSamplingControls(int x, int y, int width) {
        int fieldWidth = 53;
        var label = Component.translatable("screen.physical_camera.settings.samples");
        var field = new EditBox(font,x+width-fieldWidth,y,fieldWidth,20,label);
        field.setMaxLength(4);
        field.setValue(Integer.toString(settings.samples()));
        var slider = new SamplingSlider(x,y,width-fieldWidth-4,label,field);
        var hint = net.minecraft.client.gui.components.Tooltip.create(
                Component.translatable("screen.physical_camera.settings.samples.help"));
        slider.setTooltip(hint);
        field.setTooltip(hint);
        field.setResponder(input -> {
            int samples = input.matches("[0-9]{1,4}") ? Integer.parseInt(input) : 0;
            boolean valid = samples >= CameraPreferences.MIN_SAMPLES && samples <= CameraPreferences.MAX_SAMPLES;
            field.setTextColor(valid ? 0xffe0e0e0 : 0xffff9b89);
            if (valid) {
                updateSamples(samples);
                slider.valueFromSettings();
            }
        });
        addRenderableWidget(slider);
        addRenderableWidget(field);
    }

    private void updateSamples(int samples) {
        if (samples != settings.samples()) {
            settings.setSamples(samples);
            valuesChanged = true;
        }
    }

    private static double sliderPosition(int samples) {
        return (samples-CameraPreferences.MIN_SAMPLES)
                / (double)(CameraPreferences.MAX_SAMPLES-CameraPreferences.MIN_SAMPLES);
    }

    private final class SamplingSlider extends AbstractSliderButton {
        private final EditBox field;

        SamplingSlider(int x, int y, int width, Component label, EditBox field) {
            super(x,y,width,20,label,sliderPosition(settings.samples()));
            this.field = field;
        }

        void valueFromSettings() { value = sliderPosition(settings.samples()); }

        @Override protected void updateMessage() {}

        @Override protected void applyValue() {
            int samples = CameraPreferences.MIN_SAMPLES + (int)Math.round(value
                    *(CameraPreferences.MAX_SAMPLES-CameraPreferences.MIN_SAMPLES));
            updateSamples(samples);
            field.setValue(Integer.toString(settings.samples()));
        }
    }

    private int rows() { return Math.max(1,(height-68)/23); }
    private int pages() { return (CameraKeys.Action.values().length+rows()-1)/rows(); }

    private void initShortcuts() {
        var actions = CameraKeys.Action.values();
        page = Math.clamp(page,0,pages()-1);
        int w = Math.min(350,width-16), x = (width-w)/2;
        for (int i = 0; i < rows() && page*rows()+i < actions.length; i++) {
            var action = actions[page*rows()+i];
            var key = controller.keys().get(action);
            var message = Component.translatable(action.id).append("   ").append(listening == action
                    ? Component.translatable("screen.physical_camera.settings.press_key") : key.getTranslatedKeyMessage());
            int y = 32+i*23;
            addRenderableWidget(Button.builder(message,b -> { listening = action; rebuildWidgets(); })
                    .bounds(x,y,w-57,20).build());
            button(Component.translatable("screen.physical_camera.settings.reset"),x+w-53,y,53,() -> bind(action,key.getDefaultKey()));
        }
        int y = height-27, w3 = (w-8)/3;
        button(Component.translatable("screen.physical_camera.settings.previous"),x,y,w3,() -> turn(-1)).active = page > 0;
        button(Component.translatable("screen.physical_camera.settings.back"),x+w3+4,y,w3,this::onClose);
        button(Component.translatable("screen.physical_camera.settings.next"),x+2*(w3+4),y,w3,() -> turn(1)).active = page+1 < pages();
    }

    private Button button(Component text, int x, int y, int w, Runnable pressed) {
        return addRenderableWidget(Button.builder(text,b -> pressed.run()).bounds(x,y,w,20).build());
    }

    private static Component onOff(boolean enabled) {
        return Component.translatable(enabled ? "options.on" : "options.off");
    }

    private void turn(int direction) { listening = null; page += direction; rebuildWidgets(); }

    private void save() {
        persist();
        rebuildWidgets();
    }

    private void persist() {
        try {
            settings.save();
            saveFailed = false;
            valuesChanged = false;
        } catch (IOException error) {
            saveFailed = true;
        }
    }

    @Override public void removed() {
        if (valuesChanged) persist();
        super.removed();
    }

    private void bind(CameraKeys.Action action, InputConstants.Key newKey) {
        controller.keys().get(action).setKey(newKey);
        KeyMapping.resetMapping();
        minecraft.options.save();
        listening = null;
        rebuildWidgets();
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (listening == null) return super.keyPressed(event);
        bind(listening,event.key() == InputConstants.KEY_ESCAPE ? InputConstants.UNKNOWN : InputConstants.getKey(event));
        return true;
    }

    @Override public void onClose() {
        if (menu != Menu.MAIN) {
            if (valuesChanged) persist();
            listening = null;
            menu = menu == Menu.PATH_TRACING ? Menu.QUALITY : Menu.MAIN;
            rebuildWidgets();
        } else {
            minecraft.gui.setScreen(parent);
        }
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float tick) {
        var heading = switch (menu) {
            case MAIN -> title;
            case QUALITY -> Component.translatable("screen.physical_camera.settings.quality");
            case PATH_TRACING -> Component.translatable("screen.physical_camera.settings.path.title");
            case SHORTCUTS -> Component.translatable("screen.physical_camera.settings.key_page",page+1,pages());
        };
        g.centeredText(font,heading,
                width/2,13,0xfff6f6f5);
        if (saveFailed) g.centeredText(font,Component.translatable("screen.physical_camera.settings.write_failed"),width/2,height-14,0xffff9b89);
        super.extractRenderState(g,x,y,tick);
    }
}
