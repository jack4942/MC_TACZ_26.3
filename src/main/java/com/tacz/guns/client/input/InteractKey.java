package com.tacz.guns.client.input;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import com.tacz.guns.client.input.TaczKeyCategories;

import com.mojang.blaze3d.platform.InputConstants;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.block.AmmoStorageBlock;
import com.tacz.guns.block.GunDisplayCaseBlock;
import com.tacz.guns.client.event.GunDisplayCaseClientInteractionEvent;
import com.tacz.guns.config.util.InteractKeyConfigRead;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ClientMessageAmmoStorageInteract;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.client.settings.KeyModifier;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;

import static com.tacz.guns.util.InputExtraCheck.isInGame;

public class InteractKey {
    public static final KeyMapping INTERACT_KEY = new KeyMapping("key.tacz.interact.desc",
            KeyConflictContext.IN_GAME,
            KeyModifier.NONE,
            InputConstants.Type.KEYBOARD,
            InputConstants.KEY_O,
            TaczKeyCategories.TACZ);

    public static boolean onInteractControllerPress(boolean isPress) {
        return isPress && onInteractPress(true);
    }

    public static boolean onInteractPress() {
        return onInteractPress(false);
    }

    /**
     * M162（上游 c096134fe）：交互键与「使用物品」绑到同一个键时，原版本地端会额外
     * 再触发一次 startUseItem，等于同一个键按下做了两遍。26.3 的 {@link KeyMapping}
     * 没有 getKeyModifier，改用 {@code same()}（比较键位本身）判定。
     */
    public static boolean sharesUseBinding(KeyMapping useKey) {
        return !useKey.isUnbound() && INTERACT_KEY.same(useKey);
    }

    private static boolean onInteractPress(boolean fromController) {
        if (!isInGame()) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || player.isSpectator()) {
            return false;
        }
        if (!IGun.mainHandHoldGun(player)) {
            return false;
        }
        HitResult hitResult = mc.hitResult;
        if (hitResult == null) {
            return false;
        }
        boolean vanillaHandlesUse = !fromController && sharesUseBinding(mc.options.keyUse);
        if (hitResult instanceof BlockHitResult blockHitResult) {
            interactBlock(blockHitResult, player, mc, vanillaHandlesUse);
            return true;
        }
        if (hitResult instanceof EntityHitResult entityHitResult) {
            interactEntity(entityHitResult, mc, vanillaHandlesUse);
            return true;
        }
        return false;
    }

    private static void interactBlock(BlockHitResult blockHitResult, LocalPlayer player, Minecraft mc,
                                      boolean vanillaHandlesUse) {
        BlockPos blockPos = blockHitResult.getBlockPos();
        BlockState block = player.level().getBlockState(blockPos);
        if (block.getBlock() instanceof GunDisplayCaseBlock) {
            GunDisplayCaseClientInteractionEvent.showHintForTarget(mc, true);
        }
        if (block.getBlock() instanceof AmmoStorageBlock) {
            ClientPacketDistributor.sendToServer(new ClientMessageAmmoStorageInteract(blockPos));
            return;
        }
        if (!vanillaHandlesUse && InteractKeyConfigRead.canInteractBlock(block)) {
            mc.startUseItem();
        }
    }

    private static void interactEntity(EntityHitResult entityHitResult, Minecraft mc, boolean vanillaHandlesUse) {
        Entity entity = entityHitResult.getEntity();
        if (!vanillaHandlesUse && InteractKeyConfigRead.canInteractEntity(entity)) {
            mc.startUseItem();
        }
    }
}
