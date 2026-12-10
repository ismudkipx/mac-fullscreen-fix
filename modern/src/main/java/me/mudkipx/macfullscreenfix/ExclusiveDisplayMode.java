package me.mudkipx.macfullscreenfix;

import com.mojang.blaze3d.platform.VideoMode;
import ca.weblite.objc.RuntimeUtils;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import java.util.Optional;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeCocoa;
import org.slf4j.LoggerFactory;

import static me.mudkipx.macfullscreenfix.MacDisplayMode.Foundation;
import static me.mudkipx.macfullscreenfix.MacDisplayMode.Quartz;

/** Keeps the exact macOS modes alive across GLFW's monitor switch, which only takes points and Hz. */
public final class ExclusiveDisplayMode implements AutoCloseable {
    private int display;
    private Pointer desktop;
    private Pointer target;
    private Optional<VideoMode> requestedPixels = Optional.empty();
    private int glfwModeId;
    private int appliedModeId;

    public boolean prepare(int screen, Optional<VideoMode> selection) {
        if (desktop == null) {
            desktop = Quartz.API.CGDisplayCopyDisplayMode(screen);
            if (desktop == null) {
                return false;
            }
            display = screen;
            glfwModeId = appliedModeId = id(desktop);
        }
        if (display != screen) {
            return false;
        }
        releaseTarget();
        requestedPixels = selection;
        if (selection.isEmpty()) {
            target = desktop;
        }
        return true;
    }

    private Pointer copyPixelMode(Pointer current, VideoMode request) {
        long hz = Math.round(Quartz.API.CGDisplayModeGetRefreshRate(current));
        if (Quartz.API.CGDisplayModeGetPixelWidth(current) == request.getWidth()
                && Quartz.API.CGDisplayModeGetPixelHeight(current) == request.getHeight()
                && (hz == request.getRefreshRate() || (hz == 0 && MacDisplayMode.glfwOffers(display, request)))) {
            // GLFW may already have applied a low-resolution mode omitted from the default mode list.
            return Foundation.API.CFRetain(current);
        }
        Pointer key = NativeLibrary.getInstance("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics")
                .getGlobalVariableAddress("kCGDisplayShowDuplicateLowResolutionModes").getPointer(0);
        Pointer options = RuntimeUtils.msgPointer("NSDictionary", "dictionaryWithObject:forKey:",
                RuntimeUtils.msgPointer("NSNumber", "numberWithBool:", 1L), key);
        Pointer modes = Quartz.API.CGDisplayCopyAllDisplayModes(display, options);
        if (modes == null) {
            return null;
        }
        try {
            Pointer mode = MacDisplayMode.findMode(modes, display, request, current, desktop, true);
            return mode == null ? null : Foundation.API.CFRetain(mode);
        } finally {
            Foundation.API.CFRelease(modes);
        }
    }

    public boolean applyTarget(int screen) {
        if (desktop == null || display != screen) {
            return false;
        }
        Pointer current = Quartz.API.CGDisplayCopyDisplayMode(display);
        if (current == null) {
            return false;
        }
        try {
            int currentId = id(current);
            if (target == null) {
                glfwModeId = currentId;
                VideoMode request = requestedPixels.orElseThrow();
                target = copyPixelMode(current, request);
                if (target == null) {
                    LoggerFactory.getLogger("Mac Fullscreen Fix").warn("Display {} has no matching exclusive pixel mode for {}", screen, request);
                    return false;
                }
            }
            if (currentId != id(target)) {
                glfwModeId = currentId;
                if (Quartz.API.CGDisplaySetDisplayMode(display, target, null) != 0) {
                    return false;
                }
            }
            appliedModeId = id(target);
            return true;
        } finally {
            Foundation.API.CFRelease(current);
        }
    }

