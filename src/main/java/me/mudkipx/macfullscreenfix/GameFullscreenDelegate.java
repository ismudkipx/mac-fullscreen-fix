package me.mudkipx.macfullscreenfix;

import ca.weblite.objc.NSObject;
import ca.weblite.objc.Proxy;
import ca.weblite.objc.RuntimeUtils;
import ca.weblite.objc.annotations.Msg;
import com.sun.jna.Pointer;

/** Supplies native Space presentation options for game-initiated fullscreen only. */
public final class GameFullscreenDelegate extends NSObject implements AutoCloseable {
    private static final Pointer OPTIONS = RuntimeUtils.sel("window:willUseFullScreenPresentationOptions:");
    private static final long AUTO_HIDE_DOCK = 1L;
    private static final long HIDE_DOCK = 1L << 1;
    private static final long AUTO_HIDE_MENU = 1L << 2;
    private static final long HIDE_MENU = 1L << 3;
    private static final long FULL_SCREEN = 1L << 10;
    private static final long AUTO_HIDE_TOOLBAR = 1L << 11;
    private final Pointer window;

    GameFullscreenDelegate(Pointer window) {
        this.window = window;
        Pointer delegate = RuntimeUtils.msgPointer(window, "delegate");
        RuntimeUtils.msg(delegate, "retain");
        init(delegate);
        RuntimeUtils.msg(window, "setDelegate:", getPeer());
    }

    @Msg(selector = "window:willUseFullScreenPresentationOptions:", signature = "Q@:@Q")
    public long presentationOptions(Proxy sender, long proposed) {
        if ((RuntimeUtils.msg(parent, "respondsToSelector:", OPTIONS) & 0xff) != 0) {
            proposed = RuntimeUtils.msg(parent, OPTIONS, sender.getPeer(), proposed);
        }
        return hideSystemBars(proposed) | FULL_SCREEN;
    }

    static long hideSystemBars(long options) {
        return (options & ~(AUTO_HIDE_DOCK | AUTO_HIDE_MENU | AUTO_HIDE_TOOLBAR)) | HIDE_DOCK | HIDE_MENU;
    }

    @Override
    public boolean respondsToSelector(long selector) {
        return selector == Pointer.nativeValue(OPTIONS)
                || (RuntimeUtils.msg(parent, "respondsToSelector:", new Pointer(selector)) & 0xff) != 0;
    }

    @Override
    public void forwardInvocationToParent(long invocation) {
        // Keep GLFW's original receiver, native argument types and return value.
        RuntimeUtils.msg(new Pointer(invocation), "invokeWithTarget:", parent);
    }

    @Override
    public void close() {
        if (getPeer().equals(RuntimeUtils.msgPointer(window, "delegate"))) {
            RuntimeUtils.msg(window, "setDelegate:", parent);
        }
        RuntimeUtils.msg(getPeer(), "release");
        RuntimeUtils.msg(parent, "release");
    }
}
