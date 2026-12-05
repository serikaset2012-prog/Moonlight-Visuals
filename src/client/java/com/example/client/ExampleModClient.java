package com.example.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * Moonlight Visuals (Minecraft 26.3, Fabric).
 * Right Shift - меню. C - зум (повторные нажатия: 2x, 4x, 8x, выкл).
 * GPS: /gps X Z   и   /gps off
 */
public class ExampleModClient implements ClientModInitializer {

    enum Feature {
        OPTIMIZATION("Оптимизация"),
        ARMOR("HUD брони"),
        GPS("GPS");

        final String label;
        boolean on;

        Feature(String label) {
            this.label = label;
        }
    }

    static KeyMapping menuKey;
    static KeyMapping zoomKey;

    // зум
    static final int[] ZOOM_STEPS = {1, 2, 4, 8};
    static int zoomIndex = 0;
    static int savedFov = -1;

    // GPS
    static boolean gpsSet;
    static int gpsX, gpsZ;

    // оптимизация
    static int oldRender = -1;
    static int oldSim = -1;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("moonlight", "main"));

        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.moonlight.menu", InputConstants.Type.KEYSYM, InputConstants.KEY_RSHIFT, cat));
        zoomKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.moonlight.zoom", InputConstants.Type.KEYSYM, InputConstants.KEY_C, cat));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (menuKey.consumeClick()) {
                mc.gui.setScreen(new MoonlightScreen());
            }
            while (zoomKey.consumeClick()) {
                cycleZoom(mc);
            }
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
                dispatcher.register(ClientCommands.literal("gps")
                        .then(ClientCommands.argument("x", IntegerArgumentType.integer())
                                .then(ClientCommands.argument("z", IntegerArgumentType.integer())
                                        .executes(ctx -> {
                                            gpsX = IntegerArgumentType.getInteger(ctx, "x");
                                            gpsZ = IntegerArgumentType.getInteger(ctx, "z");
                                            gpsSet = true;
                                            Feature.GPS.on = true;
                                            ctx.getSource().sendFeedback(Component.literal("GPS: " + gpsX + " " + gpsZ));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("off").executes(ctx -> {
                            gpsSet = false;
                            ctx.getSource().sendFeedback(Component.literal("GPS off"));
                            return 1;
                        }))));

        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath("moonlight", "hud"), ExampleModClient::renderHud);
    }

    // C: 1x -> 2x -> 4x -> 8x -> 1x
    static void cycleZoom(Minecraft mc) {
        if (zoomIndex == 0) {
            savedFov = mc.options.fov().get();
        }
        zoomIndex = (zoomIndex + 1) % ZOOM_STEPS.length;
        if (zoomIndex == 0) {
            if (savedFov > 0) {
                mc.options.fov().set(savedFov);
            }
        } else {
            int target = Math.max(1, savedFov / ZOOM_STEPS[zoomIndex]);
            mc.options.fov().set(target);
        }
    }

    static void toggle(Minecraft mc, Feature f) {
        f.on = !f.on;
        if (f == Feature.OPTIMIZATION) {
            if (f.on) {
                oldRender = mc.options.renderDistance().get();
                oldSim = mc.options.simulationDistance().get();
                mc.options.renderDistance().set(Math.min(oldRender, 8));
                mc.options.simulationDistance().set(Math.min(oldSim, 6));
            } else if (oldRender > 0) {
                mc.options.renderDistance().set(oldRender);
                mc.options.simulationDistance().set(oldSim);
            }
        }
    }

    static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        int y = 4;

        if (zoomIndex > 0) {
            g.text(mc.font, "Zoom " + ZOOM_STEPS[zoomIndex] + "x", 4, y, 0xFF9BE7FF, true);
            y += 12;
        }

        if (Feature.GPS.on && gpsSet) {
            double dx = gpsX + 0.5 - mc.player.getX();
            double dz = gpsZ + 0.5 - mc.player.getZ();
            int dist = (int) Math.sqrt(dx * dx + dz * dz);
            float targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float rel = Mth.wrapDegrees(targetYaw - mc.player.getYRot());
            int idx = Math.floorMod(Math.round(rel / 45f), 8);
            String[] arrows = {"^", "^>", ">", "v>", "v", "<v", "<", "<^"};
            g.text(mc.font, "GPS " + arrows[idx] + " " + dist + " m (" + gpsX + ", " + gpsZ + ")",
                    4, y, 0xFFFFD36B, true);
            y += 12;
        }

        if (Feature.ARMOR.on) {
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            String[] names = {"Helmet", "Chest", "Legs", "Boots"};
            for (int i = 0; i < slots.length; i++) {
                ItemStack s = mc.player.getItemBySlot(slots[i]);
                if (s.isEmpty() || !s.isDamageableItem()) {
                    continue;
                }
                int max = s.getMaxDamage();
                int pct = (max - s.getDamageValue()) * 100 / max;
                int color = pct > 50 ? 0xFF55FF55 : (pct > 25 ? 0xFFFFFF55 : 0xFFFF5555);
                g.text(mc.font, names[i] + ": " + pct + "%", 4, y, color, true);
                y += 12;
            }
        }
    }

    static class MoonlightScreen extends Screen {
        MoonlightScreen() {
            super(Component.literal("Moonlight Visuals"));
        }

        static Component label(Feature f) {
            return Component.literal(f.label + ": " + (f.on ? "ON" : "OFF"));
        }

        @Override
        protected void init() {
            int w = 200;
            int x = this.width / 2 - w / 2;
            int y = this.height / 2 - 30;
            for (Feature f : Feature.values()) {
                this.addRenderableWidget(Button.builder(label(f), b -> {
                    toggle(this.minecraft, f);
                    b.setMessage(label(f));
                }).bounds(x, y, w, 20).build());
                y += 24;
            }
        }

        @Override
        public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            super.extractRenderState(graphics, mouseX, mouseY, delta);
            graphics.text(this.font, "Moonlight Visuals", this.width / 2 - 40, this.height / 2 - 55, 0xFFFFFFFF, true);
        }
    }
}
