package ru.holyworld.indicator;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Locale;

public class HwTalismanIndicatorClient implements ClientModInitializer {

    public record Badge(String label, int color) {}

    private static final double MAX_WORLD_DISTANCE_SQ = 48.0 * 48.0;
    private static final Matrix4f LAST_VIEW_PROJ = new Matrix4f();
    private static Vec3 lastCameraPos = Vec3.ZERO;
    private static boolean hasCameraMatrix = false;

    @Override
    public void onInitializeClient() {
        WorldRenderEvents.END_MAIN.register(context -> {
            Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
            if (camera == null) {
                hasCameraMatrix = false;
                return;
            }
            lastCameraPos = camera.position();
            LAST_VIEW_PROJ.set(context.matrices().last().pose());
            hasCameraMatrix = true;
        });

        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || mc.level == null || mc.options.hideGui) {
                return;
            }
            renderSelfHandHud(graphics, mc);
            renderOtherPlayersHandBadges(graphics, mc, deltaTracker.getGameTimeDeltaPartialTick(true));
        });
    }

    private static void renderSelfHandHud(GuiGraphics graphics, Minecraft mc) {
        Font font = mc.font;
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();

        Badge main = match(mc.player.getMainHandItem());
        Badge off = match(mc.player.getOffhandItem());

        if (main != null) {
            drawHandPill(graphics, font, w - 12, h - 54, "R: " + main.label(), main.color(), true);
        }
        if (off != null) {
            drawHandPill(graphics, font, 12, h - 54, "L: " + off.label(), off.color(), false);
        }
    }

    private static void drawHandPill(GuiGraphics graphics, Font font, int anchorX, int y, String text, int color, boolean rightAlign) {
        int tw = font.width(text);
        int pw = tw + 8;
        int ph = 13;
        int x = rightAlign ? anchorX - pw : anchorX;

        graphics.fill(x, y, x + pw, y + ph, 0xAA0B0F17);
        graphics.fill(x, y, x + pw, y + 1, color);
        graphics.fill(x, y + ph - 1, x + pw, y + ph, color);
        graphics.fill(x, y, x + 1, y + ph, color);
        graphics.fill(x + pw - 1, y, x + pw, y + ph, color);
        graphics.drawString(font, text, x + 4, y + 3, color, true);
    }

    private static void renderOtherPlayersHandBadges(GuiGraphics graphics, Minecraft mc, float partialTick) {
        if (!hasCameraMatrix) {
            return;
        }
        Font font = mc.font;
        int w = graphics.guiWidth();
        int h = graphics.guiHeight();

        for (AbstractClientPlayer other : mc.level.players()) {
            if (other == mc.player || other.isSpectator() || !other.isAlive()) {
                continue;
            }
            if (other.distanceToSqr(mc.player) > MAX_WORLD_DISTANCE_SQ) {
                continue;
            }

            Badge main = match(other.getMainHandItem());
            Badge off = match(other.getOffhandItem());
            if (main == null && off == null) {
                continue;
            }

            double px = Mth.lerp(partialTick, other.xo, other.getX());
            double py = Mth.lerp(partialTick, other.yo, other.getY()) + 1.05;
            double pz = Mth.lerp(partialTick, other.zo, other.getZ());
            float yawRad = (float) Math.toRadians(Mth.lerp(partialTick, other.yBodyRotO, other.yBodyRot));
            double rightX = -Math.cos(yawRad) * 0.42;
            double rightZ = -Math.sin(yawRad) * 0.42;

            boolean rightMain = other.getMainArm() == HumanoidArm.RIGHT;
            if (main != null) {
                double s = rightMain ? 1.0 : -1.0;
                drawProjectedTag(graphics, font, px + rightX * s, py, pz + rightZ * s, w, h, main);
            }
            if (off != null) {
                double s = rightMain ? -1.0 : 1.0;
                drawProjectedTag(graphics, font, px + rightX * s, py, pz + rightZ * s, w, h, off);
            }
        }
    }

    private static void drawProjectedTag(GuiGraphics graphics, Font font, double wx, double wy, double wz, int w, int h, Badge badge) {
        Vector4f clip = new Vector4f(
            (float) (wx - lastCameraPos.x),
            (float) (wy - lastCameraPos.y),
            (float) (wz - lastCameraPos.z),
            1.0f
        );
        clip.mul(LAST_VIEW_PROJ);
        if (clip.w <= 0.05f) {
            return;
        }
        float ndcX = clip.x / clip.w;
        float ndcY = clip.y / clip.w;
        if (ndcX < -1.05f || ndcX > 1.05f || ndcY < -1.05f || ndcY > 1.05f) {
            return;
        }
        int sx = Math.round((ndcX * 0.5f + 0.5f) * w);
        int sy = Math.round((1.0f - (ndcY * 0.5f + 0.5f)) * h);
        int tw = font.width(badge.label());
        int x = sx - tw / 2 - 3;
        int y = sy - 6;
        int color = badge.color();

        graphics.fill(x, y, x + tw + 6, y + 11, 0xB80B0F17);
        graphics.fill(x, y, x + tw + 6, y + 1, color);
        graphics.fill(x, y + 10, x + tw + 6, y + 11, color);
        graphics.drawString(font, badge.label(), x + 3, y + 2, color, true);
    }

    public static Badge match(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        if (!stack.is(Items.TOTEM_OF_UNDYING) && !stack.is(Items.PLAYER_HEAD)) {
            return null;
        }

        StringBuilder fullText = new StringBuilder();
        fullText.append(stack.getHoverName().getString()).append(' ');

        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) {
            for (Component line : lore.lines()) {
                fullText.append(line.getString()).append(' ');
            }
        }

        String text = fullText.toString().toLowerCase(Locale.ROOT);

        if (text.contains("infinity") || text.contains("инфинити")) {
            return new Badge("INF", 0xFF38BDF8);
        }
        if (text.contains("eternity") || text.contains("этернити")) {
            return new Badge("ETR", 0xFFC084FC);
        }
        if (text.contains("stinger") || text.contains("стингер")) {
            return new Badge("STG", 0xFF4ADE80);
        }
        if (text.contains("цербер") || text.contains("cerber")) {
            return new Badge("CRB", 0xFFF87171);
        }
        if (text.contains("флеш") || text.contains("flash")) {
            return new Badge("FLS", 0xFFFACC15);
        }
        if (text.contains("армоталити") || text.contains("armotality")) {
            return new Badge("ARM", 0xFFFB923C);
        }
        if (text.contains("имморталити") || text.contains("immortality")) {
            return new Badge("IMM", 0xFFF472B6);
        }
        if (text.contains("легендарн")) {
            return new Badge("LEG", 0xFFFFB703);
        }
        if (text.contains("эпическ")) {
            return new Badge("EPC", 0xFFA855F7);
        }
        if (text.contains("обычн") && (text.contains("талисман") || text.contains("сфера"))) {
            return new Badge("CMN", 0xFFCBD5E1);
        }

        return null;
    }
}
