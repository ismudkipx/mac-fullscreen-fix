package me.mudkipx.macfullscreenfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.components.CycleButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(OptionInstance.class)
abstract class FullscreenOptionMixin<T> {
    @Unique private WeakReference<CycleButton<T>> macfullscreenfix$button;

    @Shadow public abstract T get();

    // The option owns the value, but an already-open CycleButton keeps its own displayed value.
    @ModifyExpressionValue(method = "createButton*", at = @At(value = "INVOKE",
            target = "Ljava/util/function/Function;apply(Ljava/lang/Object;)Ljava/lang/Object;", remap = false))
    @SuppressWarnings("unchecked")
    private Object macfullscreenfix$rememberFullscreenButton(Object widget) {
        if ((Object) this == Minecraft.getInstance().options.fullscreen() && widget instanceof CycleButton<?> button) {
            macfullscreenfix$button = new WeakReference<>((CycleButton<T>) button);
        }
        return widget;
    }

    @Inject(method = "set", at = @At("RETURN"))
    private void macfullscreenfix$updateFullscreenButton(CallbackInfo ci) {
        if (macfullscreenfix$button != null) {
            CycleButton<T> button = macfullscreenfix$button.get();
            if (button != null) {
                button.setValue(get());
            }
        }
    }
}
