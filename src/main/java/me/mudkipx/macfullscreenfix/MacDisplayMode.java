package me.mudkipx.macfullscreenfix;

import com.mojang.blaze3d.platform.VideoMode;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeCocoa;
import org.lwjgl.glfw.GLFWVidMode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Changes the monitor timing independently of the NSWindow's native fullscreen Space. */
final class MacDisplayMode implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger("Mac Fullscreen Fix");
    private static final int VALID_AND_SAFE = 0x03;
    private static final int INTERLACED_OR_STRETCHED = 0x40 | 0x800;

    private int display;
    private Pointer desktopMode;
    private int appliedModeId;
    private int lastSetError;
    private boolean reportedRestoreFailure;

    boolean apply(int screen, VideoMode requested) {
        if (desktopMode != null && display != screen && !restore()) {
            return false;
        }

        Pointer current = Quartz.API.CGDisplayCopyDisplayMode(screen);
        if (current == null) {
            return false;
        }
        try {
            int currentId = modeId(current);
            if (desktopMode != null && currentId != appliedModeId) {
                // A new desktop configuration superseded our change.
                forgetDesktopMode();
            }
            Pointer modes = Quartz.API.CGDisplayCopyAllDisplayModes(screen, null);
            if (modes == null) {
                return false;
            }
            try {
                Pointer selected = findMode(modes, screen, requested, current);
                if (selected == null) {
                    LOGGER.warn("Display {} does not offer fullscreen mode {}", screen, requested);
                    return restore();
                }
                int selectedId = modeId(selected);
                if (selectedId == currentId) {
                    lastSetError = 0;
                    return true;
                }
                int error = Quartz.API.CGDisplaySetDisplayMode(screen, selected, null);
                if (error != 0) {
                    if (error != lastSetError) {
                        LOGGER.warn("Could not apply fullscreen mode {} on display {} (CGError {})", requested, screen, error);
                        lastSetError = error;
                    }
                    restore();
                    return false;
                }
                lastSetError = 0;
                if (desktopMode == null) {
                    desktopMode = current;
                    current = null; // Transfer ownership of the copy to the fullscreen session.
                    display = screen;
                }
                appliedModeId = selectedId;
                return true;
            } finally {
                Foundation.API.CFRelease(modes);
            }
        } finally {
            if (current != null) {
                Foundation.API.CFRelease(current);
            }
        }
    }

    private Pointer findMode(Pointer modes, int screen, VideoMode requested, Pointer current) {
        Pointer desktop = desktopMode != null ? desktopMode : current;
        long desktopWidth = Quartz.API.CGDisplayModeGetWidth(desktop);
        long desktopPixels = Quartz.API.CGDisplayModeGetPixelWidth(desktop);
        int currentId = modeId(current);
        boolean advertised = glfwOffers(screen, requested);
        Pointer best = null;
        int bestScore = -1;
        long count = Foundation.API.CFArrayGetCount(modes);

        for (long index = 0; index < count; index++) {
            Pointer mode = Foundation.API.CFArrayGetValueAtIndex(modes, index);
            int flags = Quartz.API.CGDisplayModeGetIOFlags(mode);
            if ((flags & VALID_AND_SAFE) != VALID_AND_SAFE || (flags & INTERLACED_OR_STRETCHED) != 0
                    || Quartz.API.CGDisplayModeGetWidth(mode) != requested.getWidth()
                    || Quartz.API.CGDisplayModeGetHeight(mode) != requested.getHeight()) {
                continue;
            }

            // GLFW lists Core Graphics widths in points and rounds Hz. For a zero-Hz
            // mode GLFW supplies its own rate, so only accept a tuple it actually lists.
            long hz = Math.round(Quartz.API.CGDisplayModeGetRefreshRate(mode));
            boolean exactHz = hz == requested.getRefreshRate();
            if (!exactHz && !(hz == 0 && advertised)) {
                continue;
            }
            // Break ties between identical slider entries by preserving Retina scaling,
            // then by avoiding a switch when that mode is already active.
            boolean sameDensity = Quartz.API.CGDisplayModeGetPixelWidth(mode) * desktopWidth
                    == desktopPixels * requested.getWidth();
            int score = (exactHz ? 4 : 0) + (sameDensity ? 2 : 0) + (modeId(mode) == currentId ? 1 : 0);
            if (score > bestScore) {
                bestScore = score;
                best = mode;
            }
        }
        return best;
    }

    private static boolean glfwOffers(int screen, VideoMode requested) {
        PointerBuffer monitors = GLFW.glfwGetMonitors();
        if (monitors == null) {
            return false;
        }
        for (int i = monitors.position(); i < monitors.limit(); i++) {
            long monitor = monitors.get(i);
            if (GLFWNativeCocoa.glfwGetCocoaMonitor(monitor) != screen) {
                continue;
            }
            GLFWVidMode.Buffer modes = GLFW.glfwGetVideoModes(monitor);
            if (modes != null) {
                for (int j = modes.position(); j < modes.limit(); j++) {
                    GLFWVidMode mode = modes.get(j);
                    if (mode.width() == requested.getWidth() && mode.height() == requested.getHeight()
                            && mode.refreshRate() == requested.getRefreshRate()) {
                        return true;
                    }
                }
            }
            break;
        }
        return false;
    }

    boolean restore() {
        if (desktopMode == null) {
            return true;
        }
        if (Quartz.API.CGDisplayIsOnline(display) != 0) {
            Pointer current = Quartz.API.CGDisplayCopyDisplayMode(display);
            if (current == null) {
                return false;
            }
            try {
                int id = modeId(current);
                if (id == appliedModeId && id != modeId(desktopMode)) {
                    int error = Quartz.API.CGDisplaySetDisplayMode(display, desktopMode, null);
                    if (error != 0) {
                        if (!reportedRestoreFailure) {
                            LOGGER.warn("Could not restore desktop mode on display {} (CGError {})", display, error);
                            reportedRestoreFailure = true;
                        }
                        return false;
                    }
                }
            } finally {
                Foundation.API.CFRelease(current);
            }
        }
        forgetDesktopMode();
        return true;
    }

    private static int modeId(Pointer mode) {
        return Quartz.API.CGDisplayModeGetIODisplayModeID(mode);
    }

    private void forgetDesktopMode() {
        Foundation.API.CFRelease(desktopMode);
        desktopMode = null;
        reportedRestoreFailure = false;
    }

    @Override
    public void close() {
        if (!restore()) {
            // Core Graphics also reverts app-scoped changes when the process terminates.
            forgetDesktopMode();
        }
    }

    interface Quartz extends Library {
        Quartz API = Native.load("/System/Library/Frameworks/CoreGraphics.framework/CoreGraphics", Quartz.class);
        Pointer CGDisplayCopyDisplayMode(int display);
        Pointer CGDisplayCopyAllDisplayModes(int display, Pointer options);
        int CGDisplaySetDisplayMode(int display, Pointer mode, Pointer options);
        int CGDisplayIsOnline(int display);
        int CGDisplayModeGetIODisplayModeID(Pointer mode);
        int CGDisplayModeGetIOFlags(Pointer mode);
        long CGDisplayModeGetWidth(Pointer mode);
        long CGDisplayModeGetHeight(Pointer mode);
        long CGDisplayModeGetPixelWidth(Pointer mode);
        double CGDisplayModeGetRefreshRate(Pointer mode);
    }

    interface Foundation extends Library {
        Foundation API = Native.load("/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation", Foundation.class);
        long CFArrayGetCount(Pointer array);
        Pointer CFArrayGetValueAtIndex(Pointer array, long index);
        void CFRelease(Pointer value);
    }
}
