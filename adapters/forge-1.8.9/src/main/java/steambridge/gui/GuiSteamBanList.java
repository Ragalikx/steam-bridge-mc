/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

import steambridge.steam.SteamManager;
import steambridge.steam.SteamServer;
import steambridge.ui.BanListScreen;
import steambridge.ui.UiButton;

import java.io.IOException;

/** thin wrapper, the screen itself lives in steambridge.ui.BanListScreen */
public class GuiSteamBanList extends GuiScreen {
    private final GuiScreen parent;
    private final BanListScreen model;

    public GuiSteamBanList(GuiScreen parent, SteamServer server) {
        this.parent = parent;
        this.model =
                new BanListScreen(
                        UiScreens.host(this, parent), () -> SteamManager.getInstance().getActiveServer());
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        model.resize(this.width, this.height);
        this.buttonList.clear();
        for (UiButton spec : model.buttons()) {
            GuiButton button = new GuiButton(spec.id, spec.x, spec.y, spec.width, spec.height, spec.label);
            button.enabled = spec.active;
            this.buttonList.add(button);
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        model.press(button.id);
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        if (model.tick()) initGui();
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = org.lwjgl.input.Mouse.getEventDWheel();
        if (wheel != 0) model.scroll(wheel);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (mouseButton == 0 && model.click(mouseX, mouseY)) initGui();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();
        model.drawBackground(UiScreens.canvas(this.fontRendererObj));
        super.drawScreen(mouseX, mouseY, partialTicks);
        model.drawForeground(UiScreens.canvas(this.fontRendererObj), mouseX, mouseY);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == 1) {
            this.mc.displayGuiScreen(parent);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }
}
