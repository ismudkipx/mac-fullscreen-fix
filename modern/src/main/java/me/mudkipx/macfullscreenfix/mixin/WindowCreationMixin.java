package me.mudkipx.macfullscreenfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.GpuBackend;
import me.mudkipx.macfullscreenfix.StartupWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Window.class)
abstract class WindowCreationMixin {
    @Shadow private boolean fullscreen;

    @WrapOperation(method = "<init>", remap = false, at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/Window;createWindow(Lcom/mojang/blaze3d/systems/GpuBackend;IILjava/lang/String;J)J"))
    private long macfullscreenfix$create(Window instance, GpuBackend backend, int width, int height, String title, long monitor,
            Operation<Long> original) {
        return StartupWindow.create(fullscreen, () -> original.call(instance, backend, width, height, title, monitor));
    }
}
