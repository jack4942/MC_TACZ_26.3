package com.tacz.guns.client.model.bedrock;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * M91 dev：顶点探针。第一人称与第三人称各采 3 个顶点，用来判断顶点是否被矩阵压平。
 *
 * <p>两种立方体实现（{@link BedrockCubeBox} / {@link BedrockCubePerFace}）都调这里，
 * 避免探针只覆盖其中一种。
 */
public final class VertexProbe {
    public static String tag = "";
    public static String renderTypeDesc = "";
    public static final java.util.concurrent.atomic.AtomicBoolean tpSubmitLogged2 =
            new java.util.concurrent.atomic.AtomicBoolean();
    public static final java.util.concurrent.atomic.AtomicBoolean tpSubmitLogged =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static final Map<String, Integer> COUNTS = new HashMap<>();
    public static final List<String> SAMPLES = new ArrayList<>();

    private VertexProbe() {
    }

    public static boolean active() {
        // 只管枪体本身：第三人称里炮壳/枪焰也在同一个上下文里提交，靠贴图区分。
        boolean gunOnly = "TP".equals(tag) && !renderTypeDesc.contains("/gun/");
        return Boolean.getBoolean("tacz.dev.vertexProbe") && !tag.isEmpty() && !gunOnly
                && COUNTS.getOrDefault(tag, 0) < 3;
    }

    public static void record(Matrix4f matrix, Vector4f world, float x, float y, float z, float u, float v) {
        COUNTS.merge(tag, 1, Integer::sum);
        Vector3f sc = matrix.getScale(new Vector3f());
        Vector3f tr = matrix.getTranslation(new Vector3f());
        SAMPLES.add(String.format("%s local=(%.3f,%.3f,%.3f) world=(%.2f,%.2f,%.2f) uv=(%.2f,%.2f) "
                        + "mScale=(%.3f,%.3f,%.3f) mPos=(%.2f,%.2f,%.2f)",
                tag, x, y, z, world.x, world.y, world.z, u, v, sc.x, sc.y, sc.z, tr.x, tr.y, tr.z));
    }
}
