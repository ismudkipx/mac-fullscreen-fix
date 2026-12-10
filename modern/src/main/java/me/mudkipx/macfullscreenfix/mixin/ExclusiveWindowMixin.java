package me.mudkipx.macfullscreenfix.mixin;

import ca.weblite.objc.RuntimeUtils;
import com.sun.jna.Pointer;
import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import java.util.Optional;
import me.mudkipx.macfullscreenfix.ExclusiveWindow;
import me.mudkipx.macfullscreenfix.ExclusiveDisplayMode;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.glfw.GLFWNativeCocoa;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Window.class)
abstract class ExclusiveWindowMixin implements ExclusiveWindow {
    @Shadow public abstract long handle();
    @Shadow public abstract Monitor findBestMonitor();
    @Shadow private void onResize(long handle, int width, int height) { throw new AssertionError(); }
    @Shadow private void onFramebufferResize(long handle, int width, int height) { throw new AssertionError(); }
    @Unique private static final boolean macfullscreenfix$usesGpuSurface = FabricLoader.getInstance()
            .getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString().equals("26.2");
    @Unique private final ExclusiveDisplayMode macfullscreenfix$displayMode = new ExclusiveDisplayMode();
    @Unique private VideoMode macfullscreenfix$desktopMode;
    @Unique private int macfullscreenfix$previousAutoIconify = -1;
    @Unique private boolean macfullscreenfix$previousHidesOnDeactivate;
    @Unique private int macfullscreenfix$windowX, macfullscreenfix$windowY;
    @Unique private int macfullscreenfix$windowWidth, macfullscreenfix$windowHeight;

    @Override
    public boolean macfullscreenfix$prefersExclusive() {
        return Minecraft.getInstance().options.exclusiveFullscreen().get();
    }

