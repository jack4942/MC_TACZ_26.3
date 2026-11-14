package com.tacz.guns.network.message;

import net.minecraft.network.RegistryFriendlyByteBuf;
import com.tacz.guns.client.sound.SoundPlayManager;
import net.minecraft.client.Minecraft;

import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.function.Supplier;

/** 仅在服务端确认本次主动卸弹实际减少了枪内弹药后发送给操作者。 */
public class ServerMessageGunUnload implements net.minecraft.network.protocol.common.custom.CustomPacketPayload {
    public static final net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<ServerMessageGunUnload> TYPE =
            new net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("tacz", "server_message_gun_unload"));
    public static final net.minecraft.network.codec.StreamCodec<RegistryFriendlyByteBuf, ServerMessageGunUnload> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.of((buf, message) -> encode(message, buf), ServerMessageGunUnload::decode);
    @Override
    public net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type<? extends net.minecraft.network.protocol.common.custom.CustomPacketPayload> type() { return TYPE; }

    private final Identifier gunId;
    private final Identifier gunDisplayId;

    public ServerMessageGunUnload(Identifier gunId, Identifier gunDisplayId) {
        this.gunId = gunId;
        this.gunDisplayId = gunDisplayId;
    }

    public static void encode(ServerMessageGunUnload message, RegistryFriendlyByteBuf buf) {
        buf.writeIdentifier(message.gunId);
        buf.writeIdentifier(message.gunDisplayId);
    }

    public static ServerMessageGunUnload decode(RegistryFriendlyByteBuf buf) {
        return new ServerMessageGunUnload(buf.readIdentifier(), buf.readIdentifier());
    }

    public static void handle(ServerMessageGunUnload message, net.neoforged.neoforge.network.handling.IPayloadContext context) {
        if (context.flow().isClientbound()) {
            context.enqueueWork(() -> Client.playSound(message));
        }
    }



    /**
     * M60: 26.3 no longer strips @OnlyIn members on a dedicated server.
     * Keeping client-only code here leaves the outer payload class free of
     * client types, so RegisterPayloadHandlersEvent can load it on a server.
     */
    private static final class Client {
            private static void playSound(ServerMessageGunUnload message) {
                Player player = Minecraft.getInstance().player;
                if (player != null) {
                    SoundPlayManager.playUnloadSound(player, message.gunId, message.gunDisplayId);
                }
            }
    }
}
