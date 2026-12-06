/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiDisconnected;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ChatComponentText;

import steambridge.steam.SteamClient;

public class GuiSteamConnecting extends GuiScreen {

    private final GuiScreen previousGuiScreen;
    private final SteamClient client;

    public GuiSteamConnecting(GuiScreen parent, SteamClient client) {
        this.previousGuiScreen = parent;
        this.client = client;
    }

    @Override
    public void initGui() {
        this.buttonList.clear();
        this.buttonList.add(
                GuiButtons.createCentered(
                        0,
                        this.fontRendererObj,
                        this.width / 2,
                        this.height / 4 + 120 + 12,
                        I18n.format("gui.cancel"),
                        100,
                        this.width - 20));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0) {
            if (client != null) client.disconnect();
            this.mc.displayGuiScreen(buildServerListScreen());
        }
    }

    /**
     * Vanilla GuiConnecting pumps NetworkManager here every frame. 1.7.10 will never process login
     * replies without this.
     */
    @Override
    public void updateScreen() {
        if (client != null) {
            client.tickNetwork();
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();

        if (client != null) {
            // Keep pumping while the connecting GUI is drawn (updateScreen may be skipped
            // on some forks; draw is always called while this screen is open).
            client.tickNetwork();

            this.drawCenteredString(
                    this.fontRendererObj,
                    client.getStatusMsg(),
                    this.width / 2,
                    this.height / 2 - 50,
                    0xFFFFFF);

            SteamClient.State state = client.getState();
            if (state == SteamClient.State.FAILED) {
                this.mc.displayGuiScreen(
                        new GuiDisconnected(
                                buildServerListScreen(),
                                "connect.failed",
                                new ChatComponentText(client.getStatusMsg())));
            }
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    /**
     * Returns the previous screen if it is a server list, or a fresh {@link GuiMultiplayer} to
     * avoid landing on a dead DirectConnect screen.
     */
    private GuiScreen buildServerListScreen() {
        if (previousGuiScreen instanceof GuiMultiplayer) {
            return previousGuiScreen;
        }
        return new GuiMultiplayer(new GuiMainMenu());
    }

    @Override
    protected void keyTyped(char character, int key) {
        if (key == 1) {
            if (client != null) client.disconnect();
            this.mc.displayGuiScreen(buildServerListScreen());
        } else super.keyTyped(character, key);
    }
}
