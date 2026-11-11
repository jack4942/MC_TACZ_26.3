package com.tacz.guns.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.client.model.BedrockAmmoModel;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.renderer.item.GunItemRendererWrapper;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.client.util.FirstPersonRenderMath;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.entity.EntityKineticBullet;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Objects;
import java.util.Optional;

public class EntityBulletRenderer extends EntityRenderer<EntityKineticBullet, EntityBulletRenderer.State> {
    public EntityBulletRenderer(EntityRendererProvider.Context pContext) {
        super(pContext);
    }

    public static Optional<BedrockModel> getModel() {
        return InternalAssetLoader.getBedrockModel(InternalAssetLoader.DEFAULT_BULLET_MODEL);
    }

    /**
     * 26.3 的实体渲染状态：{@code submit} 阶段拿不到实体，模型、贴图、插值朝向、
     * 曳光弹参数都要在 {@code extractRenderState} 里算好。
     */
    public static class State extends EntityRenderState {
        public float yRot;
        public float xRot;
        public @Nullable BedrockAmmoModel ammoModel;
        public @Nullable Identifier ammoTexture;
        public boolean tracer;
        public float[] tracerColor = {1.0F, 1.0F, 1.0F};
        public float tracerWidth;
        public float trailLength;
        public double tracerOffsetX;
        public double tracerOffsetY;
        public double tracerOffsetZ;
        public boolean renderTracer;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(EntityKineticBullet bullet, State state, float partialTicks) {
        super.extractRenderState(bullet, state, partialTicks);
        state.yRot = Mth.lerp(partialTicks, bullet.yRotO, bullet.getYRot());
        state.xRot = Mth.lerp(partialTicks, bullet.xRotO, bullet.getXRot());
        state.ammoModel = null;
        state.ammoTexture = null;
        state.tracer = false;
        state.renderTracer = false;

        Identifier gunId = bullet.getGunId();
        Identifier gunDisplayId = bullet.getGunDisplayId();
        Optional<GunDisplayInstance> display = TimelessAPI.getGunDisplay(gunDisplayId, gunId);
        if (display.isEmpty()) {
            return;
        }
        float @Nullable [] tracerColor = bullet.getTracerColorOverride().orElse(display.get().getTracerColor());
        Identifier ammoId = bullet.getAmmoId();
        TimelessAPI.getClientAmmoIndex(ammoId).ifPresent(ammoIndex -> {
            state.ammoModel = ammoIndex.getAmmoEntityModel();
            state.ammoTexture = ammoIndex.getAmmoEntityTextureLocation();
            if (bullet.isTracerAmmo()) {
                state.tracer = true;
                state.tracerColor = Objects.requireNonNullElse(tracerColor, ammoIndex.getTracerColor());
                extractTracer(bullet, state, partialTicks);
            }
        });
    }

