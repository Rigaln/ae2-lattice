package dev.ae2lattice.client;

import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class ClientInit {
    public static void init(net.neoforged.bus.api.IEventBus modBus) {
        NeoForge.EVENT_BUS.register(TreeOverlay.class);
        NeoForge.EVENT_BUS.register(Highlighter.class);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> ClientState.reset());
        modBus.addListener(
                (net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent e) ->
                        e.register(IconLine.class, IconLine.Client::new));
    }

    private ClientInit() {}
}
