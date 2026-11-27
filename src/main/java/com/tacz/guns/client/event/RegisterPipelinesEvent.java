package com.tacz.guns.client.event;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.world.SnowStormParticle;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.model.functional.BeamRenderer;
import com.tacz.guns.client.model.functional.RangefinderImpactPredictionRender;
import com.tacz.guns.client.renderer.block.DisplayGunRenderType;
import com.tacz.guns.client.renderer.scope.ScopeClipRenderTypes;
import com.tacz.guns.client.renderer.scope.ScopeLensComposite;
import com.tacz.guns.client.renderer.scope.ScopeRenderTypes;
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
        event.registerPipeline(DisplayGunRenderType.EMISSIVE_PIPELINE);
        // 组合镜的模板管线族（写模板 / 遮罩 / 划分 / 镜身），共 3*MAX_LAYERS + 1 条
        ScopeRenderTypes.registerPipelines(event::registerPipeline);
        // M111：枪口火光（particles_add）走自建粒子管线，必须注册；
        // 同时该层已归入非 translucent 提交组，避免 OIT 取不到 pipelineSet。
        event.registerPipeline(SnowStormParticle.ADDITIVE_PARTICLE_PIPELINE);
        // M67：瞄准镜片全屏合成（core/screenquad + 自定义 GLSL 330 片元 + std140 UBO）
        event.registerPipeline(ScopeLensComposite.LENS_PIPELINE);
        // M136：开镜时的镜孔挖空（实体管线 + 逐像素圆剔除，替代 1.20.1 的模板序列）
        event.registerPipeline(ScopeClipRenderTypes.CLIP_PIPELINE);
        // M140：同一份着色器的反向语义「只保留圆内」，给分划板用（1.20.1 也是裁进眼框）
        event.registerPipeline(ScopeClipRenderTypes.INSIDE_PIPELINE);
    }
}
