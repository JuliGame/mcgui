package ai.resourcepack.ui.framework.world;

import ai.resourcepack.ui.framework.pack.AimShader;
import ai.resourcepack.ui.framework.pack.Aims;
import org.bukkit.util.Transformation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AimPiecesTest {
    /** Where the client puts a line's glyph: 10 pixels a line less one over the display, the baseline 7 under that. */
    @Test
    void aPiecesTopAndBottomSayTheSameZoom() {
        for (int height : new int[]{Aims.BLOCK_SIDE, Aims.CROSS_SIDE, 81, 90, 96, 108, 256}) {
            for (double zoom : new double[]{0.4, 1, 1.6, 3}) {
                Transformation t = AimPieces.sized(height, zoom);
                double pixel = 0.025 * t.getScale().y, top = t.getTranslation().y + (10 - 1 - 7 + Aims.ascent(height)) * pixel;
                assertEquals(zoom, top / AimShader.ZOOM, 1e-4, height + " high");
                assertEquals(-zoom, (top - height * pixel) / AimShader.ZOOM, 1e-4, height + " high");
            }
        }
    }
}
