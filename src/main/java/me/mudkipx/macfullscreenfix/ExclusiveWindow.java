package me.mudkipx.macfullscreenfix;

import com.mojang.blaze3d.platform.VideoMode;
import java.util.Optional;

/** Implemented by Window only on versions with an exclusive fullscreen option. */
public interface ExclusiveWindow {
    boolean macfullscreenfix$prefersExclusive();
    boolean macfullscreenfix$enterExclusive(Optional<VideoMode> selected);
    boolean macfullscreenfix$restoreExclusiveMode();
    boolean macfullscreenfix$leaveExclusive();
    boolean macfullscreenfix$checkExclusiveDrawable();
}
