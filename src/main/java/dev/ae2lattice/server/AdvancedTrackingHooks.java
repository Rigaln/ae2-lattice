package dev.ae2lattice.server;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;

/** Called by the optional Advanced AE mixin, without linking Advanced AE as a dependency. */
public final class AdvancedTrackingHooks {
    public static void onPush(Object logic, IPatternDetails pattern, ICraftingProvider provider)
            throws ReflectiveOperationException {
        var track = AdvancedSnapshotBuilder.trackLogic(logic);
        if (track != null) track.onPush(pattern, provider);
    }

    public static void onReturn(Object logic, AEKey key, long amount) throws ReflectiveOperationException {
        long waiting = AdvancedSnapshotBuilder.waitingFor(logic, key);
        if (waiting <= 0) return;
        var track = AdvancedSnapshotBuilder.trackLogic(logic);
        if (track != null) track.onReturn(key, Math.min(waiting, amount));
    }

    public static void onFinish(Object logic, boolean success) throws ReflectiveOperationException {
        AdvancedSnapshotBuilder.finish(logic, success);
    }

    private AdvancedTrackingHooks() {}
}
