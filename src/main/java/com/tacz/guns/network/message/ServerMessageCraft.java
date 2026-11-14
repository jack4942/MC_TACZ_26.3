package com.tacz.guns.network.message;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.gui.GunSmithTableScreen;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

public class ServerMessageCraft implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ServerMessageCraft> TYPE = new CustomPacketPayload.Type<>(
        Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "server_craft")
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, ServerMessageCraft> STREAM_CODEC = StreamCodec.composite(
        ByteBufCodecs.INT, message -> message.menuId,
        ServerMessageCraft::new
    );

    @Override
    public @NotNull CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private final int menuId;

    public ServerMessageCraft(int menuId) {
        this.menuId = menuId;
    }

    public static void handle(ServerMessageCraft message, IPayloadContext context) {
        context.enqueueWork(() -> Client.updateScreen(message.menuId));
    }



    /**
     * M60: 26.3 no longer strips @OnlyIn members on a dedicated server.
     * Keeping client-only code here leaves the outer payload class free of
     * client types, so RegisterPayloadHandlersEvent can load it on a server.
     */
    private static final class Client {
            private static void updateScreen(int containerId) {
                LocalPlayer player = Minecraft.getInstance().player;
                if (player != null && player.containerMenu.containerId == containerId && Minecraft.getInstance().gui.screen() instanceof GunSmithTableScreen screen) {
                    screen.updateIngredientCount();
                }
            }
    }
}
