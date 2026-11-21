package com.tacz.guns.client.renderer.scope;

/**
 * M102：挂在 {@code EntityRenderState} 上的热源标记访问器。
 *
 * <p>26.3 把实体渲染拆成 extract / submit 两阶段：submit 阶段只有 {@code EntityRenderState}、
 * 拿不到真正的 {@code Entity}；而热源判定（{@code ThermalImagingHelper.isHeatSource}）需要实体对象。
 * 因此由 mixin 在 extract 阶段判定后，把结果写进 renderState 的这个扩展字段，
 * submit 阶段再读回，决定要不要把该实体的几何转发进热成像 target。
 */
public interface ThermalStateAccessor {
    boolean tacz$isHeatSource();

    void tacz$setHeatSource(boolean heatSource);
}
