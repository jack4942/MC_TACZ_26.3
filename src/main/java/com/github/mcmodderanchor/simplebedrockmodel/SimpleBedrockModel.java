/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 * - ResourceLocation -> Identifier
 */
package com.github.mcmodderanchor.simplebedrockmodel;

import net.minecraft.resources.Identifier;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * M60: this class is NO LONGER an FML mod entry point.
 *
 * <p>M58 inlined the upstream SBM library into TaCZ's own source set. Keeping the
 * upstream {@code @Mod("simplebedrockmodel")} annotation made FML scan
 * {@code build/classes/java/main}, find an entry point for a mod id that has no
 * {@code [[mods]]} entry, and refuse to start the server with
 * {@code "contains mod entrypoint class ... for mod with id simplebedrockmodel,
 * which does not exist or is not in the same file"}. Compilation cannot detect
 * this: the annotation is only read at runtime.
 *
 * <p>The remaining members are pure utilities (namespace for packet ids, shared
 * logger), still used by the inlined particle/model code. The old constructor's
 * network/config registration was never actually invoked by FML in this port
 * (there is no such mod container), so removing it changes no live behaviour.
 */
public final class SimpleBedrockModel {
    /** Resource namespace for the inlined SBM packet ids; NOT an FML mod id. */
    public static final String MOD_ID = "simplebedrockmodel";
    public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

    private SimpleBedrockModel() {
    }

    public static Identifier modLoc(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
