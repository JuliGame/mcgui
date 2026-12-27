package ai.resourcepack.ui.framework.world;

import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.List;

/** Where, and how big, a player has room to be held still for a view under a low ceiling or beside a fence. */
final class ViewFit {
    /** The smallest a player is made to fit, of their size: crawling under a one-block ceiling takes 0.31. */
    private static final double MIN_SHRINK = 0.3;

    private ViewFit() {
    }

    /**
     * How much of their size a player with their feet at [feet] may have for {@code Views.clientEye}, all of it first, then what
     * puts their eye on a half-block without lifting them: at full size it takes 2.68 free blocks, so there is no spot
     * under an ordinary two-block ceiling.
     * ponytail: everyone near sees them that much smaller (0.93 on a whole block) while the view is open.
     */
    static List<Double> sizes(double feet, float scale) {
        List<Double> out = new ArrayList<>(List.of(1.0));
        double full = 1.62f * scale;
        // A hair over the floor, so rounding never puts them in it.
        double from = feet + 0.001;
        for (double eye = Math.floor(from + full - 0.5) + 0.5; (eye - from) / full >= MIN_SHRINK; eye--) out.add((eye - from) / full);
        return out;
    }

    /** The blocks (x and z) [box] stands on, [own] first: beside a fence or a pane the middle of a player's own block is not free. */
    static List<int[]> columns(BoundingBox box, int[] own) {
        List<int[]> out = new ArrayList<>(List.of(own));
        for (int x = (int) Math.floor(box.getMinX()); x <= (int) Math.floor(box.getMaxX()); x++) {
            for (int z = (int) Math.floor(box.getMinZ()); z <= (int) Math.floor(box.getMaxZ()); z++) {
                if (x != own[0] || z != own[1]) out.add(new int[]{x, z});
            }
        }
        return out;
    }
}
