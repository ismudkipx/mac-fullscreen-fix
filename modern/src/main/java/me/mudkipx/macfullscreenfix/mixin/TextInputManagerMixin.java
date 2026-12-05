package me.mudkipx.macfullscreenfix.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.TextInputManager;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(TextInputManager.class)
abstract class TextInputManagerMixin {
    @Shadow @Final private Window window;

    @WrapOperation(method = "setTextInputArea", at = @At(value = "INVOKE",
            target = "Lorg/lwjgl/glfw/GLFW;glfwSetPreeditCursorRectangle(JIIII)V", remap = false))
    private void macfullscreenfix$useWindowCoordinates(long handle, int x, int y, int width, int height,
                                                       Operation<Void> original) {
        // GLFW's Cocoa backend adds this rectangle to the NSWindow's frame in points.
        double xScale = (double) window.getScreenWidth() / Math.max(1, window.getWidth());
        double yScale = (double) window.getScreenHeight() / Math.max(1, window.getHeight());
        original.call(handle, (int) Math.round(x * xScale), (int) Math.round(y * yScale),
                Math.max(1, (int) Math.round(width * xScale)), Math.max(1, (int) Math.round(height * yScale)));
    }
}
