package ai.resourcepack.ui.framework.world;

import ai.resourcepack.ui.framework.pack.Shaders;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FreeMap's camera and MC GUI's are told apart by where the camera stands alone, so neither may ever be taken for the
 * other. The shader's own arithmetic (fm_mark, mcb_flag, mcb_grid, mcb_flag_axis), in floats.
 */
class FreeMapMarkTest {
    private static final int TRIES = 1_000_000;

    private static float fract(float v) {
        return v - (float) Math.floor(v);
    }

    /** -CameraOffset, as the shader sees a camera at [v]. */
    private static float seen(double v) {
        return -(float) (Math.floor(v) - v);
    }

    private static int mark(double y) {
        float t = fract(seen(y) * 16f) * 128f - 56.5f, n = (float) Math.rint(t);
        return Math.abs(t - n) < 1f / 512f && n >= 0f && n < 64f ? (int) n : -1;
    }

    /** fm_hud_now's test: the same mark, twice as tight (what hides the HUD). */
    private static boolean hud(double y) {
        float t = fract(seen(y) * 16f) * 128f - 56.5f, n = (float) Math.rint(t);
        return Math.abs(t - n) < 1f / 1024f && n >= 0f && n < 64f;
    }

    private static boolean near(float v, float t) {
        return Math.abs(v - t) < 0.0001f;
    }

    private static boolean grid(float v) {
        return near(v, 0f) || near(v, 0.5f) || near(v, 1f);
    }

    private static boolean flag(float v) {
        return Math.abs(fract(v * 16f) - 0.375f) < 0.002f;
    }

    private static int axis(double x, double y, double z) {
        float fx = seen(x), fy = seen(y), fz = seen(z);
        if (flag(fx) && flag(fy) && flag(fz)) return 1;
        if (!grid(fy)) return -1;
        if (grid(fz) && flag(fx)) return 0;
        if (grid(fx) && flag(fz)) return 2;
        return -1;
    }

    /** The copies above are the shader's: whoever changes a mark there must change it here, and see it still holds. */
    @Test
    void theArithmeticIsTheShaders() {
        String s = Shaders.textBackgroundVsh();
        for (String part : new String[]{
                "abs(v - t) < 0.0001",
                "mcb_near(v, 0.0) || mcb_near(v, 0.5) || mcb_near(v, 1.0)",
                "abs(fract(v * 16.0) - 0.375000) < 0.002",
                "fract(-CameraOffset.y * 16.0) * 128.0 - 56.5",
                "abs(t - n) < 1.0 / 512.0 && n >= 0.0 && n < 64.0 ? int(n) : -1"}) {
            assertTrue(s.contains(part), "the shader no longer has: " + part);
        }
        String hud = Shaders.positionTexColorVsh(Shaders.Dialect.V26_1);
        for (String part : new String[]{"abs(t - n) < 1.0 / 1024.0 && n >= 0.0 && n < 64.0 ? 1.0 : 0.0", "max(mcb_seated_now(), fm_hud_now())"}) {
            assertTrue(hud.contains(part), "position_tex_color no longer has: " + part);
        }
        assertFalse(Shaders.positionTexColorVsh(Shaders.Dialect.V1_21_11).contains("max(mcb_seated_now(), fm_hud_now())"),
                "1.21.11 has no FreeMap camera to hide the HUD for");
    }

    /** A FreeMap camera hides the HUD by its height alone: a fall passes every height, so few may pass for one. */
    @Test
    void aFallRarelyHidesTheHud() {
        Random r = new Random(9);
        int hidden = 0;
        for (int i = 0; i < TRIES; i++) if (hud(r.nextDouble() * 4464 - 2032)) hidden++;
        assertTrue(hidden < TRIES / 800, hidden + " of " + TRIES + " heights hide the HUD");
    }

    @Test
    void aPlayerStandingStillKeepsTheHud() {
        for (int k = 0; k < 16; k++) {
            for (double height : new double[]{1.62f, 1.27f, 0.4f, 0.2f}) {
                assertFalse(hud(64 + k / 16.0 + height), "standing " + k + "/16 up, eye " + height);
            }
        }
    }

    @Test
    void everyLevelIsReadBackAndIsNoCameraOfOurs() {
        Random r = new Random(5);
        float eye = 1.62f;
        for (int i = 0; i < TRIES; i++) {
            int level = i & 63;
            double y = r.nextDouble() * 4464 - 2032;
            double[] two = Shaders.freeMapEyes(y, level);
            assertTrue(Math.abs(two[0] - y) <= 1.0 / 32 + 1e-9 && Math.abs(two[1] - y) <= 1.0 / 16 + 1e-9, "too far from " + y);
            for (double marked : two) {
                // The client adds its eye height, a float its camera eases to within a couple of ulps, to the feet.
                double feet = marked - (double) eye;
                for (int u = -2; u <= 2; u++) {
                    double at = feet + (double) (eye + u * Math.ulp(eye));
                    assertEquals(level, mark(at), "eye at " + marked);
                    assertTrue(hud(at), "the HUD stays on with the eye at " + marked);
                }
                assertFalse(flag(seen(marked)) || grid(seen(marked)), "on MC GUI's flag or grid: " + marked);
            }
            // x and z are free: on our phase, on our grid, anywhere in the world.
            double bx = Math.floor((r.nextDouble() * 2 - 1) * 3e7), bz = Math.floor((r.nextDouble() * 2 - 1) * 3e7);
            double f = r.nextInt(16) * Shaders.FLAG_STEP + Shaders.FLAG_PHASE, g = r.nextInt(3) * 0.5;
            assertEquals(-1, axis(bx + f, two[0], bz + f));
            assertEquals(-1, axis(bx + f, two[0], bz + g));
            assertEquals(-1, axis(bx + g, two[0], bz + f));
        }
    }

    /** An overlay's height and a page's, each anywhere in what its own test lets through. */
    @Test
    void noCameraOfOursIsAFreeMaps() {
        Random r = new Random(7);
        for (int i = 0; i < TRIES; i++) {
            double block = r.nextInt(4464) - 2032, e = r.nextDouble() * 2 - 1;
            double flagged = block + r.nextInt(16) * Shaders.FLAG_STEP + Shaders.FLAG_PHASE + e * 0.002 * Shaders.FLAG_STEP;
            double gridded = block + r.nextInt(3) * 0.5 + e * 0.0001;
            assertEquals(-1, mark(flagged), "overlay at " + flagged);
            assertEquals(-1, mark(gridded), "page at " + gridded);
        }
    }

    @Test
    void aPlayerStandingStillIsNoFreeMapsCamera() {
        for (int k = 0; k < 16; k++) {
            for (double height : new double[]{1.62f, 1.27f, 0.4f, 0.2f}) {
                assertEquals(-1, mark(64 + k / 16.0 + height), "standing " + k + "/16 up, eye " + height);
            }
        }
    }
}