    @Override
    public boolean macfullscreenfix$enterExclusive(Optional<VideoMode> selected) {
        Monitor monitor = findBestMonitor();
        if (monitor == null) {
            return false;
        }
        long display = ((MonitorAccessor) (Object) monitor).macfullscreenfix$monitor();
        GLFWVidMode mode = GLFW.glfwGetVideoMode(display);
        if (mode == null) {
            return false;
        }
        long window = handle();
        if (GLFW.glfwGetWindowMonitor(window) == 0) {
            macfullscreenfix$desktopMode = new VideoMode(mode);
            int[] x = new int[1], y = new int[1];
            GLFW.glfwGetWindowPos(window, x, y);
            macfullscreenfix$windowX = x[0];
            macfullscreenfix$windowY = y[0];
            GLFW.glfwGetWindowSize(window, x, y);
            macfullscreenfix$windowWidth = x[0];
            macfullscreenfix$windowHeight = y[0];
        }
        // "Current" means the desktop mode before this exclusive session, even after slider edits.
        VideoMode desktop = macfullscreenfix$desktopMode;
        if (desktop == null) {
            return false;
        }
        VideoMode timing = selected.orElse(desktop);
        int width = timing.getWidth(), height = timing.getHeight(), hz = timing.getRefreshRate();
        if (!macfullscreenfix$displayMode.prepare(GLFWNativeCocoa.glfwGetCocoaMonitor(display), selected)) {
            return false;
        }
        // Match 26.3's SDL_VIDEO_MINIMIZE_ON_FOCUS_LOSS=0 during the exclusive session.
        Pointer cocoaWindow = new Pointer(GLFWNativeCocoa.glfwGetCocoaWindow(window));
        if (macfullscreenfix$previousAutoIconify < 0) {
            macfullscreenfix$previousHidesOnDeactivate = (RuntimeUtils.msg(cocoaWindow, "hidesOnDeactivate") & 0xff) != 0;
            macfullscreenfix$previousAutoIconify = GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_AUTO_ICONIFY);
        }
        boolean entered = false;
        try {
            // AppKit orders the exclusive window out and back in as the application changes.
            // This keeps the high-level game window from covering the newly active application.
            RuntimeUtils.msg(cocoaWindow, "setHidesOnDeactivate:", 1L);
            GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_AUTO_ICONIFY, GLFW.GLFW_FALSE);
            GLFW.glfwSetWindowMonitor(window, display, 0, 0, width, height, hz);
            entered = GLFW.glfwGetWindowMonitor(window) == display && macfullscreenfix$restoreExclusiveMode();
            return entered;
        } finally {
            if (!entered) {
                macfullscreenfix$restoreFocusBehavior(window);
            }
        }
    }

    @Override
    public boolean macfullscreenfix$restoreExclusiveMode() {
        long window = handle();
        long monitor = GLFW.glfwGetWindowMonitor(window);
        if (monitor == 0 || !macfullscreenfix$displayMode.applyTarget(GLFWNativeCocoa.glfwGetCocoaMonitor(monitor))) {
            return false;
        }
        macfullscreenfix$displayMode.fitWindowToTarget(window);
        macfullscreenfix$refreshFramebuffer();
        return GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) == GLFW.GLFW_TRUE;
    }

    @Unique
    private void macfullscreenfix$restoreFocusBehavior(long window) {
        if (macfullscreenfix$previousAutoIconify >= 0) {
            GLFW.glfwSetWindowAttrib(window, GLFW.GLFW_AUTO_ICONIFY, macfullscreenfix$previousAutoIconify);
            Pointer cocoaWindow = new Pointer(GLFWNativeCocoa.glfwGetCocoaWindow(window));
            RuntimeUtils.msg(cocoaWindow, "setHidesOnDeactivate:", macfullscreenfix$previousHidesOnDeactivate ? 1L : 0L);
            macfullscreenfix$previousAutoIconify = -1;
        }
    }

    @Override
    public boolean macfullscreenfix$leaveExclusive() {
        long window = handle();
        if (GLFW.glfwGetWindowMonitor(window) != 0) {
            GLFW.glfwSetWindowMonitor(window, 0L, macfullscreenfix$windowX, macfullscreenfix$windowY,
                    Math.max(1, macfullscreenfix$windowWidth), Math.max(1, macfullscreenfix$windowHeight), GLFW.GLFW_DONT_CARE);
            if (GLFW.glfwGetWindowMonitor(window) != 0) {
                return false;
            }
        }
        macfullscreenfix$restoreFocusBehavior(window);
        macfullscreenfix$displayMode.close();
        macfullscreenfix$refreshFramebuffer();
        return true;
    }

    @Override
    public boolean macfullscreenfix$checkExclusiveDrawable() {
        long window = handle();
        if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_ICONIFIED) != 0
                || GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_FOCUSED) == 0) {
            return true;
        }
        if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) == 0) {
            return false;
        }
        if (macfullscreenfix$displayMode.fitWindowToTarget(window)) {
            macfullscreenfix$refreshFramebuffer();
        }
        int[] width = new int[1], height = new int[1];
        int[] pixelsWide = new int[1], pixelsHigh = new int[1];
        GLFW.glfwGetWindowSize(window, width, height);
        GLFW.glfwGetFramebufferSize(window, pixelsWide, pixelsHigh);
        if (!macfullscreenfix$displayMode.matchesDrawable(width[0], height[0], pixelsWide[0], pixelsHigh[0])) {
            return false;
        }
        Window gameWindow = (Window) (Object) this;
        if (gameWindow.getWidth() != pixelsWide[0] || gameWindow.getHeight() != pixelsHigh[0]) {
            macfullscreenfix$refreshFramebuffer();
        }
        return true;
    }

    @Inject(method = "close", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwDestroyWindow(J)V",
            shift = At.Shift.AFTER, remap = false))
    private void macfullscreenfix$restoreDesktopAfterGlfw(CallbackInfo ci) {
        macfullscreenfix$displayMode.close();
    }

    @Unique
    private void macfullscreenfix$refreshFramebuffer() {
        int[] width = new int[1], height = new int[1];
        GLFW.glfwGetWindowSize(handle(), width, height);
        onResize(handle(), width[0], height[0]);
        GLFW.glfwGetFramebufferSize(handle(), width, height);
        // Use the version's real resize callback (including GPU surface invalidation on 26.2).
        Window window = (Window) (Object) this;
        boolean sameSize = window.getWidth() == width[0] && window.getHeight() == height[0];
        onFramebufferResize(handle(), width[0], height[0]);
        if (macfullscreenfix$usesGpuSurface && sameSize && width[0] > 0 && height[0] > 0) {
            // A refresh-rate-only switch can invalidate the 26.2 surface without a resize event.
            Minecraft.getInstance().framebufferSizeChanged();
        }
    }
}
