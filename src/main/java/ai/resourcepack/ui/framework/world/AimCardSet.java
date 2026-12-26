package ai.resourcepack.ui.framework.world;

import ai.resourcepack.ui.framework.api.AimCards;
import ai.resourcepack.ui.framework.api.Canvas;
import ai.resourcepack.ui.framework.pack.AimShader;
import ai.resourcepack.ui.framework.pack.Shaders;
import ai.resourcepack.ui.framework.render.Palette;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * A view's {@link AimCards}: a row of hidden maps like a {@link LayerSet}'s, each marked with the spot it belongs to
 * ({@link Palette#markCard}), from which the pack's shader places it by where the aim is. A map keeps its frame once it has
 * had one: a card then shows as soon as its maps arrive.
 */
final class AimCardSet implements AimCards {
    /** Maps it has: three cards or so. */
    static final int MAPS = 72;
    /** What a card is laid out on, in maps: its top is two rows down, where a layer's maps keep the picture's phase. */
    private static final int COLS = WIDTH / 128 + 1, ROWS = HEIGHT / 128 + 1, DOWN = 2;
    /** Ticks of a client's game time before it starts over, and those after which a card's are let go: sooner than a line's clock comes round. */
    private static final int DAY = 24000, SETTLED = 20;
    private static final int ALL = AimShader.LINE + AimShader.UNFOLD;
    private static final int HIDDEN = 0, OPEN = 1, CLOSING = 2;

    /** Something that opens and closes: a line, or a card. */
    private class Folds {
        int state = HIDDEN, since = Palette.NO_STAMP;

        /** Opens from [at], or on from as far as it still is. */
        void open(int at) {
            if (state == OPEN) return;
            double run = run();
            state = OPEN;
            since = run > 0 ? day(now - (int) Math.round(run)) : day(at);
        }

        void close() {
            if (state != OPEN) return;
            double run = run();
            state = run > 0 ? CLOSING : HIDDEN;
            since = day(now - (int) Math.round((ALL - run) / 2));
        }

        /** Ticks along, as the shader's mcb_aim_run. */
        double run() {
            if (state == HIDDEN) return 0;
            int d = since == Palette.NO_STAMP ? ALL : signed(now - since);
            return Math.max(0, Math.min(ALL, state == OPEN ? d : ALL - 2 * Math.max(0, d)));
        }

        /** Lets go of a time that has run its course. */
        boolean settle() {
            if (!past(since)) return false;
            if (state == CLOSING) state = HIDDEN;
            since = Palette.NO_STAMP;
            return true;
        }
    }

    /** A card: which maps hold it. */
    private final class Card extends Folds {
        LayerSet.Prepared picture;
        int w, h;
        int[] slots;
    }

    /** A line as a piece shows it: its spot, its role and its look ({@link AimShader}). */
    record Line(int spot, int role, int look) {}

    final MapWall wall;
    final Canvas canvas;
    private final Palette palette;
    private final int side;
    private final boolean[] free = new boolean[MAPS], framed = new boolean[MAPS];
    private final byte[][] shown = new byte[MAPS][];
    /** By spot, the one given longest ago first. */
    private final LinkedHashMap<Integer, Card> cards = new LinkedHashMap<>();
    /** The latest picture asked for, by spot: one worked out later but asked for before is dropped. */
    private final Map<Integer, Long> asked = new HashMap<>();
    private long asks;
    private int fold = AimShader.FLAT;
    private int map, speed, now, glides = Palette.NO_STAMP, pulses = Palette.NO_STAMP;
    private double from, to;
    /** The spot that is open, and the one closing; -1 for none. */
    private int opened = -1, closed = -1;
    private Folds out = new Folds(), back = new Folds();
    private volatile int changes;

    AimCardSet(Palette palette, Canvas canvas, MapWall wall, int side) {
        this.palette = palette;
        this.canvas = canvas;
        this.wall = wall;
        this.side = side;
        byte[] empty = new byte[Canvas.TILE];
        palette.encodeHi(new byte[Canvas.TILE * 3], 128, 0, 0, empty, true);
        palette.markCard(empty, 0, 0, HIDDEN, 0, side, 0, 0, 0, 0, 1, 1, Palette.NO_STAMP, Palette.NO_STAMP, Palette.NO_STAMP, AimShader.FLAT);
        Map<Integer, byte[]> all = new HashMap<>();
        for (int i = 0; i < MAPS; i++) {
            free[i] = true;
            shown[i] = empty;
            all.put(i, empty);
        }
        canvas.put(all);
    }

    int changes() {
        return changes;
    }

    /** Which maps have ever held a card. */
    synchronized boolean[] framed() {
        return framed.clone();
    }

    /** The view shows map number [map] now, its pointer at [speed] pixels a degree: no card is of its spots. */
    synchronized void map(int map, double speed, double zoom) {
        this.map = map;
        this.speed = (int) Math.round(speed * Shaders.LAYER_SPEED_SCALE);
        from = to = zoom;
        fold = AimShader.FLAT;
        glides = Palette.NO_STAMP;
        asked.clear();
        opened = closed = -1;
        out = new Folds();
        back = new Folds();
        Map<Integer, byte[]> given = new HashMap<>();
        for (Card c : cards.values()) release(c, given);
        cards.clear();
        canvas.put(given);
    }

    /** The map's pieces start to glide to [zoom]. */
    synchronized void zoom(double zoom) {
        double done = glides == Palette.NO_STAMP ? 1 : Math.min(1, Math.floorMod(now - glides, DAY) / (double) AimPieces.GLIDE);
        from += (to - from) * done;
        to = zoom;
        glides = now;
        mark();
    }

    /** The map's folds are as [fold] says ({@link AimShader#fold}) now. */
    synchronized void fold(int fold) {
        if (fold == this.fold) return;
        this.fold = fold;
        mark();
    }

    @Override
    public void show(int spot, int[] argb, int w, int h) {
        if (w < 1 || h < 1 || w > WIDTH || h > HEIGHT || argb.length < w * h) throw new IllegalArgumentException("a card is up to " + WIDTH + " by " + HEIGHT + ", not " + w + " by " + h);
        if (spot < 0 || spot >= Palette.SYMBOLS - 1) throw new IllegalArgumentException("no spot " + spot);
        long ask;
        synchronized (this) {
            ask = ++asks;
            asked.put(spot, ask);
        }
        CompletableFuture.runAsync(() -> {
            LayerSet.Prepared p = LayerSet.prepare(palette, COLS, ROWS, argb, 0, DOWN, w, h, () -> stale(spot, ask));
            if (p != null) give(spot, ask, p, w, h);
        });
    }

    private synchronized boolean stale(int spot, long ask) {
        Long latest = asked.get(spot);
        return latest == null || latest != ask;
    }

    synchronized void give(int spot, long ask, LayerSet.Prepared p, int w, int h) {
        if (stale(spot, ask)) return;
        Card before = cards.get(spot);
        if (before != null && before.picture == p) return;
        int n = p.tiles().length;
        if (n > MAPS) throw new IllegalArgumentException("a card of " + n + " maps; at most " + MAPS);
        Map<Integer, byte[]> given = new HashMap<>();
        cards.remove(spot);
        int[] old = before == null ? new int[0] : before.slots;
        if (before != null) release(before, given);
        for (Iterator<Card> it = cards.values().iterator(); free() < n; it.remove()) release(it.next(), given);
        Card c = new Card();
        c.picture = p;
        c.w = w;
        c.h = h;
        if (before != null) {
            // Out already: what it says changed, not whether it is there.
            c.state = before.state;
            c.since = before.since;
        } else if (spot == opened) {
            // After its line, or at once if that is long out.
            int line = out.since == Palette.NO_STAMP ? -DAY / 4 : signed(out.since - now);
            c.open(now + Math.max(line, 1 - AimShader.LINE));
        }
        c.slots = new int[n];
        for (int k = 0, i = 0; k < n; k++) {
            // The maps it had, in their order: the client is sent only what differs.
            if (k < old.length) c.slots[k] = old[k];
            else {
                while (!free[i] || among(old, i)) i++;
                c.slots[k] = i;
            }
            free[c.slots[k]] = false;
            if (!framed[c.slots[k]]) {
                framed[c.slots[k]] = true;
                changes++;
            }
        }
        cards.put(spot, c);
        mark(spot, c, given);
        canvas.put(given);
    }

    private static boolean among(int[] some, int i) {
        for (int s : some) if (s == i) return true;
        return false;
    }

    private int free() {
        int n = 0;
        for (boolean f : free) if (f) n++;
        return n;
    }

    @Override
    public synchronized void only(int spot) {
        asked.keySet().removeIf(s -> s != spot);
        Map<Integer, byte[]> given = new HashMap<>();
        cards.entrySet().removeIf(e -> {
            if (e.getKey() == spot) return false;
            release(e.getValue(), given);
            return true;
        });
        canvas.put(given);
    }

    @Override
    public synchronized void open(int spot) {
        if (spot == opened) return;
        Folds before = out;
        // Back to the one that was closing: its line comes out again from where it is.
        out = spot >= 0 && spot == closed ? back : new Folds();
        before.close();
        back = before;
        closed = opened;
        opened = spot;
        if (spot >= 0) out.open(now);
        pulses = Palette.NO_STAMP;
        cards.forEach((s, c) -> {
            if (s != spot) c.close();
            else c.open(now);
        });
        // The one looked at last is the last to give way.
        Card c = cards.remove(spot);
        if (c != null) cards.put(spot, c);
        mark();
    }

    /** The open spot's line, or the [closing] one's; null for none. */
    synchronized Line line(boolean closing) {
        Folds f = closing ? back : out;
        int spot = closing ? closed : opened;
        if (spot < 0 || f.state == HIDDEN) return null;
        boolean lit = !closing && pulses != Palette.NO_STAMP;
        int since = lit ? pulses : f.since;
        return new Line(spot, lit ? AimShader.LINE_LIT : f.state == OPEN ? AimShader.LINE_OPENS : AimShader.LINE_CLOSES,
                since == Palette.NO_STAMP ? AimShader.DONE : since % AimShader.TICKS);
    }

    @Override
    public synchronized void pulse() {
        pulses = now;
        mark();
    }

    /** Every tick, the world's [time]: what has run its course is let go, before the client's clock comes round to it again. */
    synchronized void tick(long time) {
        now = (int) Math.floorMod(time, (long) DAY);
        boolean changed = false;
        if (past(glides)) {
            from = to;
            glides = Palette.NO_STAMP;
            changed = true;
        }
        if (past(pulses)) {
            pulses = Palette.NO_STAMP;
            changed = true;
        }
        for (Card c : cards.values()) {
            if (c.settle()) changed = true;
        }
        out.settle();
        back.settle();
        if (changed) mark();
    }

    private boolean past(int stamp) {
        return stamp != Palette.NO_STAMP && signed(now - stamp) > SETTLED;
    }

    private static int day(int tick) {
        return Math.floorMod(tick, DAY);
    }

    /** [ticks] as the nearest way round the day. */
    private static int signed(int ticks) {
        int d = day(ticks);
        return d > DAY / 2 ? d - DAY : d;
    }

    private void mark() {
        Map<Integer, byte[]> given = new HashMap<>();
        cards.forEach((spot, c) -> mark(spot, c, given));
        canvas.put(given);
    }

    private void mark(int spot, Card c, Map<Integer, byte[]> given) {
        for (int k = 0; k < c.slots.length; k++) {
            int[] at = c.picture.places()[k];
            byte[] m = palette.markCard(c.picture.tiles()[k].clone(), map, spot, c.state, speed, side, at[0], at[1] - DOWN, c.w, c.h,
                    from, to, glides, c.since, c.state == OPEN ? pulses : Palette.NO_STAMP, fold);
            shown[c.slots[k]] = m;
            given.put(c.slots[k], m);
        }
    }

    private void release(Card c, Map<Integer, byte[]> given) {
        for (int i : c.slots) {
            free[i] = true;
            byte[] off = shown[i].clone();
            palette.markCard(off, map, 0, HIDDEN, speed, side, 0, 0, 0, 0, 1, 1, Palette.NO_STAMP, Palette.NO_STAMP, Palette.NO_STAMP, AimShader.FLAT);
            shown[i] = off;
            given.put(i, off);
        }
    }

    /** Which spots have a card (tests). */
    synchronized List<Integer> spots() {
        return List.copyOf(cards.keySet());
    }

    /** Map [i] as it was last given (tests). */
    synchronized byte[] map(int i) {
        return Arrays.copyOf(shown[i], shown[i].length);
    }
}
