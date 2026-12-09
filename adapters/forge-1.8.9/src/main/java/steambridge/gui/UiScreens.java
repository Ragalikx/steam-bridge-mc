/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;

import steambridge.steam.SteamManager;
import steambridge.steam.SteamSocial;
import steambridge.ui.UiCanvas;
import steambridge.ui.UiHost;

import java.util.List;
import java.util.function.LongConsumer;

/** canvas and host glue between the shared steambridge.ui screens and this minecraft version */
final class UiScreens {
    private UiScreens() {}

    static UiCanvas canvas(FontRenderer font) {
        return new UiCanvas() {
            @Override
            public int textWidth(String text) {
                return font.getStringWidth(text);
            }

            @Override
            public void fill(int x0, int y0, int x1, int y1, int argb) {
                Gui.drawRect(x0, y0, x1, y1, argb);
            }

            @Override
            public void text(String text, int x, int y, int argb) {
                font.drawStringWithShadow(text, x, y, argb);
            }

            @Override
            public boolean image(String textureId, int x, int y, int w, int h) {
                Minecraft.getMinecraft().getTextureManager().bindTexture(new ResourceLocation(textureId));
                GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                Gui.drawModalRectWithCustomSizedTexture(x, y, 0, 0, w, h, w, h);
                return true;
            }

            @Override
            public List<String> wrap(String text, int width) {
                return font.listFormattedStringToWidth(text, width);
            }
        };
    }

    static UiHost host(GuiScreen owner, GuiScreen parent) {
        return new UiHost() {
            @Override
            public String tr(String key, Object... args) {
                return I18n.format(key, args);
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
                Minecraft.getMinecraft().displayGuiScreen(new GuiSteamFriends(owner, null, id -> onPick.accept(Long.parseLong(id))));
            }

            @Override
            public void openBanList() {
                Minecraft.getMinecraft().displayGuiScreen(new GuiSteamBanList(owner, SteamManager.getInstance().getActiveServer()));
            }

            @Override
            public void back() {
                Minecraft.getMinecraft().displayGuiScreen(parent);
            }
        };
    }
}
