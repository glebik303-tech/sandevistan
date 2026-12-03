package com.sandevistan.client;

import com.sandevistan.Abilities;
import com.sandevistan.SandevistanMod;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public class SandevistanClient implements ClientModInitializer {
    private static boolean installed;
    private static int kills;
    private static final int[] cd = new int[4];
    private static int ultActive;
    private static final KeyBinding[] keys = new KeyBinding[5];

    @Override
    public void onInitializeClient() {
        int[] codes = {GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_R};
        for (int i = 0; i < 5; i++) {
            keys[i] = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.sandevistan.ability" + (i + 1), InputUtil.Type.KEYSYM, codes[i], "key.categories.sandevistan"));
        }

        ClientPlayNetworking.registerGlobalReceiver(SandevistanMod.SYNC_PACKET, (client, handler, buf, sender) -> {
            boolean inst = buf.readBoolean();
            int k = buf.readInt();
            int[] c = new int[4];
            for (int i = 0; i < 4; i++) c[i] = buf.readInt();
            int u = buf.readInt();
            client.execute(() -> {
                installed = inst;
                kills = k;
                System.arraycopy(c, 0, cd, 0, 4);
                ultActive = u;
            });
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            for (int i = 0; i < 5; i++) {
                while (keys[i].wasPressed()) {
                    PacketByteBuf b = PacketByteBufs.create();
                    b.writeInt(i);
                    ClientPlayNetworking.send(SandevistanMod.ABILITY_PACKET, b);
                }
            }
            for (int i = 0; i < 4; i++) if (cd[i] > 0) cd[i]--;
            if (ultActive > 0) ultActive--;
        });

        HudRenderCallback.EVENT.register(SandevistanClient::render);
    }

    private static void render(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!installed || mc.player == null || mc.options.hudHidden) return;

        int h = ctx.getScaledWindowHeight();
        int x0 = 10;
        long t = System.currentTimeMillis();
        boolean full = kills >= Abilities.MAX_KILLS;

        // --- шкала убийств ---
        ctx.drawTextWithShadow(mc.textRenderer, Text.translatable("hud.sandevistan.kills").getString()
                + "  " + kills + "/" + Abilities.MAX_KILLS, x0, h - 66, full ? 0xFFFFD21F : 0xFFCCCCCC);
        for (int i = 0; i < Abilities.MAX_KILLS; i++) {
            int sx = x0 + i * 26;
            int color = i < kills ? (full && (t / 250) % 2 == 0 ? 0xFFFFF27A : 0xFFFFD21F) : 0xAA222222;
            ctx.fill(sx, h - 54, sx + 24, h - 47, 0xFF000000);
            ctx.fill(sx + 1, h - 53, sx + 23, h - 48, color);
        }

        // --- слоты способностей ---
        for (int i = 0; i < 5; i++) {
            int sx = x0 + i * 26, sy = h - 42, size = 24;
            boolean ult = i == 4;
            int border = ult ? (full ? 0xFFFFD21F : 0xFF555555) : 0xFF888888;
            ctx.fill(sx, sy, sx + size, sy + size, border);
            ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, 0xDD101010);

            String key = keys[i].getBoundKeyLocalizedText().getString();
            ctx.drawTextWithShadow(mc.textRenderer, key, sx + 3, sy + 3, 0xFFFFFFFF);

            if (!ult && cd[i] > 0) {
                int fh = (int) ((size - 2) * (cd[i] / (float) Abilities.COOLDOWN[i]));
                ctx.fill(sx + 1, sy + size - 1 - fh, sx + size - 1, sy + size - 1, 0xAAFF3030);
                ctx.drawTextWithShadow(mc.textRenderer, String.valueOf((cd[i] + 19) / 20), sx + 3, sy + 14, 0xFFFFFFFF);
            } else if (ult) {
                if (ultActive > 0) {
                    ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, 0xAA3AA0FF);
                    ctx.drawTextWithShadow(mc.textRenderer, String.valueOf((ultActive + 19) / 20), sx + 3, sy + 14, 0xFFFFFFFF);
                } else if (full) {
                    ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, (t / 250) % 2 == 0 ? 0x66FFD21F : 0x33FFD21F);
                    ctx.drawTextWithShadow(mc.textRenderer, "!", sx + 10, sy + 14, 0xFFFFD21F);
                } else {
                    ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, 0xBB000000);
                    ctx.drawTextWithShadow(mc.textRenderer, "\u2715", sx + 8, sy + 14, 0xFF777777);
                }
            }
        }
    }
}
