package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.model.functional.BeamRenderer;
import com.tacz.guns.client.model.functional.RangefinderImpactPredictionRender;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

/**
 * 26.2 渲染重写后，自定义渲染必须先把 {@code RenderPipeline} 注册进引擎，
 * 再由 {@code RenderType.create(name, RenderSetup.builder(pipeline)...)} 造类型。
 *
 * <p>旧版是把 {@code RenderStateShard} 直接塞进 {@code RenderType.CompositeState}，
 * 那条路径已整类移除，所以自建管线只能在这里注册。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class RegisterPipelinesEvent {

    private RegisterPipelinesEvent() {
    }

    @SubscribeEvent
    public static void onRegisterRenderPipelines(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(BeamRenderer.LASER_BEAM_PIPELINE);
        event.registerPipeline(RangefinderImpactPredictionRender.BOX_PIPELINE);
    }
}
