/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.server;

/** neoforge 1.20.5 and newer (META-INF/neoforge.mods.toml) */
@net.neoforged.fml.common.Mod("steambridge_server")
public final class NeoForgeEntry {
    public NeoForgeEntry() {
        Boot.start("neoforge");
    }
}
