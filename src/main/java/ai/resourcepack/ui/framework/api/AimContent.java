package ai.resourcepack.ui.framework.api;

import java.util.List;

/**
 * A fullscreen view over an {@link AimMap}: the map lies behind the canvas, so the canvas is made transparent
 * ({@link Canvas#transparency}) and holds only what lies over it. It is 16 by 9 maps. The view's pointer is the aim:
 * {@link #pointer}, {@link #click} and {@link #scroll} are given it in canvas pixels from the canvas's own middle, past its
 * edges too; {@link #aimed} says which spot that is.
 */
public interface AimContent extends ViewContent {
    int COLS = 16, ROWS = 9;

    /** The light of a spot: none, white, its map's colour, or that with arcs of energy round it. */
    enum Glow { NONE, PALE, LIT, RADIANT }

    /** How one spot is shown: which of its pictures, and its light. */
    record Look(int picture, Glow glow) {}

    /**
     * What a map looks like now. [looks]: one per spot. [flows]: one per wire, {@link #COLD} for none, {@link #LIT}, or 0 to 1
     * for how far along it the colour has come. [zoom]: canvas pixels to a unit; a change glides. [inner]: one look for each
     * spot of each {@link AimMap#folds}; [counts]: which of its counts each fold's spot shows, -1 for none.
     */
    record Scene(AimMap map, List<Look> looks, List<Float> flows, double zoom, List<List<Look>> inner, List<Integer> counts) {
        public static final float COLD = -1, LIT = 2;

        public Scene(AimMap map, List<Look> looks, List<Float> flows, double zoom) {
            this(map, looks, flows, zoom, List.of(), List.of());
        }

        public Scene {
            inner = inner.stream().map(List::copyOf).toList();
            counts = List.copyOf(counts);
            if (inner.size() != map.folds().size() || counts.size() != inner.size()) throw new IllegalArgumentException("looks and a count for each fold");
            for (int i = 0; i < inner.size(); i++) if (inner.get(i).size() != map.folds().get(i).inner().size()) throw new IllegalArgumentException("a look for each spot of a fold");
            looks = List.copyOf(looks);
            flows = List.copyOf(flows);
            if (looks.size() != map.spots().size() || flows.size() != map.wires().size()) throw new IllegalArgumentException("a look for each spot and a flow for each wire");
            zoom = Math.max(0.2, Math.min(6, zoom));
        }
    }

    /** What the view opens with, its map one {@link UIFramework#aim} gives. Changed with {@link View#scene}. */
    Scene scene();

    /** Which spot of {@link #scene} the view opens aimed at. */
    int start();

    /** Which spot of [map] the aim picks at ([x], [y]) of {@link #pointer} or {@link #click}; -1 for none. */
    static int aimed(AimMap map, int x, int y) {
        return aimed(map, x, y, -1);
    }

    /** As {@link #aimed(AimMap, int, int)}, with fold [open] open ({@link View#unfold}). */
    static int aimed(AimMap map, int x, int y, int open) {
        return map.pick(map.middleX() + (x + 0.5 - COLS * 64) / AimMap.MOUSE_SCALE, map.middleY() + (y + 0.5 - ROWS * 64) / AimMap.MOUSE_SCALE, open);
    }
}
