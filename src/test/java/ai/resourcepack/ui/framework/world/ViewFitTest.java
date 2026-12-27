package ai.resourcepack.ui.framework.world;

import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Room for a player under a low ceiling: their eye on a half-block, their feet not lifted. */
class ViewFitTest {
    @Test
    void aTwoBlockCeilingHasRoom() {
        for (double feet : new double[]{64, 64.0625, 64.5, -59, 191}) {
            for (float scale : new float[]{1f, 0.8f, 1.2f}) {
                List<Double> sizes = ViewFit.sizes(feet, scale);
                assertEquals(1.0, sizes.get(0));
                assertTrue(sizes.size() > 1, "no size fits at " + feet);
                for (double size : sizes.subList(1, sizes.size())) {
                    double eye = feet + 0.001 + 1.62f * (float) (scale * size);
                    assertEquals(0.5, eye - Math.floor(eye), 0.0001, "off the half-block grid");
                    assertTrue(size < 1);
                }
            }
        }
        // Standing on a whole block: under two blocks, where full size needs 2.68.
        assertTrue(0.001 + 1.8 * ViewFit.sizes(64, 1f).get(1) < 2);
        // Crawling under one.
        List<Double> low = ViewFit.sizes(64, 1f);
        assertTrue(0.001 + 1.8 * low.get(low.size() - 1) < 1);
    }

    @Test
    void besideAFenceTheNextColumnIsTried() {
        List<int[]> columns = ViewFit.columns(new BoundingBox(9.8, 64, 5.2, 10.4, 65.8, 5.8), new int[]{10, 5});
        assertEquals(2, columns.size());
        assertArrayEquals(new int[]{10, 5}, columns.get(0));
        assertArrayEquals(new int[]{9, 5}, columns.get(1));
    }
}
