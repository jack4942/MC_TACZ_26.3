package com.tacz.guns.mixin.client;

import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M116 dev-only：在 {@link KeyboardInput#tick()} 用真实键盘算出 moveVector 之后，
 * 强制覆盖为「持续前进」，用来在没有人工输入时对第一人称走/跑抖动做逐帧复现。
 * 只在 {@code tacz.dev.walkProbe=true} 时生效，正式构建默认关闭。
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {
    @Unique
    private static java.lang.reflect.Field tac$moveVectorField;
    @Unique
    private static java.lang.reflect.Field tac$keyPressesField;

    @Inject(method = "tick", at = @At("RETURN"))
    public void tac$forceWalkInput(CallbackInfo ci) {
        if (!Boolean.getBoolean("tacz.dev.walkProbe")) {
            return;
        }
        try {
            if (tac$moveVectorField == null) {
                tac$moveVectorField = ClientInput.class.getDeclaredField("moveVector");
                tac$moveVectorField.setAccessible(true);
                tac$keyPressesField = ClientInput.class.getDeclaredField("keyPresses");
                tac$keyPressesField.setAccessible(true);
            }
            boolean sprint = Boolean.getBoolean("tacz.dev.walkSprint");
            tac$moveVectorField.set(this, new Vec2(0.0F, sprint ? 2.0F : 1.0F));
            tac$keyPressesField.set(this, new net.minecraft.world.entity.player.Input(
                    true, false, false, false, false, false, sprint));
        } catch (Throwable ignored) {
        }
    }
}
