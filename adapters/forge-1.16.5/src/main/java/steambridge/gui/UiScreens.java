/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.ITextProperties;
import net.minecraft.util.text.Style;

import steambridge.steam.SteamManager;
import steambridge.steam.SteamSocial;
import steambridge.ui.UiCanvas;
import steambridge.ui.UiHost;

import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/** canvas and host glue between the shared steambridge.ui screens and this minecraft version */
final class UiScreens {
    private UiScreens() {}

    static UiCanvas canvas(MatrixStack g, FontRenderer font) {
        return new UiCanvas() {
            @Override
            public int textWidth(String text) {
                return font.width(text);
            }

            @Override
            public void fill(int x0, int y0, int x1, int y1, int argb) {
                AbstractGui.fill(g, x0, y0, x1, y1, argb);
            }

            @Override
            public void text(String text, int x, int y, int argb) {
                font.drawShadow(g, text, x, y, argb);
            }

            @Override
            public boolean image(String textureId, int x, int y, int w, int h) {
                Minecraft.getInstance().getTextureManager().bind(new ResourceLocation(textureId));
                RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
                AbstractGui.blit(g, x, y, 0, 0, w, h, w, h);
                return true;
            }

            @Override
            public List<String> wrap(String text, int width) {
                List<String> lines = new ArrayList<>();
                for (ITextProperties line : font.getSplitter().splitLines(text, width, Style.EMPTY))
                    lines.add(line.getString());
                return lines;
            }
        };
    }

    static UiHost host(Screen owner, Screen parent) {
        return new UiHost() {
            @Override
            public String tr(String key, Object... args) {
                return I18n.get(key, args);
            }

            @Override
            public String avatarTexture(long steamId) {
                return SteamSocial.ProfileCache.get().getAvatarTexture(steamId);
            }

            @Override
            public boolean saveDiagnostics() {
                return SteamManager.getInstance().saveDiagnostics();
            }

            @Override
            public boolean inviteFriend(long steamId) {
                return SteamManager.getInstance().inviteFriend(steamId);
            }

            @Override
            public void openFriendPicker(LongConsumer onPick) {
                Minecraft.getInstance().setScreen(new GuiSteamFriends(owner, null, id -> onPick.accept(Long.parseLong(id))));
            }

            @Override
            public void openBanList() {
                Minecraft.getInstance().setScreen(new GuiSteamBanList(owner, SteamManager.getInstance().getActiveServer()));
            }

            @Override
            public void back() {
                Minecraft.getInstance().setScreen(parent);
            }
        };
    }
}
