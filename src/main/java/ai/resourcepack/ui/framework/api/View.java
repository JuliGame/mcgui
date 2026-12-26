package ai.resourcepack.ui.framework.api;

import org.bukkit.entity.Player;

/**
 * A fullscreen view: the player sits, their camera locks onto a picture only they can see, and their
 * mouse moves a pointer across it. Made with {@link UIFramework#openView}.
 */
public interface View {
    Player player();

    ViewContent content();

    int pointerX();

    int pointerY();

    /** Changes what the pointer looks like (a hand over a link, say). */
    void pointer(Pointer shape);

    Pointer pointer();

    /**
     * Rests the player's hotbar on [slot] (0 to 8) while they sit; they hold the slot they had again when they
     * get up. The wheel moves the hotbar one slot at a time, so the number keys of the resting slot and its two
     * neighbours read as the wheel (or nothing): rest it away from the number keys you listen for.
     */
    void restSlot(int slot);

    /** Whether the picture is on the player's screen yet (the view waits until it has arrived). */
    boolean shown();

    /**
     * Pictures the player's client switches to by itself when the pointer goes over part of the view ({@link HoverLayers});
     * null when this view has none (no resource pack, a pointer the server places, or {@code views.hover-layers} 0).
     */
    default HoverLayers layers() {
        return null;
    }

    /**
     * For an {@link AimContent}: shows [scene], sending only what differs. One of another map takes the place of the one
     * shown, its aim in its middle until {@link #aimAt}. False if the resource pack has not that map. Server thread.
     */
    default boolean scene(AimContent.Scene scene) {
        return false;
    }

    /** For an {@link AimContent}: what hangs beside the spot aimed at. Null for any other. */
    default AimCards cards() {
        return null;
    }

    /** For an {@link AimContent}: turns the player so that they aim at spot [spot]. */
    default void aimAt(int spot) {}

    /**
     * For an {@link AimContent}: opens fold [fold] of its map ({@link AimMap#folds}; -1 for none) in place of the one open, at
     * once for {@link AimContent#aimed}. The rest makes room over a few ticks, that fold's spot staying where it is in the
     * window. Its spots are numbered on from the map's own. Another map comes with none open. Server thread.
     */
    default void unfold(int fold) {}

    /** The fold open now, -1 for none. */
    default int unfolded() {
        return -1;
    }

    boolean open();

    void close();
}
