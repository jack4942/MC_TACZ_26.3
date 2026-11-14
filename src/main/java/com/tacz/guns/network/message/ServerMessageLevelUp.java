package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public class ServerMessageLevelUp implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ServerMessageLevelUp> TYPE = new CustomPacketPayload.Type<>(
        Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "server_level_up")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, ServerMessageLevelUp> STREAM_CODEC = StreamCodec.composite(
        ItemStack.STREAM_CODEC, ServerMessageLevelUp::getGun,
        ByteBufCodecs.INT, ServerMessageLevelUp::getLevel,
        ServerMessageLevelUp::new
    );

    @Override
    public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private final ItemStack gun;
    private final int level;

    public ServerMessageLevelUp(ItemStack gun, int level) {
        this.gun = gun;
        this.level = level;
    }

    public static void handle(ServerMessageLevelUp message, IPayloadContext context) {
        context.enqueueWork(() -> Client.onLevelUp(message));
    }



    public ItemStack getGun() {
        return this.gun;
    }

    public int getLevel() {
        return this.level;
    }

    /**
     * M60: 26.3 no longer strips @OnlyIn members on a dedicated server.
     * Keeping client-only code here leaves the outer payload class free of
     * client types, so RegisterPayloadHandlersEvent can load it on a server.
     */
    private static final class Client {
            private static void onLevelUp(ServerMessageLevelUp message) {
                int level = message.getLevel();
                ItemStack gun = message.getGun();
                Player player = Minecraft.getInstance().player;
                if (player == null) {
                    return;
                }
                // TODO 在完成了枪械升级逻辑后，解封下面的代码
                        /*
                        if (GunLevelManager.DAMAGE_UP_LEVELS.contains(level)) {
                            Minecraft.getInstance().getToasts().addToast(new GunLevelUpToast(gun,
                                    Component.translatable("toast.tacz.level_up"),
                                    Component.translatable("toast.tacz.sub.damage_up")));
                        } else if (level >= GunLevelManager.MAX_LEVEL) {
                            Minecraft.getInstance().getToasts().addToast(new GunLevelUpToast(gun,
                                    Component.translatable("toast.tacz.level_up"),
                                    Component.translatable("toast.tacz.sub.final_level")));
                        } else {
                            Minecraft.getInstance().getToasts().addToast(new GunLevelUpToast(gun,
                                    Component.translatable("toast.tacz.level_up"),
                                    Component.translatable("toast.tacz.sub.level_up")));
                        }*/
            }
    }
}
