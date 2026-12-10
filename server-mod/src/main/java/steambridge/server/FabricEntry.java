/*
 * Copyright (c) 2026 Ragalikx
 * MIT License - see the LICENSE file in the repository root.
 * If you use this code, please credit the author.
 */
package steambridge.server;

/** fabric: environment is server in fabric.mod.json */
public final class FabricEntry implements net.fabricmc.api.DedicatedServerModInitializer {
    @Override
    public void onInitializeServer() {
        Boot.start("fabric");
    }
}
