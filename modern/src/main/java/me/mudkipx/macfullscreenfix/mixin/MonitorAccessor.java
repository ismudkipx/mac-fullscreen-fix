package me.mudkipx.macfullscreenfix.mixin;

import com.mojang.blaze3d.platform.Monitor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Monitor.class)
public interface MonitorAccessor {
    @Accessor("monitor")
    long macfullscreenfix$monitor();
}
