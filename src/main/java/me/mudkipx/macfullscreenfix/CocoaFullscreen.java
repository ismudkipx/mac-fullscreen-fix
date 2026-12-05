package me.mudkipx.macfullscreenfix;

import ca.weblite.objc.NSObject;
import ca.weblite.objc.Proxy;
import ca.weblite.objc.RuntimeUtils;
import ca.weblite.objc.annotations.Msg;
import com.mojang.blaze3d.platform.VideoMode;
import com.sun.jna.Pointer;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeCocoa;

public final class CocoaFullscreen extends NSObject implements AutoCloseable {
    private static final String WILL_ENTER = "NSWindowWillEnterFullScreenNotification";
    private static final String DID_ENTER = "NSWindowDidEnterFullScreenNotification";
    private static final String WILL_EXIT = "NSWindowWillExitFullScreenNotification";
    private static final String DID_EXIT = "NSWindowDidExitFullScreenNotification";
    private static final String FAILED_ENTER = "NSWindowDidFailToEnterFullScreenNotification";
    private static final String FAILED_EXIT = "NSWindowDidFailToExitFullScreenNotification";
    private static final String SCREEN_CHANGED = "NSWindowDidChangeScreenNotification";
    private static final String SPACE_CHANGED = "NSWorkspaceActiveSpaceDidChangeNotification";
    private static final long FULLSCREEN_STYLE_MASK = 1L << 14;
    private static final long TRANSITION_TIMEOUT = TimeUnit.SECONDS.toNanos(10);

    private final long glfwWindow;
    private final Pointer window;
    private final Pointer center;
    private final Pointer workspaceCenter;
    private final Supplier<Optional<VideoMode>> preferredMode;
    private final MacDisplayMode displayMode = new MacDisplayMode();
    private final Consumer<Boolean> systemChanged;
    private Optional<VideoMode> selectedMode;
    private boolean requested;
    private boolean actual;
    private Boolean transitionTarget;
    private long transitionStarted;
    private boolean displayModeDirty = true;
    private long retryDisplayModeAt;
    private int pendingWidth;
    private int pendingHeight;

    public CocoaFullscreen(long glfwWindow, boolean requested, Supplier<Optional<VideoMode>> preferredMode,
                           Consumer<Boolean> systemChanged) {
        super("NSObject");
        this.glfwWindow = glfwWindow;
        this.window = new Pointer(GLFWNativeCocoa.glfwGetCocoaWindow(glfwWindow));
        this.preferredMode = preferredMode;
        this.selectedMode = preferredMode.get();
        this.systemChanged = systemChanged;
        this.requested = requested;
        this.actual = readFullscreen();
        this.center = RuntimeUtils.msgPointer("NSNotificationCenter", "defaultCenter");
        Pointer selector = RuntimeUtils.sel("macFullscreenChanged:");
        for (String name : new String[] {WILL_ENTER, DID_ENTER, WILL_EXIT, DID_EXIT, FAILED_ENTER, FAILED_EXIT, SCREEN_CHANGED}) {
            RuntimeUtils.msg(center, "addObserver:selector:name:object:", getPeer(), selector, RuntimeUtils.str(name), window);
        }
        Pointer workspace = RuntimeUtils.msgPointer("NSWorkspace", "sharedWorkspace");
        workspaceCenter = RuntimeUtils.msgPointer(workspace, "notificationCenter");
        RuntimeUtils.msg(workspaceCenter, "addObserver:selector:name:object:", getPeer(), selector,
                RuntimeUtils.str(SPACE_CHANGED), Pointer.NULL);
    }

    public void request(boolean fullscreen) {
        requested = fullscreen;
        refreshDisplayMode();
        if (fullscreen) {
            // Capture the vanilla selection on entry or commit. Screen changes must
            // not commit a slider edit while the player is still in video settings.
            selectedMode = preferredMode.get();
            pendingWidth = 0;
        }
    }

    public void setWindowed(int width, int height) {
        request(false);
        pendingWidth = Math.max(1, width);
        pendingHeight = Math.max(1, height);
        applyWindowedSize();
    }

