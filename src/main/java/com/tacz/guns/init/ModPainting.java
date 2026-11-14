package com.tacz.guns.init;

import com.tacz.guns.GunMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.decoration.painting.PaintingVariant;

/**
 * M60: 26.3 painting variants are a datapack-driven registry
 * ({@code data/<ns>/painting_variant/<id>.json}, decoded by
 * {@code PaintingVariant.DIRECT_CODEC}). Registering one through
 * {@code DeferredRegister<PaintingVariant>} only creates an intrusive holder:
 * {@code MappedRegistry#freeze} then fails with
 * {@code "Unbound values in registry ... [tacz:blood_strike_1]"} and the server
 * refuses to load any datapack. The variant now lives in
 * {@code data/tacz/painting_variant/blood_strike_1.json}; this class only keeps
 * the key for callers that need to look it up at runtime.
 */
public final class ModPainting {
    public static final ResourceKey<PaintingVariant> BLOOD_STRIKE_1 = ResourceKey.create(
            Registries.PAINTING_VARIANT,
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "blood_strike_1")
    );

    private ModPainting() {
    }
}
