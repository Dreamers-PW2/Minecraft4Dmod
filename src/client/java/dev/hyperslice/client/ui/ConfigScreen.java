package dev.hyperslice.client.ui;

import dev.hyperslice.HypersliceConfig;
import dev.hyperslice.client.ClientHyper;
import dev.hyperslice.math.RotationPlane;
import dev.hyperslice.math.Vec4;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/** In-game settings: rotation/movement, quality & performance, debug tools, slice orientation and 4D position. */
public final class ConfigScreen extends Screen {
    private final Screen parent;
    private int page;
    private final TextFieldWidget[] pos = new TextFieldWidget[4];

    public ConfigScreen(Screen parent) {
        super(Text.literal("Hyperslice 4D Settings"));
        this.parent = parent;
    }

    private static final class Opt extends SliderWidget {
        private final String label, fmt;
        private final double min, max;
        private final DoubleConsumer set;

        Opt(int x, int y, int w, String label, double min, double max, double v, DoubleConsumer set, String fmt) {
            super(x, y, w, 20, Text.empty(), (v - min) / (max - min));
            this.label = label; this.fmt = fmt; this.min = min; this.max = max; this.set = set;
            updateMessage();
        }

        private double val() { return min + value * (max - min); }

        @Override protected void updateMessage() { setMessage(Text.literal(label + ": " + String.format(fmt, val()))); }
        @Override protected void applyValue() { set.accept(val()); }
    }

    private ButtonWidget toggle(int x, int y, int w, String label, BooleanSupplier get, Runnable flip) {
        ButtonWidget[] ref = new ButtonWidget[1];
        ref[0] = ButtonWidget.builder(Text.literal(label + ": " + (get.getAsBoolean() ? "ON" : "OFF")), b -> {
            flip.run();
            b.setMessage(Text.literal(label + ": " + (get.getAsBoolean() ? "ON" : "OFF")));
        }).dimensions(x, y, w, 20).build();
        return ref[0];
    }

