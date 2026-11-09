/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batch1.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.exclusion;

import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;

public class NullAdapter<T> extends TypeAdapter<T> {
    @Override
    public void write(JsonWriter out, T value) throws IOException {
        out.nullValue(); // 序列化时直接输出 null
    }

    @Override
    public T read(JsonReader in) throws IOException {
        // 跳过整个 JSON 值，然后返回 null
        in.skipValue();
        return null;
    }
}
