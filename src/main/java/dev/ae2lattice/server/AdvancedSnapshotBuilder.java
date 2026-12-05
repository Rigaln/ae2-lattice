package dev.ae2lattice.server;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.me.service.CraftingService;
import appeng.menu.me.crafting.CraftingCPUMenu;
import dev.ae2lattice.net.SnapshotData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Read-only adapter for Advanced AE's independent crafting CPU implementation. */
final class AdvancedSnapshotBuilder {
    private static final Map<Object, JobTrack> TRACKS = new WeakHashMap<>();
    private static final Map<Object, LatticeTracker.Finished> FINISHED = new WeakHashMap<>();
    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<>();
    private static final Map<String, Method> METHODS = new ConcurrentHashMap<>();
    private static final String CPU_CLASS = "net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU";
    private static final ClassValue<java.util.Optional<Field>> SELECTED_FIELD = new ClassValue<>() {
        @Override protected java.util.Optional<Field> computeValue(Class<?> menuClass) {
            for (Class<?> type = menuClass; type != null; type = type.getSuperclass()) {
                for (Field f : type.getDeclaredFields()) {
                    if (f.getType().getName().equals(CPU_CLASS) && f.trySetAccessible()) return java.util.Optional.of(f);
                }
            }
            return java.util.Optional.empty();
        }
    };

    @Nullable
    static Object selected(CraftingCPUMenu menu) {
        // Mixin may rename @Unique fields, so identify the Advanced AE CPU by field type.
        var f = SELECTED_FIELD.get(menu.getClass());
        if (f.isPresent()) try { return f.get().get(menu); } catch (IllegalAccessException ignored) { }
        return null;
    }

    @Nullable
    static SnapshotData build(Object cpu, ServerHooks.Subscription sub) throws ReflectiveOperationException {
        long now = ServerHooks.tick();
        Object logic = field(cpu, "craftingLogic");
        Object job = field(logic, "job");
        if (job == null) {
            TRACKS.remove(cpu);
            sub.cpu = new WeakReference<>(cpu);
            sub.jobUid = 0;
            sub.structureVersion = -1;
            if (now - sub.lastEmptySentTick < 20) return null;
            sub.lastEmptySentTick = now;
            var empty = new SnapshotData();
            empty.emptyReason = SnapshotData.EMPTY_NO_JOB;
            var finished = FINISHED.get(cpu);
            if (finished != null && now - finished.tick() < 20 * 60 * 30) {
                empty.finished = new SnapshotData.Finished(finished.id(), finished.success(), finished.output(),
                        finished.remaining(), finished.elapsedNanos(), (int) Math.min(Integer.MAX_VALUE, now - finished.tick()),
                        finished.steps(), finished.machines());
            }
            return empty;
        }
        sub.lastEmptySentTick = Long.MIN_VALUE / 2;
        JobTrack jt = track(cpu, job);

        @SuppressWarnings("unchecked")
        Map<IPatternDetails, Object> tasks = (Map<IPatternDetails, Object>) field(job, "tasks");
        for (var pattern : tasks.keySet()) jt.track(pattern);
        IGrid grid = (IGrid) call(cpu, "getGrid");
        CraftingService service = grid != null && grid.getCraftingService() instanceof CraftingService cs ? cs : null;
        Set<AEKey> waiting = new HashSet<>();
        call(logic, "getAllWaitingFor", new Class<?>[] {Set.class}, waiting);
        if (service != null) for (var key : waiting) {
            boolean known = jt.patterns.values().stream().anyMatch(pt -> pt.produces(key));
            if (!known) for (var pattern : service.getCraftingFor(key)) { jt.track(pattern); break; }
        }

        var d = new SnapshotData();
        d.hasJob = true;
        d.jobUid = jt.uid;
        d.structureVersion = jt.structureVersion;
        d.finalOutput = (GenericStack) field(job, "finalOutput");
        d.remainingAmount = ((Number) field(job, "remainingAmount")).longValue();
        Object timer = call(logic, "getElapsedTimeTracker");
        d.elapsedNanos = number(timer, "getElapsedTime");
        d.startItems = number(timer, "getStartItemCount");
        d.remainingItems = number(timer, "getRemainingItemCount");
        boolean newView = sub.cpu.get() != cpu || sub.jobUid != jt.uid;
        if (newView || sub.structureVersion != jt.structureVersion) {
            d.structure = new ArrayList<>();
            for (var pt : jt.patterns.values()) d.structure.add(SnapshotBuilder.describe(pt));
            sub.structureVersion = jt.structureVersion;
        }
        if (newView) {
            sub.cpu = new WeakReference<>(cpu);
            sub.jobUid = jt.uid;
            sub.eventSeq = jt.lastSeq();
        }
        Level level = (Level) call(cpu, "getLevel");
        MinecraftServer server = level == null ? null : level.getServer();
        Set<AEKey> keys = new LinkedHashSet<>();
        for (var pt : jt.patterns.values()) {
            Object task = tasks.get(pt.details);
            long runs = task == null ? 0 : ((Number) field(task, "value")).longValue();
            var primary = pt.details.getPrimaryOutput();
            long inMachines = primary == null ? 0 : number(logic, "getWaitingFor", primary.what());
            if (inMachines <= 0) {
                pt.inflight.clear();
                pt.lastOutputTick = now;
            }
            if (service != null && ((pt.machines.isEmpty() && now - pt.lastScanTick > 100) || now - pt.lastScanTick > 1200)) {
                int n = 0;
                for (var provider : service.getProviders(pt.details)) {
                    for (var target : MachineResolver.resolve(provider)) pt.addMachine(target, provider, false);
                    if (++n >= 4) break;
                }
                pt.lastScanTick = now;
            }
            var machines = new ArrayList<SnapshotData.MachineInfo>();
            for (var m : pt.machines.values()) {
                var reading = MachineProbe.probe(server, m.dim, m.pos);
                var state = reading.state();
                var provider = m.provider.get();
                if ((state == SnapshotData.MachineState.IDLE || state == SnapshotData.MachineState.UNKNOWN)
                        && provider != null && provider.isBusy()) state = SnapshotData.MachineState.INPUT_FULL;
                var target = SnapshotBuilder.targetOf(pt, reading);
                ItemStack busy = ItemStack.EMPTY;
                if (target == SnapshotData.Target.OTHER) {
                    if (!reading.making().isEmpty()) busy = new ItemStack(reading.making().iterator().next());
                    else if (reading.consuming() != null) busy = new ItemStack(reading.consuming());
                }
                var inv = inMachines > 0 || runs > 0 ? InventoryReader.read(server, m.dim, m.pos) : List.<SnapshotData.InvGroup>of();
                machines.add(new SnapshotData.MachineInfo(m.pos, m.dim.location(), m.icon, m.name, state,
                        reading.progress(), reading.maxProgress(), reading.reason(), target, busy, inv,
                        inMachines > 0 || runs > 0 ? reading.recipe() : List.of(), reading.recipeId()));
            }
            long since = inMachines > 0 ? now - pt.lastOutputTick : 0;
            d.states.add(new SnapshotData.PatternState(pt.id, runs, inMachines,
                    (int) Math.min(Integer.MAX_VALUE, since), machines, null));
            for (var out : pt.details.getOutputs()) if (out != null) keys.add(out.what());
            for (var in : pt.details.getInputs()) if (in.getPossibleInputs().length > 0) keys.add(in.getPossibleInputs()[0].what());
        }
        var all = new KeyCounter();
        call(logic, "getAllItems", new Class<?>[] {KeyCounter.class}, all);
        for (var e : all) keys.add(e.getKey());
        if (d.finalOutput != null) keys.add(d.finalOutput.what());
        for (var key : keys) d.keys.add(new SnapshotData.KeyState(key, number(logic, "getStored", key),
                number(logic, "getWaitingFor", key), number(logic, "getPendingOutputs", key)));
        d.events = jt.eventsSince(sub.eventSeq);
        sub.eventSeq = jt.lastSeq();
        return d;
    }

