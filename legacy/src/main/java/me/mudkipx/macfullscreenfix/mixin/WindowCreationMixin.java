package me.mudkipx.macfullscreenfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import me.mudkipx.macfullscreenfix.StartupWindow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Window.class)
abstract class WindowCreationMixin {
    @Shadow private boolean fullscreen;

    @WrapOperation(method = "<init>", remap = false, at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J"))
    private long macfullscreenfix$create(int width, int height, CharSequence title, long monitor, long share,
            Operation<Long> original) {
        return StartupWindow.create(fullscreen, () -> original.call(width, height, title, monitor, share));
    }
}
