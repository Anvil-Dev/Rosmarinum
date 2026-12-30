package dev.anvilcraft.resource.rosmarinum;

import com.mojang.logging.LogUtils;
import dev.anvilcraft.lib.v2.util.DistExecutor;
import dev.anvilcraft.resource.rosmarinum.client.RosmarinumClient;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

@Mod(Rosmarinum.MOD_ID)
public class Rosmarinum {
    public static final String MOD_ID = "rosmarinum";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Rosmarinum(IEventBus modEventBus, ModContainer modContainer) {
        DistExecutor.run(Dist.CLIENT, () -> () -> RosmarinumClient.init(modEventBus, modContainer));
    }
}
