package ai.resourcepack.ui.framework.api;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * A map of spots joined by wires (a skill tree) that a player looks over in a fullscreen view ({@link AimContent}): the aim
 * stays in the middle of the window, the map passes under it, and the spot nearest to the aim is picked. The places are in
 * the resource pack ({@link UIFramework#aims}), so the client itself moves the map, picks and zooms, every frame, whatever
 * the player's ping; the server only says what each spot and wire looks like ({@link AimContent.Scene}).
 *
 * <p>One unit is one pixel of the spots' pictures. Places are in the caller's own coordinates; the middle of all of them is
 * where a player looking straight ahead aims.
 *
 * @param id       letters, digits, {@code _ - /}.
 * @param hue      degrees: the colour of the energy on its wires and round its spots.
 * @param backdrop the picture behind, repeated, each of its pixels {@link #BACKDROP_PIXEL} units: {@link #BACKDROP_SIDE} square.
 * @param folds    spots that hold others, out of sight until the view opens them ({@link View#unfold}).
 */
public record AimMap(String id, int hue, BufferedImage backdrop, List<Spot> spots, List<Wire> wires, List<Fold> folds) {
    public static final int BACKDROP_SIDE = 256, BACKDROP_PIXEL = 3;
    /** At most this many spots, and this many wires. */
    public static final int MOST = 127;
    /** Canvas pixels to a unit at zoom 1 for the mouse: a pointer that crosses that many crosses a unit. */
    public static final double MOUSE_SCALE = 1.6;
    /** How far past a spot's edge the aim still picks it, in units, and over how many units a change of pick fades. */
    public static final int REACH = 90, FADE = 22;
    /** How far past the outermost spots the aim goes. */
    private static final int MARGIN = 60;

    /** At most this many folds, and in each this many spots to a column; so far apart those are, in units, and so far the first column from its spot. */
    public static final int FOLDS = 28, FOLD_ROWS = 5, FOLD_STEP = 84, FOLD_GAP = 100;

    public enum Shape { TRIANGLE, OCTAGON, BOX }

    /**
     * A spot with its middle at ([x], [y]), its [shape] (for the light round it), and its pictures, all one size, their
     * outermost [pad] pixels no part of the shape: what sticks out of it.
     */
    public record Spot(int x, int y, Shape shape, int pad, List<BufferedImage> looks) {
        public Spot {
            looks = List.copyOf(looks);
            if (looks.isEmpty()) throw new IllegalArgumentException("a spot needs a picture");
            for (BufferedImage i : looks) {
                if (i.getWidth() != looks.get(0).getWidth() || i.getHeight() != looks.get(0).getHeight()) throw new IllegalArgumentException("a spot's pictures differ in size");
            }
            int w = looks.get(0).getWidth(), h = looks.get(0).getHeight();
            if (w > 255 || h > 255) throw new IllegalArgumentException("a spot's picture is over 255 pixels");
            if (pad < 0 || pad > 63 || w <= 2 * pad || h <= 2 * pad) throw new IllegalArgumentException("a spot's pad is " + pad);
        }

        /** Its shape's, without the pad. */
        public int width() {
            return looks.get(0).getWidth() - 2 * pad;
        }

        public int height() {
            return looks.get(0).getHeight() - 2 * pad;
        }

        /** How far from its middle the aim counts as on it. */
        double radius() {
            return Math.max(width(), height()) / 2.0;
        }
    }

    /** A wire between two spots, by their places in {@link AimMap#spots}: energy flows from the first to the second. */
    public record Wire(int from, int to) {}

    /**
     * Spot [spot] holds the spots of [inner], each its looks as {@link Spot#looks}, all one size, shape and pad. Open, they
     * lie in columns left of it, the first the nearest, and all that is left of it moves over for them. [counts]: what may be
     * written over the spot ("3/11"), all one size.
     */
    public record Fold(int spot, List<Spot> inner, List<BufferedImage> counts) {
        public Fold {
            inner = List.copyOf(inner);
            counts = List.copyOf(counts);
            if (inner.isEmpty()) throw new IllegalArgumentException("a fold of nothing");
            Spot a = inner.get(0);
            for (Spot s : inner) {
                if (s.width() != a.width() || s.height() != a.height() || s.pad() != a.pad() || s.shape() != a.shape()) throw new IllegalArgumentException("a fold's spots differ in size");
            }
            for (BufferedImage i : counts) {
                if (i.getWidth() != COUNT_WIDTH || i.getHeight() != COUNT_HEIGHT) throw new IllegalArgumentException("a count is " + COUNT_WIDTH + " by " + COUNT_HEIGHT);
            }
        }

        public int rows() {
            int n = inner.size();
            return Math.min(FOLD_ROWS, Math.max(Math.min(n, 3), (int) Math.ceil(Math.sqrt(n))));
        }

        /** How far what is left of its spot moves over. */
        public int width() {
            return (inner.size() + rows() - 1) / rows() * FOLD_STEP;
        }
    }

    /** The size of a {@link Fold}'s counts. */
    public static final int COUNT_WIDTH = 72, COUNT_HEIGHT = 18;

    public AimMap(String id, int hue, BufferedImage backdrop, List<Spot> spots, List<Wire> wires) {
        this(id, hue, backdrop, spots, wires, List.of());
    }

    public AimMap {
        if (!id.matches("[a-zA-Z0-9_/-]+")) throw new IllegalArgumentException("not a map's id: " + id);
        spots = List.copyOf(spots);
        wires = List.copyOf(wires);
        folds = List.copyOf(folds);
        if (spots.isEmpty() || spots.size() > MOST || wires.size() > MOST) throw new IllegalArgumentException(id + ": " + spots.size() + " spots, " + wires.size() + " wires");
        if (backdrop.getWidth() != BACKDROP_SIDE || backdrop.getHeight() != BACKDROP_SIDE) throw new IllegalArgumentException(id + ": the backdrop is not " + BACKDROP_SIDE + " square");
        for (Wire w : wires) {
            Spot a = spots.get(w.from()), b = spots.get(w.to());
            if (Math.max(Math.abs(a.x() - b.x()), Math.abs(a.y() - b.y())) > 700) throw new IllegalArgumentException(id + ": a wire is over 700 long");
        }
        if (folds.size() > FOLDS) throw new IllegalArgumentException(id + ": " + folds.size() + " folds");
        for (Fold f : folds) {
            if (f.spot() < 0 || f.spot() >= spots.size()) throw new IllegalArgumentException(id + ": a fold of no spot");
            if (spots.size() + f.inner().size() > MOST) throw new IllegalArgumentException(id + ": a fold of " + f.inner().size() + " on " + spots.size() + " spots");
        }
        hue = Math.floorMod(hue, 360);
        if (reach(spots, true) + widest(folds) > 2000 || reach(spots, false) > 2000) throw new IllegalArgumentException(id + " is over 4000 across");
    }

    private static int middle(List<Spot> spots, boolean x) {
        int least = Integer.MAX_VALUE, most = Integer.MIN_VALUE;
        for (Spot s : spots) {
            least = Math.min(least, x ? s.x() : s.y());
            most = Math.max(most, x ? s.x() : s.y());
        }
        return Math.floorDiv(least + most, 2);
    }

    private static int reach(List<Spot> spots, boolean x) {
        int middle = middle(spots, x), most = 0;
        for (Spot s : spots) most = Math.max(most, Math.abs((x ? s.x() : s.y()) - middle));
        return most + MARGIN;
    }

    /** The middle of the map, where a player looking straight ahead aims. */
    public int middleX() {
        return middle(spots, true);
    }

    public int middleY() {
        return middle(spots, false);
    }

    private static int widest(List<Fold> folds) {
        return folds.stream().mapToInt(Fold::width).max().orElse(0);
    }

    /** How far from its middle the aim goes, whatever is open. */
    public int reachX() {
        return reach(spots, true) + widest(folds);
    }

    /** {@link #reachX} with nothing open. */
    public int spanX() {
        return reach(spots, true);
    }

    public int reachY() {
        return reach(spots, false);
    }

    /** How many spots there are with fold [open] open (-1 for none): the map's own, then the fold's. */
    public int count(int open) {
        return spots.size() + (open < 0 ? 0 : folds.get(open).inner().size());
    }

    /** Spot [i], where it is with fold [open] open. The shader's mcb_aim_place is this. */
    public double[] place(int i, int open) {
        if (open < 0) return new double[]{spots.get(i).x(), spots.get(i).y()};
        Fold f = folds.get(open);
        Spot holder = spots.get(f.spot());
        if (i < spots.size()) return new double[]{spots.get(i).x() - (spots.get(i).x() < holder.x() ? f.width() : 0), spots.get(i).y()};
        int k = i - spots.size(), rows = f.rows(), column = k / rows, high = Math.min(rows, f.inner().size() - column * rows);
        return new double[]{holder.x() - FOLD_GAP - column * FOLD_STEP, holder.y() + (k % rows - (high - 1) / 2.0) * FOLD_STEP};
    }

    /** How far fold [after]'s spot moves when it opens in place of [before]. */
    public int slides(int before, int after) {
        if (before < 0 || after < 0) return 0;
        return spots.get(folds.get(after).spot()).x() < spots.get(folds.get(before).spot()).x() ? folds.get(before).width() : 0;
    }

    public int pick(double x, double y) {
        return pick(x, y, -1);
    }

    /** The spot an aim at ([x], [y]) of the caller's coordinates picks with fold [open] open, exactly as the client does, or -1. */
    public int pick(double x, double y, int open) {
        int best = -1;
        double nearest = REACH;
        for (int i = 0; i < count(open); i++) {
            Spot s = i < spots.size() ? spots.get(i) : folds.get(open).inner().get(i - spots.size());
            double[] at = place(i, open);
            double d = Math.hypot(x - at[0], y - at[1]) - s.radius();
            if (d < nearest) {
                nearest = d;
                best = i;
            }
        }
        return best;
    }

    /** Raised whenever what a view of a map sends its client needs newer shaders: a pack from before then has not the map. */
    private static final int SHADERS = 5;

    /** What tells this map from any other, to the last pixel. */
    public String print() {
        return print(true);
    }

    /** The same but for what its pictures show: two maps of one shape differ in their drawings alone, so a pack with either serves both. */
    public String shape() {
        return print(false);
    }

    private String print(boolean drawings) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(SHADERS);
            out.writeUTF(id);
            out.writeInt(hue);
            pixels(out, backdrop, drawings);
            out.writeInt(spots.size());
            for (Spot s : spots) print(out, s, drawings);
            for (Wire w : wires) {
                out.writeInt(w.from());
                out.writeInt(w.to());
            }
            for (Fold f : folds) {
                out.writeInt(f.spot());
                out.writeInt(f.inner().size());
                for (Spot s : f.inner()) print(out, s, drawings);
                for (BufferedImage i : f.counts()) pixels(out, i, drawings);
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()), 0, 12);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void print(DataOutputStream out, Spot s, boolean drawings) throws IOException {
        out.writeInt(s.x());
        out.writeInt(s.y());
        out.writeInt(s.shape().ordinal());
        out.writeInt(s.pad());
        out.writeInt(s.looks().size());
        for (BufferedImage i : s.looks()) pixels(out, i, drawings);
    }

    private static void pixels(DataOutputStream out, BufferedImage image, boolean drawings) throws IOException {
        out.writeInt(image.getWidth());
        out.writeInt(image.getHeight());
        if (!drawings) return;
        for (int argb : image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())) out.writeInt(argb >>> 24 == 0 ? 0 : argb);
    }
}
