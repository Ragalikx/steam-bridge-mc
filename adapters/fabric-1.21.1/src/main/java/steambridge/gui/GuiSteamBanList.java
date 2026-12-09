/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import steambridge.steam.SteamManager;
import steambridge.steam.SteamServer;
import steambridge.ui.BanListScreen;
import steambridge.ui.UiButton;

/** thin wrapper, the screen itself lives in steambridge.ui.BanListScreen */
public class GuiSteamBanList extends Screen {
    private final Screen parent;
    private final BanListScreen model;

    public GuiSteamBanList(Screen parent, SteamServer server) {
        super(Component.translatable("steambridge.gui.banned"));
        this.parent = parent;
        this.model =
                new BanListScreen(
                        UiScreens.host(this, parent), () -> SteamManager.getInstance().getActiveServer());
    }

    @Override
    protected void renderBlurredBackground(float partialTick) {}

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        model.resize(this.width, this.height);
        for (UiButton spec : model.buttons()) {
            Button button =
                    this.addRenderableWidget(
                            Button.builder(Component.literal(spec.label), b -> model.press(spec.id))
                                    .bounds(spec.x, spec.y, spec.width, spec.height)
                                    .build());
            button.active = spec.active;
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (model.tick()) this.rebuildWidgets();
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTicks) {
        super.renderBackground(g, mouseX, mouseY, partialTicks);
        model.drawBackground(UiScreens.canvas(g, this.font));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTicks) {
        super.render(g, mouseX, mouseY, partialTicks);
        model.drawForeground(UiScreens.canvas(g, this.font), mouseX, mouseY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        model.scroll(scrollY);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int mouseButton) {
        if (super.mouseClicked(mouseX, mouseY, mouseButton)) return true;
        if (mouseButton != 0 || !model.click(mouseX, mouseY)) return false;
        this.rebuildWidgets();
        return true;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }
}
