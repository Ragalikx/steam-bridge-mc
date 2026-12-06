/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import steambridge.steam.SteamServer;
import steambridge.steam.SteamSocial;

import java.io.IOException;
import java.util.List;

public class GuiSteamBanList extends GuiScreen {
    private final GuiScreen parent;
    private final SteamServer server;
    private String banKey = "";

    private static String banKey(List<SteamSocial.Bans.Record> bans) {
        StringBuilder key = new StringBuilder();
        for (SteamSocial.Bans.Record ban : bans) key.append(ban.getSteamId()).append(',');
        return key.toString();
    }
    private static final int BUTTON_BACK = 0;

    public GuiSteamBanList(GuiScreen parent, SteamServer server) {
        this.parent = parent;
        this.server = server;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        this.buttonList.clear();
        this.buttonList.add(
                GuiButtons.createCentered(
                        BUTTON_BACK,
                        this.fontRendererObj,
                        this.width / 2,
                        this.height - 30,
                        net.minecraft.client.resources.I18n.format("gui.back"),
                        100,
                        this.width - 20));
        updateBanButtons();
    }

    private void updateBanButtons() {
        this.buttonList.removeIf(b -> b.id >= 100);
        if (server != null) {
            List<SteamSocial.Bans.Record> bans = server.getBanRecords();
            banKey = banKey(bans);
            int yStart = 40;
            String unbanText = net.minecraft.client.resources.I18n.format("steambridge.gui.unban");
            for (int i = 0; i < bans.size(); i++) {
                int y = yStart + (i * 25);
                this.buttonList.add(
                        GuiButtons.createRightAligned(
                                100 + i,
                                this.fontRendererObj,
                                this.width - 8,
                                y,
                                unbanText,
                                50,
                                100));
            }
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (server != null) {
            List<SteamSocial.Bans.Record> bans = server.getBanRecords();
            if (!banKey(bans).equals(banKey)) {
                updateBanButtons();
            }
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        if (button.id == BUTTON_BACK) {
            this.mc.displayGuiScreen(parent);
        } else if (button.id >= 100) {
            int idx = button.id - 100;
            if (server != null) {
                List<SteamSocial.Bans.Record> bans = server.getBanRecords();
                if (idx < bans.size()) {
                    long steamId = bans.get(idx).getSteamId();
                    server.unbanPlayer(steamId);
                    updateBanButtons();
                }
            }
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();
        String bannedText = net.minecraft.client.resources.I18n.format("steambridge.gui.banned");
        this.drawCenteredString(this.fontRendererObj, bannedText, this.width / 2, 10, 16777215);

        if (server != null) {
            List<SteamSocial.Bans.Record> bans = server.getBanRecords();
            int yStart = 40;

            if (bans.isEmpty()) {
                this.drawCenteredString(
                        this.fontRendererObj,
                        net.minecraft.client.resources.I18n.format("steambridge.gui.no_bans"),
                        this.width / 2,
                        yStart + 10,
                        0xAAAAAA);
            } else {
                for (int i = 0; i < bans.size(); i++) {
                    SteamSocial.Bans.Record ban = bans.get(i);
                    int y = yStart + (i * 25);

                    String avatar =
                            steambridge.steam.SteamSocial.ProfileCache.get()
                                    .getAvatarTexture(ban.getSteamId());
                    if (avatar != null && !avatar.isEmpty()) {
                        this.mc
                                .getTextureManager()
                                .bindTexture(new net.minecraft.util.ResourceLocation(avatar));
                        net.minecraft.client.renderer.GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
                        net.minecraft.client.gui.Gui.drawModalRectWithCustomSizedTexture(
                                this.width / 2 - 170, y + 2, 0, 0, 16, 16, 16, 16);
                    }

                    this.drawString(
                            this.fontRendererObj,
                            ban.getSteamName() + " (" + ban.getMinecraftName() + ")",
                            this.width / 2 - 150,
                            y + 6,
                            16777215);
                }
            }
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws java.io.IOException {
        if (keyCode == 1) {
            this.mc.displayGuiScreen(parent);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }
}
