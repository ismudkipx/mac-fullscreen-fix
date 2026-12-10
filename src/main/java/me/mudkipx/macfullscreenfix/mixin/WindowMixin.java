package me.mudkipx.macfullscreenfix.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.util.Optional;
import me.mudkipx.macfullscreenfix.CocoaFullscreen;
import me.mudkipx.macfullscreenfix.ExclusiveWindow;
import net.minecraft.client.Minecraft;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Window.class)
abstract class WindowMixin {
    // Mojang renamed this private GLFW handle after 1.20. Its Fabric intermediary name is stable.
    @Shadow(aliases = "handle") @Final private long window;
    @Shadow private boolean fullscreen;
    @Shadow private boolean actuallyFullscreen;
    @Shadow public abstract Optional<VideoMode> getPreferredFullscreenVideoMode();
    @Unique private CocoaFullscreen macfullscreenfix$cocoa;
    @Unique private boolean macfullscreenfix$syncOption;

    // Create and center a normal, resizable GLFW window even for --fullscreen. The first
    // setMode call then applies vanilla's initial window geometry before callbacks are installed.
    @ModifyExpressionValue(method = {"<init>", "setMode"}, at = @At(
            value = "FIELD", target = "Lcom/mojang/blaze3d/platform/Window;fullscreen:Z", opcode = Opcodes.GETFIELD))
    private boolean macfullscreenfix$useWindowedDisplayMode(boolean requested) {
        return false;
    }

    @Inject(method = "<init>", at = @At("RETURN"), remap = false)
    private void macfullscreenfix$attach(CallbackInfo ci) {
        macfullscreenfix$cocoa = new CocoaFullscreen(window, fullscreen,
                this::getPreferredFullscreenVideoMode, this::macfullscreenfix$systemChanged,
                (Object) this instanceof ExclusiveWindow exclusive ? exclusive : null);
    }

    // Vanilla has now chosen fullscreen, windowed recovery or a clean-start fallback.
    @Inject(method = "setDefaultErrorCallback", at = @At("RETURN"))
    private void macfullscreenfix$initialShow(CallbackInfo ci) {
        macfullscreenfix$cocoa.prepareInitialShow();
    }

    @Inject(method = "setMode", at = @At("HEAD"), cancellable = true)
    private void macfullscreenfix$setMode(CallbackInfo ci) {
        if (macfullscreenfix$cocoa != null) {
            // Vanilla also calls setMode when committing the fullscreen resolution slider.
            macfullscreenfix$cocoa.request(fullscreen);
            ci.cancel();
        }
    }

    @Inject(method = "toggleFullScreen", at = @At("RETURN"))
    private void macfullscreenfix$toggle(CallbackInfo ci) {
        macfullscreenfix$cocoa.request(fullscreen);
    }

    @Inject(method = "setWindowed", at = @At("HEAD"))
    private void macfullscreenfix$resizeWindowed(int width, int height, CallbackInfo ci) {
        macfullscreenfix$cocoa.setWindowed(width, height);
    }

    @Unique
    private void macfullscreenfix$systemChanged(boolean value) {
        fullscreen = value;
        actuallyFullscreen = value;
        macfullscreenfix$syncOption = true;
    }

    // shouldClose runs once per game frame on every supported version, including in menus.
    @Inject(method = "shouldClose", at = @At("HEAD"))
    private void macfullscreenfix$update(CallbackInfoReturnable<Boolean> cir) {
        macfullscreenfix$cocoa.update();
        if (macfullscreenfix$syncOption) {
            macfullscreenfix$syncOption = false;
            Minecraft client = Minecraft.getInstance();
            if (client.options.fullscreen().get() != fullscreen) {
                client.options.fullscreen().set(fullscreen);
                client.options.save();
            }
        }
    }

    @Inject(method = "close", at = @At("HEAD"), remap = false)
    private void macfullscreenfix$detach(CallbackInfo ci) {
        macfullscreenfix$cocoa.close();
        macfullscreenfix$cocoa = null;
    }
}
