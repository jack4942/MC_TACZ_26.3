package com.tacz.guns.client.renderer.other;

/**
 * D1-2：把「本帧渲染的是哪个实体」带进 {@code ArmedEntityRenderState}。
 *
 * <p>M61 曾用 NeoForge 的 {@code ContextKey} 扩展槽把实体写进 render state，但那条数据
 * 在 extract 结束后会被清空（实测 layer submit 阶段读到的始终是 null），不能用于提交阶段。
 * 这里改为在 {@code ArmedEntityRenderState} 上挂一个 {@code @Unique} 的实体 id，
 * 提交阶段再用 {@code ClientLevel#getEntity(int)} 取回，既不长期持有实体引用，也不跨帧残留。
 */
public interface ThirdPersonLayerAccessor {
    int tacz$layerEntityId();

    void tacz$setLayerEntityId(int entityId);
}
