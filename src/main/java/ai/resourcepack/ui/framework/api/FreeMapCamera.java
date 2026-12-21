package ai.resourcepack.ui.framework.api;

import org.bukkit.entity.Player;

/**
 * The camera of a FreeMap: a map in miniature lying under the player's own eye, which MC GUI's text shaders draw flat on
 * the screen and move, on the client itself, as the player looks round. FreeMap calls this by reflection, so the names and
 * signatures here do not change within a {@link #version}. Call everything on the server thread; with MC GUI not enabled
 * every answer is no.
 */
public final class FreeMapCamera {
    private FreeMapCamera() {}

    /** What answers for this class while MC GUI is enabled. */
    public interface Backend {
        boolean shadersReady(Player player);

        boolean viewOpen(Player player);

        boolean mark(Player player, int level);

        void release(Player player);

        /** See {@link FreeMapCamera#hideHud}. A backend without it hides nothing. */
        default void hideHud(Player player, boolean scoreboard, boolean bossBars, boolean actionBar) { }

        /** See {@link FreeMapCamera#showHud}. */
        default void showHud(Player player) { }
    }

    private static volatile Backend backend;

    /** For MC GUI itself: what answers from now on, or null for nothing. */
    public static void backend(Backend b) {
        backend = b;
    }

    /** This API's version, and that of the marks the shaders look for. */
    public static int version() {
        return 1;
    }

    /** Whether [player] has MC GUI's pack loaded and a client whose shaders have FreeMap's branch (26.1 to 26.3). */
    public static boolean shadersReady(Player player) {
        Backend b = backend;
        return b != null && b.shadersReady(player);
    }

    /** Whether [player] has one of MC GUI's views open. */
    public static boolean viewOpen(Player player) {
        Backend b = backend;
        return b != null && b.viewOpen(player);
    }

    /**
     * Moves [player]'s eye to the nearest height that marks it as a FreeMap's camera with sensitivity [level] (0 to 63:
     * 2.2 × 2^((level - 32) / 8) GUI pixels a degree) and holds them floating there. x, z and rotation are left alone.
     * Call it again to change the level. False, and nothing changed, if there is no room or a view is open. Opening a view
     * lets go of them, and so do dying, changing world and leaving.
     */
    public static boolean mark(Player player, int level) {
        if (level < 0 || level > 63) throw new IllegalArgumentException("level must be 0 to 63: " + level);
        Backend b = backend;
        return b != null && b.mark(player, level);
    }

    /**
     * While [player]'s map is open, hides from them the sidebar scoreboard, boss bars and/or action bar other plugins
     * draw, by packets in their own connection (as a view does, {@link HudParts}): what the server sends meanwhile is kept
     * and {@link #showHud} sends it. Works with either way of showing the map, camera or not. Nothing while one of MC GUI's
     * views is open (the view hides its own); added within version 1, so look it up as optional.
     */
    public static void hideHud(Player player, boolean scoreboard, boolean bossBars, boolean actionBar) {
        Backend b = backend;
        if (b != null) b.hideHud(player, scoreboard, bossBars, actionBar);
    }

    /** Ends {@link #hideHud}: what was kept is sent. Nothing if nothing is hidden or one of MC GUI's views is open. */
    public static void showHud(Player player) {
        Backend b = backend;
        if (b != null) b.showHud(player);
    }

    /** Lets go of [player], who is <b>not</b> moved: putting them back is the caller's. Nothing if they are not held. */
    public static void release(Player player) {
        Backend b = backend;
        if (b != null) b.release(player);
    }
}
