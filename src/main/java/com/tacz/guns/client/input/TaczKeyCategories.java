package com.tacz.guns.client.input;

import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

/**
 * M16: 26.3 replaced the string category of KeyMapping with a
 * {@code KeyMapping.Category(Identifier id)} record.
 *
 * <p>The label is {@code id.toLanguageKey("key.category")}, which for
 * {@code tacz:main} is {@code key.category.tacz.main}. All 21 language files
 * were renamed from the old {@code key.category.tacz} key accordingly, so the
 * translated category name is preserved. Register the category once from
 * {@link GunInputHandler#registerKeyMappings} via
 * {@code RegisterKeyMappingsEvent.registerCategory(...)}.
 */
public final class TaczKeyCategories {
    private TaczKeyCategories() {
    }

    public static final KeyMapping.Category TACZ = new KeyMapping.Category(
            Identifier.fromNamespaceAndPath("tacz", "main"));
}
