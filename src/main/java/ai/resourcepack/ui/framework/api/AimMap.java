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
 */
public record AimMap(String id, int hue, BufferedImage backdrop, List<Spot> spots, List<Wire> wires) {
    public static final int BACKDROP_SIDE = 256, BACKDROP_PIXEL = 3;
    /** At most this many spots, and this many wires. */
    public static final int MOST = 127;
    /** Canvas pixels to a unit at zoom 1 for the mouse: a pointer that crosses that many crosses a unit. */
    public static final double MOUSE_SCALE = 1.6;
    /** How far past a spot's edge the aim still picks it, in units, and over how many units a change of pick fades. */
    public static final int REACH = 90, FADE = 22;
    /** How far past the outermost spots the aim goes. */
    private static final int MARGIN = 60;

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

    public AimMap {
        if (!id.matches("[a-zA-Z0-9_/-]+")) throw new IllegalArgumentException("not a map's id: " + id);
        spots = List.copyOf(spots);
        wires = List.copyOf(wires);
        if (spots.isEmpty() || spots.size() > MOST || wires.size() > MOST) throw new IllegalArgumentException(id + ": " + spots.size() + " spots, " + wires.size() + " wires");
        if (backdrop.getWidth() != BACKDROP_SIDE || backdrop.getHeight() != BACKDROP_SIDE) throw new IllegalArgumentException(id + ": the backdrop is not " + BACKDROP_SIDE + " square");
        for (Wire w : wires) {
            Spot a = spots.get(w.from()), b = spots.get(w.to());
            if (Math.max(Math.abs(a.x() - b.x()), Math.abs(a.y() - b.y())) > 700) throw new IllegalArgumentException(id + ": a wire is over 700 long");
        }
        hue = Math.floorMod(hue, 360);
        if (reach(spots, true) > 2000 || reach(spots, false) > 2000) throw new IllegalArgumentException(id + " is over 4000 across");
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

    /** How far from its middle the aim goes. */
    public int reachX() {
        return reach(spots, true);
    }

    public int reachY() {
        return reach(spots, false);
    }

    /** The spot an aim at ([x], [y]) of the caller's coordinates picks, exactly as the client does, or -1. */
    public int pick(double x, double y) {
        int best = -1;
        double nearest = REACH;
        for (int i = 0; i < spots.size(); i++) {
            Spot s = spots.get(i);
            double d = Math.hypot(x - s.x(), y - s.y()) - s.radius();
            if (d < nearest) {
                nearest = d;
                best = i;
            }
        }
        return best;
    }

    /** Raised whenever what a view of a map sends its client needs newer shaders: a pack from before then has not the map. */
    private static final int SHADERS = 4;

    /** What tells this map from any other, to the last pixel. */
    public String print() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(SHADERS);
            out.writeUTF(id);
            out.writeInt(hue);
            pixels(out, backdrop);
            for (Spot s : spots) {
                out.writeInt(s.x());
                out.writeInt(s.y());
                out.writeInt(s.shape().ordinal());
                out.writeInt(s.pad());
                for (BufferedImage i : s.looks()) pixels(out, i);
            }
            for (Wire w : wires) {
                out.writeInt(w.from());
                out.writeInt(w.to());
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()), 0, 12);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void pixels(DataOutputStream out, BufferedImage image) throws IOException {
        out.writeInt(image.getWidth());
        for (int argb : image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())) out.writeInt(argb >>> 24 == 0 ? 0 : argb);
    }
}