    private static JobTrack track(Object cpu, Object job) {
        JobTrack track = TRACKS.get(cpu);
        if (track == null || track.job.get() != job) {
            track = new JobTrack(job);
            TRACKS.put(cpu, track);
        }
        return track;
    }

    @Nullable
    static JobTrack trackLogic(Object logic) throws ReflectiveOperationException {
        Object job = field(logic, "job");
        return job == null ? null : track(field(logic, "cpu"), job);
    }

    static long waitingFor(Object logic, AEKey key) throws ReflectiveOperationException {
        return number(logic, "getWaitingFor", key);
    }

    static void finish(Object logic, boolean success) throws ReflectiveOperationException {
        Object job = field(logic, "job");
        if (job == null) return;
        Object cpu = field(logic, "cpu");
        var output = (GenericStack) field(job, "finalOutput");
        if (output == null) return;
        JobTrack track = track(cpu, job);
        var machines = new java.util.LinkedHashMap<String, SnapshotData.UsedMachine>();
        for (var pt : track.patterns.values()) for (var machine : pt.machines.values()) {
            if (!machine.used || machines.size() >= 12) continue;
            machines.putIfAbsent(machine.dim.location() + "@" + machine.pos.asLong(),
                    new SnapshotData.UsedMachine(machine.icon, machine.name, machine.pos, machine.dim.location()));
        }
        long elapsed = number(call(logic, "getElapsedTimeTracker"), "getElapsedTime");
        FINISHED.put(cpu, new LatticeTracker.Finished(java.util.concurrent.ThreadLocalRandom.current().nextLong(),
                success, output, ((Number) field(job, "remainingAmount")).longValue(), elapsed,
                ServerHooks.tick(), track.patterns.size(), List.copyOf(machines.values())));
    }

    private static long number(Object target, String name) throws ReflectiveOperationException {
        return ((Number) call(target, name)).longValue();
    }
    private static long number(Object target, String name, AEKey key) throws ReflectiveOperationException {
        return ((Number) call(target, name, new Class<?>[] {AEKey.class}, key)).longValue();
    }
    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        String key = target.getClass().getName() + "#" + name + java.util.Arrays.toString(types);
        Method method = METHODS.get(key);
        if (method == null) {
            method = target.getClass().getMethod(name, types);
            METHODS.put(key, method);
        }
        return method.invoke(target, args);
    }
    private static Object call(Object target, String name) throws ReflectiveOperationException {
        return call(target, name, new Class<?>[0]);
    }
    private static Object field(Object target, String name) throws ReflectiveOperationException {
        String key = target.getClass().getName() + "#" + name;
        Field cached = FIELDS.get(key);
        if (cached != null) return cached.get(target);
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try {
                Field f = type.getDeclaredField(name);
                if (!f.trySetAccessible()) throw new IllegalAccessException(name);
                FIELDS.put(key, f);
                return f.get(target);
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(target.getClass().getName() + "." + name);
    }
    static void clear() { TRACKS.clear(); FINISHED.clear(); }
    private AdvancedSnapshotBuilder() {}
}
