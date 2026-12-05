package dev.ae2lattice.mixin;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ae2lattice.Lattice;
import dev.ae2lattice.server.AdvancedTrackingHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Optional, read-only observation; the original crafting operation always runs unchanged. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvancedCraftingLogicMixin {
    @WrapOperation(method = "executeCrafting", at = @At(value = "INVOKE",
            target = "Lappeng/api/networking/crafting/ICraftingProvider;pushPattern(Lappeng/api/crafting/IPatternDetails;[Lappeng/api/stacks/KeyCounter;)Z"), require = 0)
    private boolean lattice$push(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs,
            Operation<Boolean> original) {
        boolean result = original.call(provider, pattern, inputs);
        if (result) try { AdvancedTrackingHooks.onPush(this, pattern, provider); }
        catch (Throwable error) { Lattice.LOG.debug("Lattice: Advanced AE push observation failed", error); }
        return result;
    }

    @Inject(method = "insert", at = @At("HEAD"), require = 0)
    private void lattice$return(AEKey key, long amount, Actionable mode, CallbackInfoReturnable<Long> cir) {
        if (mode == Actionable.MODULATE && key != null && amount > 0) {
            try { AdvancedTrackingHooks.onReturn(this, key, amount); }
            catch (Throwable error) { Lattice.LOG.debug("Lattice: Advanced AE return observation failed", error); }
        }
    }

    @Inject(method = "finishJob", at = @At("HEAD"), require = 0)
    private void lattice$finish(boolean success, CallbackInfo ci) {
        try { AdvancedTrackingHooks.onFinish(this, success); }
        catch (Throwable error) { Lattice.LOG.debug("Lattice: Advanced AE finish observation failed", error); }
    }
}
