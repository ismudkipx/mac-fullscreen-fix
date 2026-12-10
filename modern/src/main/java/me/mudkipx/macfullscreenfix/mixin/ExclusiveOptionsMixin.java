package me.mudkipx.macfullscreenfix.mixin;

import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Options.class)
abstract class ExclusiveOptionsMixin {
    @Shadow @Final private OptionInstance<Boolean> exclusiveFullscreen;
    @Shadow(aliases = "initialExclusiveFullscreen") private boolean exclusiveFullscreenFromStartup;

    // The window reads this option every frame. Only the graphics backend still needs a restart.
    @Inject(method = "exclusiveFullscreen", at = @At("HEAD"))
    private void macfullscreenfix$livePreference(CallbackInfoReturnable<OptionInstance<Boolean>> cir) {
        exclusiveFullscreenFromStartup = exclusiveFullscreen.get();
    }
}
