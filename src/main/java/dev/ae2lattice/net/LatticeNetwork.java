package dev.ae2lattice.net;

import dev.ae2lattice.Lattice;
import dev.ae2lattice.server.ServerHooks;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class LatticeNetwork {
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("10").optional();
        registrar.playToServer(SubscribePacket.TYPE, SubscribePacket.CODEC, (packet, context) -> {
            if (context.player() instanceof ServerPlayer player) ServerHooks.setSubscribed(player, packet.subscribe());
        });
        registrar.playToClient(SnapshotPacket.TYPE, SnapshotPacket.CODEC,
                (packet, context) -> dev.ae2lattice.client.ClientState.accept(packet.data()));
    }

    public static void sendTo(ServerPlayer player, SnapshotData data) {
        PacketDistributor.sendToPlayer(player, new SnapshotPacket(data));
    }

    public record SubscribePacket(boolean subscribe) implements CustomPacketPayload {
        public static final Type<SubscribePacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Lattice.MOD_ID, "subscribe"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SubscribePacket> CODEC =
                StreamCodec.of((b, p) -> b.writeBoolean(p.subscribe), b -> new SubscribePacket(b.readBoolean()));
        @Override public Type<SubscribePacket> type() { return TYPE; }
    }

    public record SnapshotPacket(SnapshotData data) implements CustomPacketPayload {
        public static final Type<SnapshotPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Lattice.MOD_ID, "snapshot"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SnapshotPacket> CODEC =
                StreamCodec.of((b, p) -> p.data.write(b), b -> new SnapshotPacket(SnapshotData.read(b)));
        @Override public Type<SnapshotPacket> type() { return TYPE; }
    }
    private LatticeNetwork() {}
}