    // Called on the GLFW/AppKit main thread. AppKit owns the restore frame and the animation.
    public void update() {
        if (transitionTarget != null && System.nanoTime() - transitionStarted >= TRANSITION_TIMEOUT) {
            finish(readFullscreen());
        }
        updateDisplayMode();
        if (transitionTarget != null) {
            return;
        }
        if (actual == requested) {
            applyWindowedSize();
        } else if (GLFW.glfwGetWindowAttrib(glfwWindow, GLFW.GLFW_VISIBLE) == GLFW.GLFW_TRUE) {
            begin(requested);
            RuntimeUtils.msg(window, "toggleFullScreen:", Pointer.NULL);
        }
    }

    @Msg(selector = "macFullscreenChanged:", signature = "v@:@")
    public void fullscreenChanged(Proxy notification) {
        String name = RuntimeUtils.str(RuntimeUtils.msgPointer(notification.getPeer(), "name"));
        switch (name) {
            case WILL_ENTER, WILL_EXIT -> {
                boolean target = WILL_ENTER.equals(name);
                if (transitionTarget == null || transitionTarget != target) {
                    acceptSystemRequest(target);
                }
                begin(target);
            }
            case DID_ENTER -> finish(true);
            case DID_EXIT -> finish(false);
            case FAILED_ENTER, FAILED_EXIT -> finish(readFullscreen());
            case SCREEN_CHANGED, SPACE_CHANGED -> refreshDisplayMode();
        }
    }

    private boolean readFullscreen() {
        return (RuntimeUtils.msg(window, "styleMask") & FULLSCREEN_STYLE_MASK) != 0;
    }

    private void begin(boolean target) {
        transitionTarget = target;
        transitionStarted = System.nanoTime();
    }

    private void finish(boolean fullscreen) {
        actual = fullscreen;
        if (transitionTarget == null || transitionTarget != fullscreen) {
            acceptSystemRequest(fullscreen);
        }
        transitionTarget = null;
        refreshDisplayMode();
    }

    private void refreshDisplayMode() {
        displayModeDirty = true;
        retryDisplayModeAt = 0;
    }

    private void updateDisplayMode() {
        if (!displayModeDirty || (retryDisplayModeAt != 0 && System.nanoTime() - retryDisplayModeAt < 0)) {
            return;
        }
        // Core Graphics may post screen-change notifications synchronously. Leave any
        // newly posted refresh pending for the next frame, outside the AppKit callback.
        displayModeDirty = false;
        boolean done;
        if (!actual || !requested || transitionTarget != null || selectedMode.isEmpty()
                || (RuntimeUtils.msg(window, "isOnActiveSpace") & 0xff) == 0) {
            done = displayMode.restore();
        } else {
            Pointer screen = RuntimeUtils.msgPointer(window, "screen");
            Pointer description = RuntimeUtils.msgPointer(screen, "deviceDescription");
            Pointer number = RuntimeUtils.msgPointer(description, "objectForKey:", RuntimeUtils.str("NSScreenNumber"));
            int display = RuntimeUtils.msgInt(number, "unsignedIntValue");
            done = display != 0 && displayMode.apply(display, selectedMode.get());
        }
        if (!done) {
            displayModeDirty = true;
            retryDisplayModeAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        }
    }

    private void acceptSystemRequest(boolean target) {
        request(target);
        systemChanged.accept(target);
    }

    private void applyWindowedSize() {
        if (pendingWidth > 0 && !actual && !requested && transitionTarget == null) {
            int width = pendingWidth;
            pendingWidth = 0;
            GLFW.glfwSetWindowSize(glfwWindow, width, pendingHeight);
        }
    }

    @Override
    public void close() {
        RuntimeUtils.msg(center, "removeObserver:", getPeer());
        RuntimeUtils.msg(workspaceCenter, "removeObserver:", getPeer());
        displayMode.close();
        // NSObject(String) allocates both an Objective-C proxy and its backing NSObject.
        RuntimeUtils.msg(getPeer(), "release");
        RuntimeUtils.msg(parent, "release");
    }
}
