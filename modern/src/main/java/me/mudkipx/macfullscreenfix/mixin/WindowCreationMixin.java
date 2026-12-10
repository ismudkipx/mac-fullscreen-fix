package me.mudkipx.macfullscreenfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.GpuBackend;
import me.mudkipx.macfullscreenfix.StartupWindow;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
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
        // Only monitor-bound fullscreen uses GLFW. Cocoa handles non-exclusive Spaces.
        boolean soft = !Minecraft.getInstance().options.exclusiveFullscreen().get();
        GLFW.glfwWindowHint(GLFW.GLFW_SOFT_FULLSCREEN, GLFW.GLFW_FALSE);
        try {
            return StartupWindow.create(fullscreen, () -> original.call(instance, backend, width, height, title, monitor));
        } finally {
            GLFW.glfwWindowHint(GLFW.GLFW_SOFT_FULLSCREEN, soft ? GLFW.GLFW_TRUE : GLFW.GLFW_FALSE);
        }
    }
}
