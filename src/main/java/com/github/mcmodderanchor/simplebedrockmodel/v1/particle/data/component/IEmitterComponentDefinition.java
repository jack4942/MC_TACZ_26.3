/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component;

/**
 * 发射器组件定义接口。定义层组件来自 JSON 反序列化，存放于 {@code EmitterPreset}，不可变。
 *
 * @see IEmitterComponent 运行时接口
 */
public interface IEmitterComponentDefinition extends IComponent {
    /**
     * 是否需要每帧调用运行时的 {@link IEmitterComponent#update}。
     * 在 Preset 构建时调用一次。
     */
    default boolean requireUpdate() { return false; }

    /**
     * 创建此定义组件的运行时实例。
     * <p>
     * 无状态组件（如 {@code EmitterShape}）可返回 {@code this}（需同时实现 {@link IEmitterComponent}）。
     * 有状态组件必须返回独立的 Runtime 实例。
     */
    default IEmitterComponent createRuntime() {
        return (IEmitterComponent) this;
    }

    /** 排序优先级，值越小越先执行。默认 1000。 */
    @Override
    default int order() { return 1000; }
}