    /** GLFW sizes the borderless NSWindow before we restore the exact Core Graphics mode. */
    public boolean fitWindowToTarget(long handle) {
        long monitor = GLFW.glfwGetWindowMonitor(handle);
        if (target == null || monitor == 0 || GLFWNativeCocoa.glfwGetCocoaMonitor(monitor) != display) {
            return false;
        }
        int[] width = new int[1], height = new int[1];
        GLFW.glfwGetWindowSize(handle, width, height);
        long targetWidth = Quartz.API.CGDisplayModeGetWidth(target);
        long targetHeight = Quartz.API.CGDisplayModeGetHeight(target);
        if (width[0] == targetWidth && height[0] == targetHeight) {
            return false;
        }

        Pointer window = new Pointer(GLFWNativeCocoa.glfwGetCocoaWindow(handle));
        Pointer screen = RuntimeUtils.msgPointer(window, "screen");
        if (screen == null) {
            return false;
        }
        Pointer info = RuntimeUtils.msgPointer(screen, "deviceDescription");
        Pointer number = RuntimeUtils.msgPointer(info, "objectForKey:", RuntimeUtils.str("NSScreenNumber"));
        if (RuntimeUtils.msgInt(number, "unsignedIntValue") != display) {
            return false;
        }
        // Use the full NSScreen frame, including its origin on multi-monitor desktops.
        // NSInvocation passes the NSRect by value with the platform's Objective-C ABI.
        Pointer value = RuntimeUtils.msgPointer(screen, "valueForKey:", RuntimeUtils.str("frame"));
        if (value == null) {
            return false;
        }
        try (Memory rect = new Memory(4L * Double.BYTES); Memory redraw = new Memory(1)) {
            RuntimeUtils.msg(value, "getValue:size:", rect, rect.size());
            if (rect.getDouble(2L * Double.BYTES) != targetWidth || rect.getDouble(3L * Double.BYTES) != targetHeight) {
                // AppKit can still be updating the screen. Check again after the transition.
                return false;
            }
            Pointer setter = RuntimeUtils.sel("setFrame:display:");
            Pointer signature = RuntimeUtils.msgPointer(window, "methodSignatureForSelector:", setter);
            Pointer call = RuntimeUtils.msgPointer("NSInvocation", "invocationWithMethodSignature:", signature);
            redraw.setByte(0, (byte) 0);
            RuntimeUtils.msg(call, "setSelector:", setter);
            RuntimeUtils.msg(call, "setArgument:atIndex:", rect, 2L);
            RuntimeUtils.msg(call, "setArgument:atIndex:", redraw, 3L);
            RuntimeUtils.msg(call, "invokeWithTarget:", window);
            return true;
        }
    }

    public boolean matchesDrawable(int width, int height, int pixelsWide, int pixelsHigh) {
        if (target == null || width <= 0 || height <= 0 || pixelsWide <= 0 || pixelsHigh <= 0) {
            return false;
        }
        Pointer current = Quartz.API.CGDisplayCopyDisplayMode(display);
        if (current == null) {
            return false;
        }
        try {
            if (id(current) != id(target) || width != Quartz.API.CGDisplayModeGetWidth(target)
                    || height != Quartz.API.CGDisplayModeGetHeight(target)) {
                return false;
            }
            long pixelsX = Quartz.API.CGDisplayModeGetPixelWidth(target);
            long pixelsY = Quartz.API.CGDisplayModeGetPixelHeight(target);
            if (requestedPixels.isPresent()) {
                return pixelsWide == pixelsX && pixelsHigh == pixelsY;
            }
            // A smaller window at the correct backing scale can still occupy only a corner.
            return pixelsWide + 1L >= pixelsX && pixelsHigh + 1L >= pixelsY;
        } finally {
            Foundation.API.CFRelease(current);
        }
    }

    private static int id(Pointer mode) {
        return Quartz.API.CGDisplayModeGetIODisplayModeID(mode);
    }

    private void releaseTarget() {
        if (target != null && requestedPixels.isPresent()) {
            Foundation.API.CFRelease(target);
        }
        target = null;
    }

    @Override
    public void close() {
        if (desktop == null) {
            return;
        }
        if (Quartz.API.CGDisplayIsOnline(display) != 0) {
            Pointer current = Quartz.API.CGDisplayCopyDisplayMode(display);
            if (current != null) {
                try {
                    int mode = id(current);
                    if (mode != id(desktop) && (mode == glfwModeId || mode == appliedModeId)) {
                        int error = Quartz.API.CGDisplaySetDisplayMode(display, desktop, null);
                        if (error != 0) {
                            LoggerFactory.getLogger("Mac Fullscreen Fix").warn("Could not restore display {} (CGError {})", display, error);
                        }
                    }
                } finally {
                    Foundation.API.CFRelease(current);
                }
            }
        }
        releaseTarget();
        Foundation.API.CFRelease(desktop);
        desktop = null;
        requestedPixels = Optional.empty();
    }
}
