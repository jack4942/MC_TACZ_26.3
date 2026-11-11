package com.tacz.guns.client.particle;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.compat.sable.SableCompat;
import com.tacz.guns.init.ModBlocks;
import com.tacz.guns.particles.BulletHoleOption;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.NotNull;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Author: Forked from MrCrayfish, continued by Timeless devs
 */
public class BulletHoleParticle extends SingleQuadParticle {
    private final Direction direction;
    private final BlockPos pos;
    private final SableCompat.BulletHoleAttachment subLevelAttachment;
    private int uOffset;
    private int vOffset;
    private float textureDensity;
    private boolean validAttachment = true;

    public BulletHoleParticle(ClientLevel world, double x, double y, double z, Direction direction, BlockPos pos, String ammoId, String gunId, String gunDisplayId, boolean incendiary) {
        // 26.3 的 SingleQuadParticle 要求构造时就给出贴图精灵（旧的 setSprite(pos) 后置赋值不再成立）
        super(world, x, y, z, resolveSprite(pos));
        this.direction = direction;
        this.pos = pos;
        this.subLevelAttachment = SableCompat.attachBulletHole(world, pos, new Vec3(x, y, z));
        if (this.subLevelAttachment != null) {
            Vec3 worldPosition = this.subLevelAttachment.worldPosition();
            this.x = worldPosition.x;
            this.y = worldPosition.y;
            this.z = worldPosition.z;
            this.xo = this.x;
            this.yo = this.y;
            this.zo = this.z;
        }
        this.lifetime = this.getLifetimeFromConfig(world);
        this.hasPhysics = false;
        this.gravity = 0.0F;
        this.quadSize = 0.05F;

        BlockState state = world.getBlockState(pos);
        if (state.is(ModBlocks.TARGET.get()) || shouldRemove() || !isBulletHoleEnabled(ammoId, gunId, gunDisplayId)) {
            this.validAttachment = false;
            this.lifetime = 1;
            this.alpha = 0.0F;
        }
        TimelessAPI.getGunDisplay(Identifier.parse(gunDisplayId), Identifier.parse(gunId)).ifPresent(gunIndex -> {
            float[] gunTracerColor = gunIndex.getTracerColor();
            if (gunTracerColor != null) {
                this.rCol = gunTracerColor[0];
                this.gCol = gunTracerColor[1];
                this.bCol = gunTracerColor[2];
            } else {
                TimelessAPI.getClientAmmoIndex(Identifier.parse(ammoId)).ifPresent(ammoIndex -> {
                    float[] ammoTracerColor = ammoIndex.getTracerColor();
                    this.rCol = ammoTracerColor[0];
                    this.gCol = ammoTracerColor[1];
                    this.bCol = ammoTracerColor[2];
                });
            }
        });
        this.alpha = 0.9F;
    }

    public static boolean isBulletHoleEnabled(String ammoId, String gunId, String gunDisplayId) {
        try {
            var gunDisplay = TimelessAPI.getGunDisplay(Identifier.parse(gunDisplayId), Identifier.parse(gunId));
            if (gunDisplay.isPresent() && gunDisplay.get().getBulletHoleEnabled() != null) {
                return gunDisplay.get().getBulletHoleEnabled();
            }
            return TimelessAPI.getClientAmmoIndex(Identifier.parse(ammoId))
                    .map(ammoIndex -> ammoIndex.isBulletHoleEnabled())
                    .orElse(true);
        } catch (Exception ignored) {
            return true;
        }
    }

    private int getLifetimeFromConfig(ClientLevel world) {
        int configLife = RenderConfig.BULLET_HOLE_PARTICLE_LIFE.get();
        if (configLife <= 1) {
            return configLife;
        }
        return configLife + world.getRandom().nextInt(configLife / 2);
    }

    @Override
    protected void setSprite(TextureAtlasSprite sprite) {
        super.setSprite(sprite);
        this.uOffset = this.random.nextInt(16);
        this.vOffset = this.random.nextInt(16);
        // 材质应该都是方形
        this.textureDensity = (sprite.getU1() - sprite.getU0()) / 16.0F;
    }

    /**
     * 26.3 的方块模型不再有 {@code BlockModelShaper#getTexture}：改为从
     * {@code BlockStateModelSet#getParticleMaterial(state)} 取「粒子材质」的精灵。
     */
    private static TextureAtlasSprite resolveSprite(BlockPos pos) {
        Minecraft minecraft = Minecraft.getInstance();
        Level world = minecraft.level;
        if (world != null) {
            BlockState state = world.getBlockState(pos);
            return minecraft.getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite();
        }
        return minecraft.getAtlasManager().getAtlasOrThrow(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getSprite(MissingTextureAtlasSprite.getLocation());
    }

    @Override
    protected float getU0() {
        return this.sprite.getU0() + this.uOffset * this.textureDensity;
    }

    @Override
    protected float getV0() {
        return this.sprite.getV0() + this.vOffset * this.textureDensity;
    }

    @Override
    protected float getU1() {
        return this.getU0() + this.textureDensity;
    }

    @Override
    protected float getV1() {
        return this.getV0() + this.textureDensity;
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.validAttachment) {
            this.remove();
            return;
        }
        if (shouldRemove()) {
            this.remove();
            return;
        }
        if (this.subLevelAttachment != null) {
            Vec3 position = this.subLevelAttachment.worldPosition();
            // Keep the particle's culling bounds near the moving ship as well as its rendered quad.
            this.x = position.x;
            this.y = position.y;
            this.z = position.z;
        }
    }

