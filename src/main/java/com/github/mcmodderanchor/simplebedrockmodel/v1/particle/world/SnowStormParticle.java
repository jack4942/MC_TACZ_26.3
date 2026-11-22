/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port (M77):
 *   - TextureSheetParticle (removed in 26.2) -> SingleQuadParticle +
 *     two-phase extract(QuadParticleRenderState, Camera, float)
 *   - custom MolangWorldParticleRenderType state shards -> SingleQuadParticle.Layer
 *   - Sodium / Embeddium vertex writers are not ported
 *
 * Kept to the subset the TaCZ gunpack actually uses: rotate_xyz billboards,
 * flipbook UV, tinting gradients, linear drag, fade by lifetime. Collision,
 * block expiration and FOV-compensated motion maps are intentionally omitted.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.world;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.ParticleDescription;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.ParticleEffectDefinition;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleEmitterInstance;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleInstance;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.data.AtlasIds;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;

/** SBM 世界空间粒子（26.3 提交式版本）。 */
public class SnowStormParticle extends SingleQuadParticle {
    /** M77 dev：真正被投递进原版 ParticleEngine 的世界粒子数。 */
    public static int devSpawned;

    /**
     * M111：{@link Layer} 的第二个参数是 <b>TextureManager 里的贴图 id</b>，不是 atlas id。
     *
     * <p>26.3 里 atlas 有两套 id：{@code AtlasIds.PARTICLES}（"minecraft:particles"，用于
     * {@code AtlasManager#getAtlasOrThrow}）和 {@code TextureAtlas.LOCATION_PARTICLES}
     * （"minecraft:textures/atlas/particles.png"，用于 TextureManager）。原先这里传的是前者，
     * {@code QuadParticleFeatureRenderer#prepareGroup} 会拿它去 TextureManager 加载
     * {@code assets/minecraft/particles} —— 那是个目录，于是每次首帧报
     * {@code FileSystemException: /assets/minecraft/particles: is a directory}，
     * 粒子只剩 missing texture。vanilla 的 {@code Layer.TRANSLUCENT} 用的正是
     * {@code LOCATION_PARTICLES}。</p>
     */
    @SuppressWarnings("deprecation") // LOCATION_PARTICLES 被标 deprecated，但 vanilla 自身仍这样用
    private static final Layer TRANSLUCENT_PARTICLE_LAYER = new Layer(
            true, TextureAtlas.LOCATION_PARTICLES,
            RenderPipelines.TRANSLUCENT_PARTICLE, RenderPipelines.OIT_PARTICLE);

    /**
     * M78：26.3 的 vanilla RenderPipelines 没有加法粒子管线，自己按 PARTICLE_SNIPPET
     * 的结构建一条，只把混合方程换成上游 `particles_add` 用的 `SRC_ALPHA, ONE`
     * （等于 {@link BlendFunction#LIGHTNING}），深度写关闭。
     *
     * <p>M111：这条管线必须经 {@code RegisterRenderPipelinesEvent#registerPipeline} 注册，
     * 否则 {@code RenderSystem.getCompiledPipeline} 会抛
     * {@code Failed to find or load pipeline tacz:pipeline/particle_additive}
     * —— 原先只 build 没注册，属于「第一次开火才会暴露」的路径。注册点在
     * {@code com.tacz.guns.client.event.RegisterPipelinesEvent}。</p>
     */
    public static final RenderPipeline ADDITIVE_PARTICLE_PIPELINE = RenderPipeline.builder(
                    RenderPipeline.builder()
                            .withBindGroupLayout(BindGroupLayouts.GLOBALS)
                            .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                            .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                            .withBindGroupLayout(BindGroupLayouts.FOG)
                            .withBindGroupLayout(BindGroupLayouts.SAMPLER0_SAMPLER2)
                            .withVertexShader("core/particle")
                            .withFragmentShader("core/particle")
                            .withVertexBinding(0, DefaultVertexFormat.PARTICLE)
                            .withPrimitiveTopology(PrimitiveTopology.QUADS)
                            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
                            // GREATER_THAN_OR_EQUAL = 与 vanilla 相同的深度比较；false = 不写深度。
                            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                            .withCull(false)
                            .buildSnippet())
            .withLocation(Identifier.fromNamespaceAndPath("tacz", "pipeline/particle_additive"))
            .build();

    /**
     * M111：加法层必须是 {@code translucent = false}。
     *
     * <p>26.3 的 {@code QuadParticleFeatureRenderer#drawLayers} 对
     * {@code translucent = true} 的层一律走 OIT（order-independent transparency）三段式，
     * 并通过 {@code layer.oitPipelineSet()} 取管线；该字段只在四参构造器里给，
     * 三参构造器恒为 {@code null}，于是首帧抛
     * {@code IllegalStateException: OIT pipeline set for particle layer not specified}
     * —— 正是「拿出枪一射击就闪退」的崩点（枪口火光用的是 material=particles_add）。</p>
     *
     * <p>OIT 的 accumulate / transmittance 两段是按 `over` 混合推导的，加法混合塞进去会变味，
     * 所以这里不补 OIT 管线集，而是把该层归到「不透明粒子」提交组：那一组用
     * {@code layer.pipeline()} 直接画，正合自定义加法管线（深度测仍开、深度写已关）。</p>
     */
    private static final Layer ADDITIVE_PARTICLE_LAYER = new Layer(
            false, TextureAtlas.LOCATION_PARTICLES, ADDITIVE_PARTICLE_PIPELINE);

