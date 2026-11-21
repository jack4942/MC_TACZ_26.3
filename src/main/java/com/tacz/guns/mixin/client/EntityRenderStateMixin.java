package com.tacz.guns.mixin.client;

import com.tacz.guns.client.renderer.scope.ThermalStateAccessor;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** M102：给 EntityRenderState 加一个热源标记字段（extract 阶段写、submit 阶段读）。 */
@Mixin(EntityRenderState.class)
public abstract class EntityRenderStateMixin implements ThermalStateAccessor {
    @Unique
    private boolean tacz$heatSource;

    @Override
    public boolean tacz$isHeatSource() {
        return this.tacz$heatSource;
    }

    @Override
    public void tacz$setHeatSource(boolean heatSource) {
        this.tacz$heatSource = heatSource;
    }
}
