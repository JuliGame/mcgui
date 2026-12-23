package ai.resourcepack.ui.framework.api;

/**
 * The cards of an {@link AimContent}'s spots: a picture each, which the client hangs beside its spot, a line of energy
 * running out to it. The client moves it with the map every frame. {@link #open} says which is out: it unfolds, and the one
 * before folds away, each in its own time whatever the aim does. One given once is kept for when it opens again; the
 * oldest give way when there is no more room. Any thread.
 */
public interface AimCards {
    /** The widest a card can be, in canvas pixels: the client leaves room for this much right of the line's end. */
    int WIDTH = 640;
    /** The highest. */
    int HEIGHT = 1000;
    /** How far under a card's top the line comes in. */
    int LINE_Y = 34;

    /**
     * [spot]'s card from now on: [w] × [h] pixels, row by row, those under half opaque left out. Worked out off the calling
     * thread; if the spot is open it unfolds once it is. One in place of another of the same spot does not unfold again.
     */
    void show(int spot, int[] argb, int w, int h);

    /** Forgets every card but [spot]'s: what they say is no longer so. */
    void only(int spot);

    /** [spot]'s line runs out and its card unfolds, and whatever was open folds away; -1 for nothing open. */
    void open(int spot);

    /** A burst of light runs along the line and over the card. */
    void pulse();
}
