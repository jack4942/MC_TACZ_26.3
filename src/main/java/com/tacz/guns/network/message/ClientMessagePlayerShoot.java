package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.entity.IGunOperator;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public class ClientMessagePlayerShoot implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ClientMessagePlayerShoot> TYPE = new CustomPacketPayload.Type<>(
        Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "client_player_shoot")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientMessagePlayerShoot> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.VAR_LONG, message -> message.timestamp,
        ByteBufCodecs.FLOAT, message -> message.chargeProgress,
        ClientMessagePlayerShoot::new
    );

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /**
     * 这里的 timestamp 应该是基于 base timestamp 的相对值
     */
    private final long timestamp;
    private final float chargeProgress;

    public ClientMessagePlayerShoot(long timestamp) {
        this(timestamp, 0f);
    }

    public ClientMessagePlayerShoot(long timestamp, float chargeProgress) {
        this.timestamp = timestamp;
        this.chargeProgress = chargeProgress;
    }

    public static void handle(ClientMessagePlayerShoot message, IPayloadContext context) {
        context.enqueueWork(() -> {
            ServerPlayer entity = (ServerPlayer) context.player();
            var result = IGunOperator.fromLivingEntity(entity)
                    .shoot(entity::getXRot, entity::getYRot, message.timestamp, message.chargeProgress);
            if (Boolean.getBoolean("tacz.dev.onlineProbe")) {
                // M105 dev: 只有联机链路才需要区分「包没到」与「服务端拒收」。
                com.tacz.guns.GunMod.LOGGER.info("[M105] server: shoot packet from {} -> {} (ts={})",
                        entity.getName().getString(), result, message.timestamp);
            }
        });
    }
}
