/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import com.mojang.blaze3d.matrix.MatrixStack;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TranslationTextComponent;

import steambridge.steam.SteamManager;
import steambridge.steam.SteamServer;
import steambridge.ui.BanListScreen;
import steambridge.ui.UiButton;

/** thin wrapper, the screen itself lives in steambridge.ui.BanListScreen */
public class GuiSteamBanList extends Screen {
    private final Screen parent;
    private final BanListScreen model;

    public GuiSteamBanList(Screen parent, SteamServer server) {
        super(new TranslationTextComponent("steambridge.gui.banned"));
        this.parent = parent;
        this.model =
                new BanListScreen(
                        UiScreens.host(this, parent), () -> SteamManager.getInstance().getActiveServer());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        model.resize(this.width, this.height);
        for (UiButton spec : model.buttons()) {
            Button button =
                    this.addButton(
                            new Button(
                                    spec.x,
                                    spec.y,
                                    spec.width,
                                    spec.height,
                                    new StringTextComponent(spec.label),
                                    b -> model.press(spec.id)));
            button.active = spec.active;
        }
    }

    private void rebuild() {
        this.init(this.minecraft, this.width, this.height);
    }

    @Override
    public void tick() {
        super.tick();
        if (model.tick()) rebuild();
    }

    @Override
    public void render(MatrixStack g, int mouseX, int mouseY, float partialTicks) {
        this.renderBackground(g);
        model.drawBackground(UiScreens.canvas(g, this.font));
        super.render(g, mouseX, mouseY, partialTicks);
        model.drawForeground(UiScreens.canvas(g, this.font), mouseX, mouseY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        model.scroll(scrollY);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int mouseButton) {
        if (super.mouseClicked(mouseX, mouseY, mouseButton)) return true;
        if (mouseButton != 0 || !model.click(mouseX, mouseY)) return false;
        rebuild();
        return true;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }
}
