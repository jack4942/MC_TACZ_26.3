package com.tacz.guns.mixin.client;

import com.tacz.guns.client.renderer.other.ThirdPersonLayerAccessor;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * D1-2：给持物渲染状态挂一个实体 id，供 {@code ItemInHandLayer} 的提交阶段取回实体。
 *
 * <p>为什么不用 {@code ContextKey}：NeoForge 的 render data 在 extract 结束到 submit 之间
 * 已被清空（M103 实测 {@code getRenderData} 恒为 null），只能承载 extract 阶段内部消费的数据。
 */
@Mixin(ArmedEntityRenderState.class)
public class ArmedEntityRenderStateMixin implements ThirdPersonLayerAccessor {
    @Unique
    private int tacz$layerEntityId = -1;

    @Override
    public int tacz$layerEntityId() {
        return this.tacz$layerEntityId;
    }

    @Override
    public void tacz$setLayerEntityId(int entityId) {
        this.tacz$layerEntityId = entityId;
    }
}
