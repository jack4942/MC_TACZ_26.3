/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port (M76/M77):
 *   - MultiBufferSource -> BedrockRenderContext / SubmitNodeCollector
 *   - world-space delivery restored in M77 through the 26.3 SnowStormParticle
 *     (SingleQuadParticle + two-phase extract(QuadParticleRenderState, ...)).
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.firstperson;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.ParticleEffectDefinition;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render.CameraStateCache;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render.ParticleRenderer;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.world.SnowStormParticle;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleEmitterInstance;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleInstance;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleMolangEnvironment;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Matrix4f;

import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.List;

/** 第一人称粒子系统管理器（26.3 版）。局部空间粒子随模型空间渲染。 */
@OnlyIn(Dist.CLIENT)
public class FirstPersonParticleSystem {
    private final List<ParticleEmitterInstance> mainEmitters = new ArrayList<>();
    private final List<ParticleEmitterInstance> offEmitters = new ArrayList<>();
    private final ParticleMolangEnvironment molang = new ParticleMolangEnvironment();

    private double prevCamX, prevCamY, prevCamZ;
    private float cameraVx, cameraVy, cameraVz;
    private boolean hasPrevCam = false;

    /** M77 dev：第一人称发射器投递到原版 ParticleEngine 的世界粒子数量。 */
    public static int devWorldParticles;

    private List<ParticleEmitterInstance> emittersFor(InteractionHand hand) {
        return hand == InteractionHand.OFF_HAND ? offEmitters : mainEmitters;
    }

    public ParticleEmitterInstance addEmitter(ParticleEffectDefinition definition) {
        return addEmitter(definition, InteractionHand.MAIN_HAND);
    }

    public ParticleEmitterInstance addEmitter(ParticleEffectDefinition definition, InteractionHand hand) {
        ParticleEmitterInstance emitter = new ParticleEmitterInstance(definition, molang);
        emitter.setFovCompensatedWorldParticles(true);
        emitter.enableFPMode();
        emitter.setWorldSpaceParticleCallback(particle -> {
            devWorldParticles++;
            deliverWorldSpaceParticle(particle, emitter);
        });
        emittersFor(hand).add(emitter);
        return emitter;
    }

    /**
     * 将世界空间粒子投递到原版 ParticleEngine（M77 恢复）。
     * 第一人称粒子坐标在「以摄像机为原点的世界对齐空间」中，需叠加摄像机世界位置；
     * {@code emitter_local_space.velocity=true} 时还要叠加摄像机速度。
     */
    private void deliverWorldSpaceParticle(ParticleInstance particle, ParticleEmitterInstance emitter) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.particleEngine == null) {
            return;
        }
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 camPos = camera.position();
        particle.x += (float) camPos.x;
        particle.y += (float) camPos.y;
        particle.z += (float) camPos.z;
        if (emitter.isLocalVelocity()) {
            particle.vx += cameraVx;
            particle.vy += cameraVy;
            particle.vz += cameraVz;
        }
        mc.particleEngine.add(new SnowStormParticle(mc.level, particle, emitter.getDefinition(), emitter));
    }

    public void tick(float dt) {
        updateCameraVelocity(dt);
        if (hasPrevCam && dt > 0) {
            float dx = cameraVx * dt;
            float dy = cameraVy * dt;
            float dz = cameraVz * dt;
            applyViewerOffset(mainEmitters, dx, dy, dz);
            applyViewerOffset(offEmitters, dx, dy, dz);
        }
        tickEmitters(mainEmitters, dt);
        tickEmitters(offEmitters, dt);
    }

    private static void applyViewerOffset(List<ParticleEmitterInstance> emitters, float dx, float dy, float dz) {
        for (ParticleEmitterInstance emitter : emitters) {
            emitter.applyViewerOffset(dx, dy, dz);
        }
    }

    private static void tickEmitters(List<ParticleEmitterInstance> emitters, float dt) {
        for (int i = emitters.size() - 1; i >= 0; i--) {
            ParticleEmitterInstance emitter = emitters.get(i);
            emitter.tick(dt);
            if (emitter.isFinished()) {
                emitters.remove(i);
            }
        }
    }

    private void updateCameraVelocity(float dt) {
        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer.mainCamera();
        Vec3 camPos = camera.position();
        if (hasPrevCam && dt > 0) {
            cameraVx = (float) ((camPos.x - prevCamX) / dt);
            cameraVy = (float) ((camPos.y - prevCamY) / dt);
            cameraVz = (float) ((camPos.z - prevCamZ) / dt);
        } else {
            cameraVx = cameraVy = cameraVz = 0;
        }
        prevCamX = camPos.x;
        prevCamY = camPos.y;
        prevCamZ = camPos.z;
        hasPrevCam = true;
    }

    public void render(InteractionHand hand, PoseStack poseStack, BedrockRenderContext context,
                       float partialTick, float cameraPitch, float cameraRoll, @Nullable Matrix4f cameraRotation) {
        for (ParticleEmitterInstance emitter : emittersFor(hand)) {
            ParticleRenderer.render(emitter, context, partialTick, cameraPitch, cameraRoll, cameraRotation);
        }
    }

    public void clear() {
        discardEmitters();
        hasPrevCam = false;
    }

    public void stopEmitters(InteractionHand hand) {
        for (ParticleEmitterInstance emitter : emittersFor(hand)) {
            emitter.setRemoved(true);
        }
    }

    public void discardEmitters(InteractionHand hand) {
        List<ParticleEmitterInstance> emitters = emittersFor(hand);
        for (ParticleEmitterInstance emitter : emitters) {
            emitter.discard();
        }
        emitters.clear();
    }

    public void discardEmitters() {
        discardEmitters(InteractionHand.MAIN_HAND);
        discardEmitters(InteractionHand.OFF_HAND);
    }

    public int getParticleCount() {
        int count = 0;
        for (ParticleEmitterInstance emitter : mainEmitters) {
            count += emitter.getParticles().size();
        }
        for (ParticleEmitterInstance emitter : offEmitters) {
            count += emitter.getParticles().size();
        }
        return count;
    }

    public int getEmitterCount() {
        return mainEmitters.size() + offEmitters.size();
    }

    public List<ParticleEmitterInstance> getEmitters() {
        List<ParticleEmitterInstance> all = new ArrayList<>(mainEmitters.size() + offEmitters.size());
        all.addAll(mainEmitters);
        all.addAll(offEmitters);
        return all;
    }

    public ParticleMolangEnvironment getMolangEnvironment() {
        return molang;
    }

    /** 与 SBM 一致的相机 roll 来源，避免在渲染器里重复计算。 */
    public static float cameraRollRadians() {
        return CameraStateCache.getCameraRollRadians();
    }
}
