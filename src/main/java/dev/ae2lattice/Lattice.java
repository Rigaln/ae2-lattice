package dev.ae2lattice;

import com.mojang.logging.LogUtils;
import dev.ae2lattice.net.LatticeNetwork;
import dev.ae2lattice.server.ServerHooks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

@Mod(Lattice.MOD_ID)
public class Lattice {
    public static final String MOD_ID = "ae2lattice";
    public static final Logger LOG = LogUtils.getLogger();

    public Lattice(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, LatticeConfig.CLIENT_SPEC);
        container.registerConfig(ModConfig.Type.SERVER, LatticeConfig.SERVER_SPEC);
        modBus.addListener(LatticeNetwork::register);
        NeoForge.EVENT_BUS.register(ServerHooks.class);
        modBus.addListener(this::commonSetup);
        if (FMLEnvironment.dist == Dist.CLIENT) dev.ae2lattice.client.ClientInit.init(modBus);
    }

    /** Load the hooked AE2 classes now, so an incompatible AE2 version fails loudly at startup, not mid-craft. */
    private void commonSetup(FMLCommonSetupEvent e) {
        String[] hooked = {
                "appeng.crafting.execution.CraftingCpuLogic",
                "appeng.crafting.execution.ExecutingCraftingJob",
                "appeng.crafting.execution.ExecutingCraftingJob$TaskProgress",
                "appeng.menu.me.crafting.CraftingCPUMenu",
                "appeng.helpers.patternprovider.PatternProviderLogic",
                "appeng.me.service.CraftingService",
        };
        int ok = 0;
        for (var name : hooked) {
            try {
                Class.forName(name, true, Lattice.class.getClassLoader());
                ok++;
            } catch (Throwable t) {
                LOG.error("Lattice: could not hook {} - the tree view will not work with this AE2 version", name, t);
            }
        }
        LOG.info("Lattice: {}/{} AE2 hooks applied", ok, hooked.length);
    }
}
