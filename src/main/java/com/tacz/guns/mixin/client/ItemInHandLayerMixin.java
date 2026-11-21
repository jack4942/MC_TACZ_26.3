package com.tacz.guns.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.functional.MuzzleFlashRender;
import com.tacz.guns.client.model.functional.ShellRender;
import com.tacz.guns.client.particle.ThirdPersonMuzzleParticleManager;
import com.tacz.guns.client.renderer.other.HumanoidOffhandRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * D1-2：恢复第三人称「副手枪 / 快捷栏枪」层，以及持枪层的实体关联。
 *
 * <p>1.21.1 的实现挂在 {@code ItemInHandLayer#renderArmWithItem} 与 {@code #render} 上：
 * <ul>
 *   <li>渲染前把当前实体写进 {@link ThirdPersonMuzzleParticleManager#currentEntity}，
 *       供 BEWLR 在提交枪口几何时反算世界坐标；</li>
 *   <li>渲染结束后调用 {@link HumanoidOffhandRender}，按枪包 {@code offhand_show} /
 *       {@code hotbar_show} 把副手枪与快捷栏枪贴到角色身上。</li>
 * </ul>
 *
 * <p>26.3 把 {@code ItemInHandLayer#render(MultiBufferSource,...)} 拆成
 * {@code submit(PoseStack, SubmitNodeCollector, int, S, float, float)}，实体引用也不在
 * render state 里。M61 的 {@code ContextKey} 数据到提交阶段已被清空（M103 实测恒为 null），
 * 因此本类改读 {@code ArmedEntityRenderState} 上由 {@code ArmedEntityRenderStateMixin}
 * 维护的实体 id，再用 {@code ClientLevel#getEntity(int)} 取回实体。
 *
 * <p>注入点说明：{@code submitArmWithItem} 是 {@code protected} 泛型方法，描述符按擦除后的
 * {@link ArmedEntityRenderState} 书写；{@code PlayerItemInHandLayer} 只重写了
 * {@code submitArmWithItem}，{@code submit} 仍走本类，因此 TAIL 对玩家与其它人形实体都生效。
 */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandLayerMixin {
    /** M103 dev：注入点命中诊断，只打印前几次。 */
    @org.spongepowered.asm.mixin.Unique
    private static int tacz$dbgSubmit;
    @org.spongepowered.asm.mixin.Unique
    private static int tacz$dbgArm;

    @Inject(method = "submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;"
            + "Lnet/minecraft/client/renderer/item/ItemStackRenderState;"
            + "Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/entity/HumanoidArm;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            at = @At("HEAD"))
    private void tacz$beginArmItem(ArmedEntityRenderState state, ItemStackRenderState item, ItemStack stack,
                                   HumanoidArm arm, PoseStack poseStack, SubmitNodeCollector collector,
                                   int lightCoords, CallbackInfo ci) {
        LivingEntity entity = tacz$entity(state);
        if (Boolean.getBoolean("tacz.dev.offhandLayer") && tacz$dbgArm++ < 3) {
            com.tacz.guns.GunMod.LOGGER.info("[M103] armItem HEAD: state={}, arm={}, item={}, entity={}",
                    state.getClass().getSimpleName(), arm, stack, entity);
        }
        if (entity == null) {
            return;
        }
        ThirdPersonMuzzleParticleManager.currentEntity = entity;
        LocalPlayer player = Minecraft.getInstance().player;
        if (entity == player) {
            MuzzleFlashRender.isSelf = true;
            ShellRender.isSelf = true;
        }
    }

    @Inject(method = "submitArmWithItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;"
            + "Lnet/minecraft/client/renderer/item/ItemStackRenderState;"
            + "Lnet/minecraft/world/item/ItemStack;"
            + "Lnet/minecraft/world/entity/HumanoidArm;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/SubmitNodeCollector;I)V",
            at = @At("RETURN"))
    private void tacz$endArmItem(ArmedEntityRenderState state, ItemStackRenderState item, ItemStack stack,
                                 HumanoidArm arm, PoseStack poseStack, SubmitNodeCollector collector,
                                 int lightCoords, CallbackInfo ci) {
        // 与原版一致：每只手臂渲染结束后立刻复位「自己」标志，避免副手层误吃主手的枪口/抛壳。
        MuzzleFlashRender.isSelf = false;
        ShellRender.isSelf = false;
    }

    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;"
            + "Lnet/minecraft/client/renderer/SubmitNodeCollector;I"
            + "Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;FF)V",
            at = @At("TAIL"))
    private void tacz$submitOffhandAndHotbar(PoseStack poseStack, SubmitNodeCollector collector, int lightCoords,
                                             ArmedEntityRenderState state, float yRot, float xRot, CallbackInfo ci) {
        LivingEntity entity = tacz$entity(state);
        if (Boolean.getBoolean("tacz.dev.offhandLayer") && tacz$dbgSubmit++ < 3) {
            com.tacz.guns.GunMod.LOGGER.info("[M103] layer submit TAIL: state={}, entity={}",
                    state.getClass().getSimpleName(), entity);
        }
        // 先断开实体关联，副手/快捷栏枪不参与枪口世界坐标捕获（与原版 TAIL 顺序一致）。
        ThirdPersonMuzzleParticleManager.currentEntity = null;
        MuzzleFlashRender.isSelf = false;
        ShellRender.isSelf = false;
        if (entity == null) {
            return;
        }
        HumanoidOffhandRender.renderGun(entity, poseStack, collector, lightCoords);
    }

    /** 从 render state 的实体 id 取回实体；取不到时返回 null（例如区块未加载/实体已移除）。 */
    @org.spongepowered.asm.mixin.Unique
    private static LivingEntity tacz$entity(ArmedEntityRenderState state) {
        int id = ((com.tacz.guns.client.renderer.other.ThirdPersonLayerAccessor) state).tacz$layerEntityId();
        if (id < 0) {
            return null;
        }
        var level = Minecraft.getInstance().level;
        return level != null && level.getEntity(id) instanceof LivingEntity living ? living : null;
    }
}