    @Override
    public void extract(QuadParticleRenderState particleState, Camera camera, float partialTicks) {
        if (!this.validAttachment || this.subLevelAttachment != null && this.subLevelAttachment.isRemoved()) {
            return;
        }
        Vec3 view = camera.position();
        SableCompat.BulletHolePose attachmentPose = this.subLevelAttachment == null
                ? null : this.subLevelAttachment.renderPose(this.direction, partialTicks);
        Vec3 position = attachmentPose == null
                ? new Vec3(Mth.lerp(partialTicks, this.xo, this.x), Mth.lerp(partialTicks, this.yo, this.y),
                Mth.lerp(partialTicks, this.zo, this.z)) : attachmentPose.position();
        // 沿方块面法线抬一点点，防止 z-fight（旧实现靠顶点里的 0.01 偏移）
        Vec3 normalOffset = Vec3.atLowerCornerOf(this.direction.getUnitVec3i()).scale(0.01);
        position = position.add(normalOffset);

        // 基础四边形在象限平面 XY（法线 +Z），先转成 XZ（法线 +Y）再套方块朝向
        Quaternionf rotation = new Quaternionf(attachmentPose == null ? this.direction.getRotation() : attachmentPose.rotation())
                .mul(new Quaternionf().rotateX((float) (-Math.PI / 2)));

        float scale = this.getQuadSize(partialTicks);
        // 0 - 30 tick 内，从 15 亮度到 0 亮度
        int light = Math.max(15 - this.age / 2, 0);
        int lightColor = LightCoordsUtil.pack(light, light);

        float colorPercent = light / 15.0f;
        int red = Mth.clamp((int) (this.rCol * colorPercent * 255.0F), 0, 255);
        int green = Mth.clamp((int) (this.gCol * colorPercent * 255.0F), 0, 255);
        int blue = Mth.clamp((int) (this.bCol * colorPercent * 255.0F), 0, 255);

        double threshold = RenderConfig.BULLET_HOLE_PARTICLE_FADE_THRESHOLD.get() * this.lifetime;
        float fade = 1.0f - (float) (Math.max(this.age - threshold, 0) / (this.lifetime - threshold));
        int alpha = Mth.clamp((int) (this.alpha * fade * 255.0F), 0, 255);

        particleState.add(this.getLayer(),
                (float) (position.x - view.x()), (float) (position.y - view.y()), (float) (position.z - view.z()),
                rotation.x(), rotation.y(), rotation.z(), rotation.w(),
                scale, this.getU0(), this.getU1(), this.getV0(), this.getV1(),
                ARGB.color(alpha, red, green, blue), lightColor);
    }

    @Override
    protected SingleQuadParticle.Layer getLayer() {
        return SingleQuadParticle.Layer.bySprite(this.sprite);
    }

    private boolean shouldRemove() {
        if (this.subLevelAttachment != null && this.subLevelAttachment.isRemoved()) {
            return true;
        }
        final BlockState blockState = this.level.getBlockState(this.pos);
        if (blockState.isAir()) {
            return true;
        } else {
            // 阻止弹孔在与方块不构成有效附着时继续渲染
            VoxelShape shape = blockState.getCollisionShape(this.level, this.pos);
            if (shape.isEmpty()) {
                return true;
            }
            AABB baseBlockBoundingBox = shape.bounds();
            AABB blockBoundingBox = baseBlockBoundingBox.move(this.pos);
            Vec3 position = this.subLevelAttachment == null ? new Vec3(this.x, this.y, this.z)
                    : this.subLevelAttachment.localPosition();
            boolean intersects = blockBoundingBox.intersects(
                    position.x - 0.1, position.y - 0.1, position.z - 0.1,
                    position.x + 0.1, position.y + 0.1, position.z + 0.1);
            return !intersects;
        }
    }

    @OnlyIn(Dist.CLIENT)
    public static class Provider implements ParticleProvider<BulletHoleOption> {
        public Provider() {
        }

        @Override
        public BulletHoleParticle createParticle(@NotNull BulletHoleOption option, @NotNull ClientLevel world, double x, double y, double z,
                                                 double pXSpeed, double pYSpeed, double pZSpeed, net.minecraft.util.RandomSource random) {
            BulletHoleParticle particle = new BulletHoleParticle(world, x, y, z, option.getDirection(), option.getPos(), option.getAmmoId(), option.getGunId(), option.getGunDisplayId(), option.isIncendiary());
            return particle;
        }
    }

}
