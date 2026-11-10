package com.tacz.guns.api.util;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.stream.JsonReader;

import java.io.IOException;
import java.io.Reader;

/**
 * Equivalence shim for 1.21.1 {@code GsonHelper.fromJson(gson, reader, type, true)}.
 *
 * <p>In 26.3 every {@code GsonHelper.fromJson} overload hard-codes
 * {@code jsonReader.setStrictness(Strictness.STRICT)} and the {@code boolean lenient}
 * parameter is gone. Simply dropping the fourth argument would silently turn the
 * lenient parsing TaCZ relies on into strict parsing, so resource packs using
 * comments, single quotes, unquoted keys or trailing commas would fail to load.
 *
 * <p>{@code JsonReader#setLenient(true)} is exactly what the old helper did and is
 * equivalent to {@code Strictness.LENIENT} in Gson 2.11; it also works on Gson 2.10
 * (where {@code Strictness} does not exist), so this intentionally avoids importing
 * the newer enum. Null/IO behaviour mirrors {@code GsonHelper}: a null result is an
 * error and {@link IOException} is wrapped in {@link JsonParseException}.
 */
public final class GsonCompat {
    private GsonCompat() {
    }

    public static <T> T fromLenientJson(Gson gson, Reader reader, Class<T> type) {
        try {
            JsonReader jsonReader = new JsonReader(reader);
            jsonReader.setLenient(true);
            T result = gson.getAdapter(type).read(jsonReader);
            if (result == null) {
                throw new JsonParseException("JSON data was null or empty");
            }
            return result;
        } catch (IOException e) {
            throw new JsonParseException(e);
        }
    }
}