    private final ParticleInstance data;
    private final ParticleEmitterInstance emitter;
    private final ParticleDescription.Material material;

    public SnowStormParticle(ClientLevel level, ParticleInstance particleData,
                             ParticleEffectDefinition definition, ParticleEmitterInstance emitter) {
        super(level, particleData.x, particleData.y, particleData.z, resolveSprite(definition));
        this.data = particleData;
        this.emitter = emitter;
        this.material = definition.getDescription().getMaterial();

        // blocks/second -> blocks/tick（ParticleInstance 的速度单位是秒）
        this.xd = particleData.vx / 20.0F;
        this.yd = particleData.vy / 20.0F;
        this.zd = particleData.vz / 20.0F;
        this.rCol = particleData.r;
        this.gCol = particleData.g;
        this.bCol = particleData.b;
        this.alpha = particleData.a;
        this.lifetime = Math.max(1, (int) (particleData.maxLifetime * 20.0F));
        this.gravity = 0.0F;
        this.friction = 1.0F;
        // SBM 自己按 motion 组件推进；不要让原版碰撞层再改一次速度。
        this.hasPhysics = false;
        this.quadSize = 1.0F;
        devSpawned++;
    }

    private static TextureAtlasSprite resolveSprite(ParticleEffectDefinition definition) {
        Minecraft mc = Minecraft.getInstance();
        Identifier id = definition.getDescription().getTexture();
        return mc.getAtlasManager().getAtlasOrThrow(AtlasIds.PARTICLES).getSprite(id);
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        this.oRoll = this.roll;

        float dt = 1.0F / 20.0F;
        float savedX = data.x, savedY = data.y, savedZ = data.z;
        emitter.updateSingleParticle(data, dt);
        // 位置由 Particle 自己的 move() 推进；把 emitter 算出的局部坐标还回去，
        // 避免 molang 表达式读到被世界坐标污染的值（与 1.21.1 实现一致）。
        data.x = savedX;
        data.y = savedY;
        data.z = savedZ;

        this.xd = data.vx / 20.0F;
        this.yd = data.vy / 20.0F;
        this.zd = data.vz / 20.0F;
        this.move(this.xd, this.yd, this.zd);
        data.vx = (float) this.xd * 20.0F;
        data.vy = (float) this.yd * 20.0F;
        data.vz = (float) this.zd * 20.0F;
        data.x = (float) this.x;
        data.y = (float) this.y;
        data.z = (float) this.z;

        this.roll = (float) Math.toRadians(data.rotation);
        this.rCol = data.r;
        this.gCol = data.g;
        this.bCol = data.b;
        this.alpha = data.a;

        if (!data.alive) {
            emitter.fireParticleExpirationEvents(data);
            this.remove();
        }
        this.age++;
    }

    @Override
    protected Layer getLayer() {
        return switch (material) {
            case PARTICLES_ADD, ENERGY_SWIRL, PARTICLES_EMISSIVE -> ADDITIVE_PARTICLE_LAYER;
            default -> TRANSLUCENT_PARTICLE_LAYER;
        };
    }

    @Override
    public float getQuadSize(float partialTick) {
        return data.width * data.spawnScale;
    }

    @Override
    protected float getU0() {
        return data.u0;
    }

    @Override
    protected float getU1() {
        return data.u1;
    }

    @Override
    protected float getV0() {
        return data.v0;
    }

    @Override
    protected float getV1() {
        return data.v1;
    }

    /**
     * 26.3 两阶段：不再直接写 VertexConsumer，而是把这一帧的四边形写进
     * {@link QuadParticleRenderState}，由引擎按 Layer 合批提交。
     */
    @Override
    public void extract(QuadParticleRenderState state, Camera camera, float partialTick) {
        Quaternionf rotation = new Quaternionf();
        // ROTATE_XYZ 是枪包里唯一用到的模式；roll 由自旋写入。
        getFacingCameraMode().setRotation(rotation, camera, partialTick);
        if (this.roll != 0.0F) {
            rotation.rotateZ(Mth.lerp(partialTick, this.oRoll, this.roll));
        }
        var camPos = camera.position();
        float x = (float) (Mth.lerp(partialTick, this.xo, this.x) - camPos.x());
        float y = (float) (Mth.lerp(partialTick, this.yo, this.y) - camPos.y());
        float z = (float) (Mth.lerp(partialTick, this.zo, this.z) - camPos.z());

        state.add(getLayer(), x, y, z, rotation.x, rotation.y, rotation.z, rotation.w,
                getQuadSize(partialTick), data.u0, data.u1, data.v0, data.v1,
                ARGB.colorFromFloat(this.alpha, this.rCol, this.gCol, this.bCol),
                getLightCoords(partialTick));
    }

    /** 保留一个 pose 重载以便复用 26.3 的粒子工具（当前实现不需要顶点级变换）。 */
    public void extractLegacy(PoseStack pose, QuadParticleRenderState state, Camera camera, float partialTick) {
        extract(state, camera, partialTick);
    }

    public static void clearCache() {
        // 26.3 的 Layer 是静态常量，不再需要按纹理清缓存；保留方法兼容旧调用方。
    }
}
