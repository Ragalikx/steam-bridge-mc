/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.server;

/** forge 1.19.2 / 1.20.1 and neoforge 1.20.1 (META-INF/mods.toml) */
@net.minecraftforge.fml.common.Mod("steambridge_server")
public final class ForgeEntry {
    public ForgeEntry() {
        Boot.start("forge");
    }
}