    private void extractTracer(EntityKineticBullet bullet, State state, float partialTicks) {
        Entity shooter = bullet.getOwner();
        if (shooter == null) {
            return;
        }
        boolean isFirstPerson = Minecraft.getInstance().options.getCameraType() == CameraType.FIRST_PERSON
                && shooter instanceof LocalPlayer;
        if (isFirstPerson && !RenderConfig.FIRST_PERSON_BULLET_TRACER_ENABLE.get()) {
            return;
        }

        float width = 0.005f;
        Vec3 bulletPosition = bullet.getPosition(partialTicks);
        double trailLength = 0.85 * bullet.getDeltaMovement().length();
        double disToEye = bulletPosition.distanceTo(shooter.getEyePosition(partialTicks));
        trailLength = Math.min(trailLength, disToEye * 0.8);

        state.tracerOffsetX = 0;
        state.tracerOffsetY = 0;
        state.tracerOffsetZ = 0;
        if (isFirstPerson) {
            // 第一人称自机曳光弹需要按手部模型偏移补偿
            Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
            Vector3f offset = bullet.getFirstPersonRenderOffset();
            if (offset == null) {
                offset = new Vector3f(GunItemRendererWrapper.muzzleRenderOffset);
                bullet.setCameraXRot(camera.xRot());
                bullet.setCameraYRot(camera.yRot());
                bullet.setFirstPersonCameraRotation(camera.rotation());
                bullet.setFirstPersonRenderOffset(offset);
            }
            double offsetReducer = Math.max(0, (50 - disToEye)) / 50;
            Quaternionf cameraRotation = bullet.getFirstPersonCameraRotation();
            if (cameraRotation == null) {
                // 兼容通过原有偏移及欧拉角 API 初始化曳光弹的调用方
                cameraRotation = new Quaternionf().rotationY((float) Math.toRadians(-bullet.getCameraYRot() - 180f))
                        .rotateX((float) Math.toRadians(-bullet.getCameraXRot()));
            }
            Vector3f worldOffset = FirstPersonRenderMath.worldOffset(cameraRotation, offset);
            state.tracerOffsetX = worldOffset.x * offsetReducer;
            state.tracerOffsetY = worldOffset.y * offsetReducer;
            state.tracerOffsetZ = worldOffset.z * offsetReducer;
        }

        // 说是 override 其实默认值是 1，所以这里直接乘也没关系
        width *= bullet.getTracerSizeOverride();
        width *= (float) Math.max(1.0, disToEye / 3.5);
        state.tracerWidth = width;
        state.trailLength = (float) trailLength;
        // 距离开火点两格外才渲染，且只在最初 5 tick 判定
        double bulletDistance = bulletPosition.distanceTo(shooter.getEyePosition());
        state.renderTracer = bullet.tickCount >= 5 || bulletDistance > 2;
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.ammoModel != null && state.ammoTexture != null) {
            poseStack.pushPose();
            poseStack.rotate(Axis.YP.rotationDegrees(state.yRot - 180.0F));
            poseStack.rotate(Axis.XP.rotationDegrees(state.xRot));
            poseStack.translate(0, 1.5, 0);
            poseStack.scale(-1, -1, 1);
            RenderType type = RenderTypes.entityTranslucentCull(state.ammoTexture);
            state.ammoModel.submit(poseStack, ItemDisplayContext.GROUND, type, state.lightCoords, OverlayTexture.NO_OVERLAY, collector);
            poseStack.popPose();
        }

        // 曳光弹发光
        if (state.tracer && state.renderTracer) {
            Optional<BedrockModel> model = getModel();
            model.ifPresent(bedrockModel -> {
                poseStack.pushPose();
                poseStack.translate(state.tracerOffsetX, state.tracerOffsetY, state.tracerOffsetZ);
                poseStack.rotate(Axis.YP.rotationDegrees(state.yRot - 180.0F));
                poseStack.rotate(Axis.XP.rotationDegrees(state.xRot));
                boolean firstPerson = state.tracerOffsetX != 0 || state.tracerOffsetY != 0 || state.tracerOffsetZ != 0;
                poseStack.translate(0, firstPerson ? 0 : -0.2, state.trailLength / 2.0);
                poseStack.scale(state.tracerWidth, state.tracerWidth, state.trailLength);
                RenderType type = RenderTypes.energySwirl(InternalAssetLoader.DEFAULT_BULLET_TEXTURE, 15, 15);
                bedrockModel.submit(poseStack, ItemDisplayContext.NONE, type, state.lightCoords, OverlayTexture.NO_OVERLAY,
                        state.tracerColor[0], state.tracerColor[1], state.tracerColor[2], 1, collector);
                poseStack.popPose();
            });
        }
    }

    @Override
    protected int getBlockLightLevel(@NotNull EntityKineticBullet entityBullet, @NotNull BlockPos blockPos) {
        return 15;
    }

    @Override
    public boolean shouldRender(EntityKineticBullet bullet, Frustum camera, double pCamX, double pCamY, double pCamZ, float partialTicks) {
        AABB aabb = this.getBoundingBoxForCulling(bullet, partialTicks).inflate(0.5);
        if (aabb.hasNaN() || aabb.getSize() == 0) {
            aabb = new AABB(bullet.getX() - 2.0, bullet.getY() - 2.0, bullet.getZ() - 2.0,
                    bullet.getX() + 2.0, bullet.getY() + 2.0, bullet.getZ() + 2.0);
        }
        return camera.isVisible(aabb);
    }
}
