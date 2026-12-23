package ai.resourcepack.ui.framework.world;

import ai.resourcepack.ui.framework.api.Canvas;
import ai.resourcepack.ui.framework.pack.AimShader;
import ai.resourcepack.ui.framework.render.Palette;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Which maps a view's cards hold, and what they are marked with. */
class AimCardSetTest {
    private static final int W = 640, H = 480;
    private static final Palette PALETTE = new Palette(c -> 0xFF000000 | (c * 0x9E3779B1));
    private final AimCardSet cards = new AimCardSet(PALETTE, new Canvas(PALETTE, AimCardSet.MAPS, 1, () -> {}), null, 0);

    private void show(int spot, int rgb) throws InterruptedException {
        int[] argb = new int[W * H];
        Arrays.fill(argb, 0xFF000000 | rgb);
        cards.show(spot, argb, W, H);
        for (int i = 0; i < 500 && !cards.spots().contains(spot); i++) Thread.sleep(5);
        assertTrue(cards.spots().contains(spot));
    }

    /** The spot map [i] is marked with. */
    private int spot(int i) {
        byte id = cards.map(i)[130];
        for (int s = 0; s < Palette.SYMBOLS; s++) if (PALETTE.symbolId[s] == id) return s;
        return -1;
    }

    private long of(int spot) {
        return java.util.stream.IntStream.range(0, AimCardSet.MAPS).filter(i -> spot(i) == spot).count();
    }

    @Test
    void theOldestGivesWayWhenThereIsNoRoom() throws InterruptedException {
        cards.map(3, 20, 1);
        cards.tick(100);
        for (int s = 1; s <= 4; s++) show(s, s * 1000);
        assertEquals(List.of(2, 3, 4), cards.spots());
        assertEquals(0, of(1));
        assertEquals(20, of(4), "5 maps across by 4 down");
        int framed = 0;
        for (boolean f : cards.framed()) if (f) framed++;
        assertTrue(framed <= AimCardSet.MAPS);
    }

    @Test
    void onlyKeepsOneAndAnotherMapNone() throws InterruptedException {
        cards.map(9, 20, 1);
        show(1, 5);
        show(2, 6);
        cards.only(2);
        assertEquals(List.of(2), cards.spots());
        assertEquals(0, of(1));
        cards.map(1, 20, 1);
        assertEquals(List.of(), cards.spots());
        assertEquals(0, of(2));
    }

    private int state(int spot) {
        for (int i = 0; i < AimCardSet.MAPS; i++) {
            if (spot(i) != spot) continue;
            for (int s = 0; s < 3; s++) if (PALETTE.symbolId[s] == cards.map(i)[131]) return s;
        }
        return 0;
    }

    @Test
    void oneOpensAsTheOneBeforeCloses() throws InterruptedException {
        cards.map(1, 20, 1);
        cards.tick(100);
        cards.open(7);
        assertEquals(new AimCardSet.Line(7, AimShader.LINE_OPENS, 100 % 60), cards.line(false));
        assertNull(cards.line(true));
        show(7, 5);
        show(8, 6);
        assertEquals(1, state(7));
        assertEquals(0, state(8), "given, not opened");
        cards.tick(130);
        assertEquals(new AimCardSet.Line(7, AimShader.LINE_OPENS, AimShader.DONE), cards.line(false));
        cards.open(8);
        assertEquals(new AimCardSet.Line(8, AimShader.LINE_OPENS, 130 % 60), cards.line(false));
        assertEquals(new AimCardSet.Line(7, AimShader.LINE_CLOSES, 130 % 60), cards.line(true));
        assertEquals(2, state(7));
        assertEquals(1, state(8));
        cards.tick(155);
        assertNull(cards.line(true));
        assertEquals(0, state(7));
        cards.open(-1);
        assertNull(cards.line(false));
        assertEquals(2, state(8));
    }

    /** Eight ticks out, back twice as fast: turned round halfway it goes on from there. */
    @Test
    void oneTurnedRoundHalfwayGoesOnFromThere() {
        cards.map(1, 20, 1);
        cards.tick(100);
        cards.open(7);
        cards.tick(104);
        cards.open(8);
        assertEquals(new AimCardSet.Line(7, AimShader.LINE_CLOSES, 102 % 60), cards.line(true), "4 of 8 back is as if closing 2 ticks");
        cards.tick(105);
        cards.open(7);
        assertEquals(new AimCardSet.Line(7, AimShader.LINE_OPENS, 103 % 60), cards.line(false), "2 of 8 out");
        assertEquals(8, cards.line(true).spot());
    }

    /** The client's clock comes round to a tick again: nothing may be marked with it by then. */
    @Test
    void aBurstOfLightIsLetGoOnceItHasRun() throws InterruptedException {
        cards.map(1, 20, 1);
        cards.tick(23950);
        cards.open(1);
        show(1, 5);
        cards.tick(23990);
        byte[] before = cards.map(0);
        cards.pulse();
        assertEquals(new AimCardSet.Line(1, AimShader.LINE_LIT, 23990 % 60), cards.line(false));
        assertFalse(Arrays.equals(before, cards.map(0)));
        cards.tick(24000);
        assertEquals(AimShader.LINE_LIT, cards.line(false).role());
        cards.tick(24000 + 30);
        assertEquals(new AimCardSet.Line(1, AimShader.LINE_OPENS, AimShader.DONE), cards.line(false));
        assertArrayEquals(before, cards.map(0));
    }
}
