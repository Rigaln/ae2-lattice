package dev.ae2lattice.server;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import dev.ae2lattice.Lattice;
import dev.ae2lattice.LatticeConfig;
import dev.ae2lattice.mixin.CraftingCPUMenuAccessor;
import dev.ae2lattice.net.LatticeNetwork;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class ServerHooks {
    private static long tick;

    /** Players that currently have the tree view open. */
    private static final Map<UUID, Subscription> SUBS = new HashMap<>();

    static final class Subscription {
        final String playerName;
        String lastLogged = "";

        Subscription(String playerName) {
            this.playerName = playerName;
        }

        /** Logs only when the state changes, so this never spams. */
        void logState(String state) {
            if (!state.equals(lastLogged)) {
                lastLogged = state;
                Lattice.LOG.debug("Lattice: tree view for {}: {}", playerName, state);
            }
        }

        WeakReference<Object> cpu = new WeakReference<>(null);
        long jobUid;
        int structureVersion = -1;
        long eventSeq;
        long lastEmptySentTick = Long.MIN_VALUE / 2;
        long lastCpuListSentTick = Long.MIN_VALUE / 2;
    }

    public static long tick() {
        return tick;
    }

    public static void setSubscribed(ServerPlayer player, boolean on) {
        if (on) {
            SUBS.put(player.getUUID(), new Subscription(player.getGameProfile().getName()));
            Lattice.LOG.debug("Lattice: {} opened the tree view (menu: {})", player.getGameProfile().getName(),
                    player.containerMenu.getClass().getSimpleName());
        } else {
            SUBS.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post e) {
        tick++;
        if (SUBS.isEmpty()) return;
        int interval;
        try {
            interval = LatticeConfig.UPDATE_INTERVAL_TICKS.get();
        } catch (IllegalStateException notLoaded) {
            interval = 4;
        }
        if (tick % interval != 0) return;

        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        var it = SUBS.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null) {
                it.remove();
                continue;
            }
            if (!(player.containerMenu instanceof CraftingCPUMenu menu)) {
                entry.getValue().logState("not in a crafting status menu ("
                        + player.containerMenu.getClass().getSimpleName() + ")");
                continue;
            }
            try {
                if (menu instanceof CraftingStatusMenu status && tick - entry.getValue().lastCpuListSentTick >= 20) {
                    LatticeNetwork.sendCpus(player, status);
                    entry.getValue().lastCpuListSentTick = tick;
                }
                var advanced = AdvancedSnapshotBuilder.selected(menu);
                var cpu = ((CraftingCPUMenuAccessor) (Object) menu).ae2lattice$getCpu();
                var data = advanced != null ? AdvancedSnapshotBuilder.build(advanced, entry.getValue())
                        : SnapshotBuilder.build(cpu, entry.getValue());
                if (data != null) LatticeNetwork.sendTo(player, data);
            } catch (Throwable t) {
                Lattice.LOG.warn("Lattice: failed to build snapshot", t);
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        SUBS.remove(e.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent e) {
        SUBS.clear();
        LatticeTracker.clear();
        AdvancedSnapshotBuilder.clear();
    }

    private ServerHooks() {}
}