    @Override
    protected void init() {
        HypersliceConfig c = HypersliceConfig.get();
        int w = 150, x1 = width / 2 - 155, x2 = width / 2 + 5, y = 40, dy = 24;
        if (page == 0) {
            addDrawableChild(new Opt(x1, y, w, "Rotation speed", 0.01, 0.3, c.rotationSpeed, v -> c.rotationSpeed = v, "%.3f rad"));
            addDrawableChild(new Opt(x1, y + dy, w, "Rotation smoothing", 0, 0.5, c.rotationSmoothing, v -> c.rotationSmoothing = v, "%.2f s"));
            addDrawableChild(new Opt(x1, y + 2 * dy, w, "Slice move speed", 0.5, 12, c.sliceMoveSpeed, v -> c.sliceMoveSpeed = v, "%.1f b/s"));
            addDrawableChild(new Opt(x1, y + 3 * dy, w, "Radius while rotating", 0.2, 1, c.motionRadiusScale, v -> c.motionRadiusScale = v, "%.0f%%"));
            addDrawableChild(new Opt(x1, y + 4 * dy, w, "GPU upload budget", 0.5, 10, c.uploadBudgetMs, v -> c.uploadBudgetMs = v, "%.1f ms"));
            addDrawableChild(new Opt(x1, y + 5 * dy, w, "Mesh threads (0=auto)", 0, 16, c.meshThreads, v -> c.meshThreads = (int) Math.round(v), "%.0f"));
            addDrawableChild(new Opt(x2, y, w, "Render dist (0=vanilla)", 0, 32, c.renderDistanceChunks, v -> c.renderDistanceChunks = (int) Math.round(v), "%.0f chunks"));
            addDrawableChild(new Opt(x2, y + dy, w, "Geometry quality", 0, 2, c.geometryQuality, v -> c.geometryQuality = (int) Math.round(v), "%.0f"));
            addDrawableChild(new Opt(x2, y + 2 * dy, w, "Entity slicing quality", 0, 2, c.entitySliceQuality, v -> c.entitySliceQuality = (int) Math.round(v), "%.0f"));
            addDrawableChild(toggle(x2, y + 3 * dy, w, "Translucent blocks", () -> c.translucentBlocks, () -> c.translucentBlocks = !c.translucentBlocks));
            addDrawableChild(toggle(x2, y + 4 * dy, w, "Phase through W", () -> c.phaseThroughW, () -> c.phaseThroughW = !c.phaseThroughW));
            addDrawableChild(toggle(x2, y + 5 * dy, w, "Invert scroll", () -> c.invertScroll, () -> c.invertScroll = !c.invertScroll));
        } else {
            addDrawableChild(toggle(x1, y, w, "Debug HUD", () -> c.debugHud, () -> c.debugHud = !c.debugHud));
            addDrawableChild(toggle(x1, y + dy, w, "4D chunk boundaries", () -> c.debugChunkBounds, () -> c.debugChunkBounds = !c.debugChunkBounds));
            addDrawableChild(toggle(x1, y + 2 * dy, w, "Entity hit-boxes", () -> c.debugHitboxes, () -> c.debugHitboxes = !c.debugHitboxes));
            addDrawableChild(toggle(x1, y + 3 * dy, w, "Colour facets by 4D axis", () -> c.debugColorCells, () -> {
                c.debugColorCells = !c.debugColorCells;
                if (ClientHyper.mesher != null) ClientHyper.mesher.invalidateAll();
            }));
            String[] names = {"XW", "YW", "ZW"};
            RotationPlane[] planes = {RotationPlane.XW, RotationPlane.YW, RotationPlane.ZW};
            for (int i = 0; i < 3; i++) {
                RotationPlane rp = planes[i];
                addDrawableChild(ButtonWidget.builder(Text.literal("Tilt " + names[i] + " -15\u00b0"), b -> ClientHyper.smoother.addRotation(rp, -Math.toRadians(15)))
                    .dimensions(x2, y + i * dy, 74, 20).build());
                addDrawableChild(ButtonWidget.builder(Text.literal("Tilt " + names[i] + " +15\u00b0"), b -> ClientHyper.smoother.addRotation(rp, Math.toRadians(15)))
                    .dimensions(x2 + 76, y + i * dy, 74, 20).build());
            }
            addDrawableChild(ButtonWidget.builder(Text.literal("Reset slice orientation"), b -> ClientHyper.smoother.requestReset())
                .dimensions(x2, y + 3 * dy, w, 20).build());
            // 4D coordinates
            Vec4 p = ClientHyper.active && client != null && client.player != null
                ? ClientHyper.frame.toWorld(client.player.getX(), client.player.getY(), client.player.getZ()) : Vec4.ZERO;
            String[] ax = {"X", "Y", "Z", "W"};
            for (int i = 0; i < 4; i++) {
                pos[i] = new TextFieldWidget(textRenderer, x1 + i * 38, y + 6 * dy, 36, 20, Text.literal(ax[i]));
                pos[i].setText(String.format("%.1f", p.get(i)));
                addDrawableChild(pos[i]);
            }
            addDrawableChild(ButtonWidget.builder(Text.literal("Go to 4D position (op)"), b -> teleport())
                .dimensions(x2, y + 6 * dy, w, 20).build());
        }
        addDrawableChild(ButtonWidget.builder(Text.literal(page == 0 ? "More >" : "< Back"), b -> { page = 1 - page; clearAndInit(); })
            .dimensions(width / 2 - 155, height - 28, 70, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close()).dimensions(width / 2 - 75, height - 28, 150, 20).build());
    }

    private void teleport() {
        if (client == null || client.player == null) return;
        try {
            String cmd = String.format(java.util.Locale.ROOT, "hyperslice tp %s %s %s %s",
                Double.parseDouble(pos[0].getText()), Double.parseDouble(pos[1].getText()),
                Double.parseDouble(pos[2].getText()), Double.parseDouble(pos[3].getText()));
            client.player.networkHandler.sendChatCommand(cmd);
        } catch (NumberFormatException ignored) {
            client.player.sendMessage(Text.literal("Hyperslice: enter numbers for X Y Z W"), true);
        }
    }

    @Override
    public void render(DrawContext ctx, int mx, int my, float delta) {
        renderBackground(ctx);
        ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, 14, 0xFFFFFF);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal(page == 0 ? "Controls, quality and performance" : "Debug tools, orientation and 4D position"),
            width / 2, 26, 0xAAAAAA);
        super.render(ctx, mx, my, delta);
    }

    @Override
    public void close() {
        HypersliceConfig.save();
        MinecraftClient.getInstance().setScreen(parent);
    }
}
