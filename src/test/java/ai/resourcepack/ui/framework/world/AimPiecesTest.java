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
                Transformation t = AimPieces.sized(height, height, zoom, AimShader.FLAT);
                double pixel = 0.025 * t.getScale().y, top = t.getTranslation().y + (10 - 1 - 7 + Aims.ascent(height)) * pixel;
                assertEquals(zoom, top / AimShader.ZOOM, 1e-4, height + " high");
                assertEquals(-zoom, (top - height * pixel) / AimShader.ZOOM, 1e-4, height + " high");
            }
        }
    }

    /** Both sides of a piece say the same fold: a line starts a pixel right of half its width, which is one more than the glyph's. */
    @Test
    void aPiecesSidesSayTheSameFold() {
        for (int width : new int[]{Aims.BLOCK_SIDE, 72, 81, 256}) {
            for (int from : new int[]{-1, 0, 27}) {
                for (int to : new int[]{-1, 0, 27}) {
                    int fold = AimShader.fold(from, to, 59);
                    Transformation t = AimPieces.sized(width, 90, 1, fold);
                    float pixel = 0.025f * t.getScale().x, left = t.getTranslation().x + (1 - (width + 1) / 2f) * pixel;
                    assertEquals(fold, Math.round((-left - AimShader.FOLD_LEAST) / AimShader.FOLD_STEP));
                    assertEquals(fold, Math.round((left + width * pixel - AimShader.FOLD_LEAST) / AimShader.FOLD_STEP));
                }
            }
        }
    }
}
