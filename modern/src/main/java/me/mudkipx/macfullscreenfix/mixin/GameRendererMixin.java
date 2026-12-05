package me.mudkipx.macfullscreenfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Unique private int macfullscreenfix$lastWidth;
    @Unique private int macfullscreenfix$lastHeight;

    // 26.1.x clears Window.isResized before polling events, including on its first
    // frame. A Cocoa resize delivered before that reset still changed the framebuffer.
    // 26.2 presents through a GPU surface and has no such call site.
    @ModifyExpressionValue(method = "extractWindow()V", require = 0, expect = 0, remap = false,
            at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;isResized()Z"))
    private boolean macfullscreenfix$checkFramebufferSize(boolean resized) {
        Window window = Minecraft.getInstance().getWindow();
        int width = window.getWidth();
        int height = window.getHeight();
        if (window.isMinimized() || width <= 0 || height <= 0) {
            return resized;
        }
        boolean changed = width != macfullscreenfix$lastWidth || height != macfullscreenfix$lastHeight;
        macfullscreenfix$lastWidth = width;
        macfullscreenfix$lastHeight = height;
        return resized || (changed && window.isFullscreen());
    }
}
