package me.mudkipx.macfullscreenfix;

import java.util.function.LongSupplier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

public final class StartupWindow {
    // Among the supported releases only 26.2 already creates the window hidden
    // and explicitly shows the selected graphics backend's window later.
    static final boolean VANILLA_SHOWS_WINDOW = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow()
            .getMetadata().getVersion().getFriendlyString().equals("26.2");

    private StartupWindow() {}

    static boolean wantsFullscreen(boolean launchFlag) {
        Minecraft client = Minecraft.getInstance();
        return launchFlag || (client != null && client.options != null && client.options.fullscreen().get());
    }

    public static long create(boolean launchFlag, LongSupplier createWindow) {
        if (VANILLA_SHOWS_WINDOW || !wantsFullscreen(launchFlag)) {
            return createWindow.getAsLong();
        }
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        try {
            return createWindow.getAsLong();
        } finally {
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_TRUE);
        }
    }
}
