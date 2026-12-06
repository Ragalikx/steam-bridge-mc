/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.gui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import steambridge.steam.SteamServer;
import steambridge.steam.SteamSocial;

import java.util.List;

public class GuiSteamBanList extends Screen {
    private final Screen parent;
    private final SteamServer server;
    private String banKey = "";

    private static String banKey(List<SteamSocial.Bans.Record> bans) {
        StringBuilder key = new StringBuilder();
        for (SteamSocial.Bans.Record ban : bans) key.append(ban.getSteamId()).append(',');
        return key.toString();
    }

    public GuiSteamBanList(Screen parent, SteamServer server) {
        super(Component.translatable("steambridge.gui.banned"));
        this.parent = parent;
        this.server = server;
    }

    @Override
    protected void extractBlurredBackground(GuiGraphicsExtractor graphics) {}

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        this.addRenderableWidget(
                Button.builder(
                                Component.translatable("gui.back"),
                                b -> this.minecraft.setScreen(parent))
                        .bounds(this.width / 2 - 100, this.height - 30, 200, 20)
                        .build());

        if (server != null) {
            List<SteamSocial.Bans.Record> bans = server.getBanRecords();
            banKey = banKey(bans);
            int yStart = 40;
            for (int i = 0; i < bans.size(); i++) {
                int y = yStart + (i * 25);
                final long steamId = bans.get(i).getSteamId();
                this.addRenderableWidget(
                        Button.builder(
                                        Component.translatable("steambridge.gui.unban"),
                                        b -> {
                                            server.unbanPlayer(steamId);
                                            this.rebuildWidgets();
                                        })
                                .bounds(this.width / 2 + 50, y, 60, 20)
                                .build());
            }
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (server != null) {
            List<SteamSocial.Bans.Record> bans = server.getBanRecords();
            if (!banKey(bans).equals(banKey)) {
                this.rebuildWidgets();
            }
        }
    }

    @Override
    public void extractRenderState(
            GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTicks) {
        super.extractRenderState(g, mouseX, mouseY, partialTicks);
        g.centeredText(this.font, I18n.get("steambridge.gui.banned"), this.width / 2, 10, 0xFFFFFFFF);

        if (server != null) {
            List<SteamSocial.Bans.Record> bans = server.getBanRecords();
            int yStart = 40;

            if (bans.isEmpty()) {
                g.centeredText(
                        this.font,
                        I18n.get("steambridge.gui.no_bans"),
                        this.width / 2,
                        yStart + 10,
                        0xFFAAAAAA);
            } else {
                for (int i = 0; i < bans.size(); i++) {
                    SteamSocial.Bans.Record ban = bans.get(i);
                    int y = yStart + (i * 25);

                    String avatar =
                            SteamSocial.ProfileCache.get().getAvatarTexture(ban.getSteamId());
                    if (avatar != null && !avatar.isEmpty()) {
                        g.blit(
                                net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED,
                                Identifier.parse(avatar),
                                this.width / 2 - 170,
                                y + 2,
                                0.0F,
                                0.0F,
                                16,
                                16,
                                16,
                                16);
                    }

                    g.text(
                            this.font,
                            ban.getSteamName() + " (" + ban.getMinecraftName() + ")",
                            this.width / 2 - 150,
                            y + 6,
                            0xFFFFFFFF);
                }
            }
        }

    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(parent);
    }
}
