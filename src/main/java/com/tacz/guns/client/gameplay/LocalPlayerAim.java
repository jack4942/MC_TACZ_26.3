package com.tacz.guns.client.gameplay;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.config.client.KeyConfig;
import com.tacz.guns.network.message.ClientMessagePlayerAim;
import com.tacz.guns.util.InputExtraCheck;
import com.tacz.guns.resource.modifier.custom.AdsModifier;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;

public class LocalPlayerAim {
    /** M68 诊断：只在 {@code tacz.dev.scopeSelfTest} 下启用，避免污染生产日志。 */
    private static int aimDiagCount;
    private final LocalPlayerDataHolder data;
    private final LocalPlayer player;

    public LocalPlayerAim(LocalPlayerDataHolder data, LocalPlayer player) {
        this.data = data;
        this.player = player;
    }

    public void aim(boolean isAim) {
        // M68: 捕获「谁在 aim(true) 之后又调了 aim(false)」——M67 曾误判为
        // shouldBlockAim 的服务端同步分量，这里用调用栈给出可判定的证据。
        if (Boolean.getBoolean("tacz.dev.scopeSelfTest") && aimDiagCount++ < 14) {
            try {
                StackTraceElement[] stack = new Throwable().getStackTrace();
                StringBuilder callers = new StringBuilder();
                for (int i = 1; i < Math.min(stack.length, 6); i++) {
                    if (i > 1) {
                        callers.append(" <- ");
                    }
                    String cls = stack[i].getClassName();
                    callers.append(cls.substring(cls.lastIndexOf('.') + 1))
                            .append('#').append(stack[i].getMethodName());
                }
                String inGame;
                try {
                    inGame = Boolean.toString(InputExtraCheck.isInGame());
                } catch (Throwable t) {
                    inGame = "ERR:" + t.getClass().getSimpleName();
                }
                GunMod.LOGGER.info("[M68] aim({}) called: wasAim={}, holdToAim={}, inGame={}, callers={}",
                        isAim, data.clientIsAiming, KeyConfig.HOLD_TO_AIM.get(), inGame, callers);
            } catch (Throwable ignored) {
                // 诊断不得影响瞄准主链路
            }
        }
        // 暂定为主手
        ItemStack mainHandItem = player.getMainHandItem();
        if (!(mainHandItem.getItem() instanceof IGun iGun)) {
            return;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        TimelessAPI.getClientGunIndex(gunId).ifPresent(gunIndex -> {
            if (isAim && shouldBlockAim(gunIndex.getGunData())) {
                if (data.clientIsAiming) {
                    data.clientIsAiming = false;
                    ClientPacketDistributor.sendToServer(new ClientMessagePlayerAim(false));
                }
                return;
            }
            data.clientIsAiming = isAim;
            // 发送切换开火模式的数据包，通知服务器
            ClientPacketDistributor.sendToServer(new ClientMessagePlayerAim(isAim));
        });
    }

    public float getClientAimingProgress(float partialTicks) {
        return Mth.lerp(partialTicks, LocalPlayerDataHolder.oldAimingProgress, data.clientAimingProgress);
    }

    public boolean isAim() {
        return data.clientIsAiming;
    }

    public void tickAimingProgress() {
        ItemStack mainHandItem = player.getMainHandItem();
        // 如果主手物品不是枪械，则取消瞄准状态并将 aimingProgress 归零，返回。
        if (!(mainHandItem.getItem() instanceof IGun iGun)) {
            data.clientAimingProgress = 0;
            LocalPlayerDataHolder.oldAimingProgress = 0;
            return;
        }
        // 如果正在收枪，则不能瞄准
        if (GunTime.nowMillis() - data.clientDrawTimestamp < 0) {
            data.clientIsAiming = false;
        }
        Identifier gunId = iGun.getGunId(mainHandItem);
        TimelessAPI.getCommonGunIndex(gunId).ifPresentOrElse(index -> {
            if (shouldBlockAim(index.getGunData())) {
                data.clientIsAiming = false;
            }
            float alphaProgress = this.getAlphaProgress(index.getGunData());
            this.aimProgressCalculate(alphaProgress);
        }, () -> {
            data.clientAimingProgress = 0;
            LocalPlayerDataHolder.oldAimingProgress = 0;
        });
    }

    private void aimProgressCalculate(float alphaProgress) {
        LocalPlayerDataHolder.oldAimingProgress = data.clientAimingProgress;
        if (data.clientIsAiming) {
            // 处于执行瞄准状态，增加 aimingProgress
            data.clientAimingProgress += alphaProgress;
            if (data.clientAimingProgress > 1) {
                data.clientAimingProgress = 1;
            }
        } else {
            // 处于取消瞄准状态，减小 aimingProgress
            data.clientAimingProgress -= alphaProgress;
            if (data.clientAimingProgress < 0) {
                data.clientAimingProgress = 0;
            }
        }
        data.clientAimingTimestamp = GunTime.nowMillis();
    }

    private boolean shouldBlockAim(GunData gunData) {
        IGunOperator operator = IGunOperator.fromLivingEntity(this.player);
        boolean isReloading = operator.getSynReloadState().getStateType().isReloading();
        boolean isReloadStarting = data.clientReloadStarting;
        boolean isBolting = data.isBolting || operator.getSynIsBolting();
        return data.isTimedStateLocked() || (gunData.isForceAimExitOnReload() && (isReloading || isReloadStarting)) ||
                (gunData.isForceAimExitOnBolt() && isBolting);
    }

    private float getAlphaProgress(GunData gunData) {
        float aimTime = gunData.getAimTime();
        IGunOperator operator = IGunOperator.fromLivingEntity(this.player);
        if (operator.getCacheProperty() != null) {
            aimTime = operator.getCacheProperty().<Float>getCache(AdsModifier.ID);
        }
        aimTime = Math.max(0, aimTime);
        return (GunTime.nowMillis() - data.clientAimingTimestamp + 1) / (aimTime * 1000);
    }
}
