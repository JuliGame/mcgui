package ai.resourcepack.ui.framework.api;

import org.bukkit.Location;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;

/**
 * MC GUI's framework: pictures in vanilla Minecraft, drawn on walls of maps and in fullscreen views that a
 * player sits at and drives with their mouse. A plugin draws into a {@link Canvas}; the engine gets it
 * to the players looking at it, changed tiles only, in full colour for players with its resource pack.
 *
 * <pre>{@code
 * UIFramework engine = UIFramework.get();
 * Canvas canvas = engine.canvas(4, 3);           // 512 x 384 pixels
 * canvas.draw(myImage, 0, 0);
 * engine.placeWall(topLeft, BlockFace.SOUTH, 4, 3, viewer -> canvas);
 * }</pre>
 */
public interface UIFramework {
    /** The running engine. Depend on the {@code MCGUI} plugin to have it enabled first. */
    static UIFramework get() {
        UIFramework engine = Holder.engine;
        if (engine == null) throw new IllegalStateException("MC GUI is not enabled");
        return engine;
    }

    /** A blank canvas [cols] × [rows] maps big (128 × 128 pixels each). */
    Canvas canvas(int cols, int rows);

    /**
     * Puts up a wall of [cols] × [rows] maps with its top-left map in block [topLeft], facing [facing]
     * (north, south, east or west). The frames are invisible and nothing can break them; they are not
     * saved with the world, so place it again after a restart.
     */
    WallScreen placeWall(Location topLeft, BlockFace facing, int cols, int rows, WallContent content);

    /**
     * Seats [player] at a fullscreen view of [content]'s canvas. Their view switches once the picture
     * has reached them; until then they see the world. Any view they already had closes first.
     *
     * @throws IllegalStateException if there is no room for the view where they are, or [player] has not loaded the
     *                               resource pack, which every view needs (it is offered to them again)
     */
    View openView(Player player, ViewContent content, ViewOptions options);

    /** [player]'s open view, or null. */
    View viewOf(Player player);

    /** Whether [player] has the engine's resource pack loaded (full colour, smooth pointer). */
    boolean hasPack(Player player);

    /** Bytes of map data sent since the engine started. */
    long bytesSent();

    /**
     * Runs tasks on the server thread as soon as it is free, the way the server handles players'
     * packets: between ticks that is at once, where the Bukkit scheduler would wait for the next tick
     * (up to 50 ms). For work that must be on the server thread but should not wait, such as asking
     * for the next picture once one is drawn.
     */
    java.util.concurrent.Executor serverThread();

    /**
     * Puts these maps in the resource pack, in place of all it had, for {@link AimContent}: at once in MC GUI's own, which a
     * pack plugin takes up when it next builds the server's ({@code /nexo reload}). Kept over restarts. Returns at once.
     */
    void aims(java.util.List<AimMap> maps);

    /** Whether the resource pack this server's players are sent has [map] exactly as it is, so a view over it can open. */
    boolean aimReady(AimMap map);

    /** Set by the plugin itself; not for other plugins. */
    final class Holder {
        private Holder() {}

        static volatile UIFramework engine;

        public static void set(UIFramework e) {
            engine = e;
        }
    }
}
