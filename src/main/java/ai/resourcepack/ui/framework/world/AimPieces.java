package ai.resourcepack.ui.framework.world;

import ai.resourcepack.ui.framework.api.AimContent;
import ai.resourcepack.ui.framework.api.AimMap;
import ai.resourcepack.ui.framework.pack.AimShader;
import ai.resourcepack.ui.framework.pack.Aims;
import ai.resourcepack.ui.framework.pack.ResourcePack;
import ai.resourcepack.ui.framework.platform.Platform;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/**
 * The pieces of a view's {@link AimMap}: a text display each, all where a client-placed pointer hangs. The shader puts them
 * in their places ({@link AimShader}); all they say is what they are and, by their size, the zoom.
 */
final class AimPieces {
    /** Ticks a change of zoom takes on the client. */
    static final int GLIDE = 4;
    /** A single line's top over the display, in its own pixels. */
    static final int LINE_TOP = 9;

    /** A piece as it is shown; [height] of the glyph's, in its own pixels. */
    private static final class Piece {
        final TextDisplay display;
        final int height;
        /** What it shows: glyph, colour and opacity in one, so that only a change is sent. */
        long shown = -1;

        Piece(TextDisplay display, int height) {
            this.display = display;
            this.height = height;
        }
    }

    private final AimMap map;
    private final Aims.Placed placed;
    private final List<Piece> pictures = new ArrayList<>(), lights = new ArrayList<>(), wires = new ArrayList<>();
    private final Piece backdrop, cross, line, folding;
    /** Hung beside its spots; told every zoom. */
    private final AimCardSet cards;

    private final List<TextDisplay> all = new ArrayList<>();
    /** The zoom a map comes in with, of what it is to have. */
    static final double ARRIVAL = 0.8;
    private double zoom;
    /** What {@link #arrive} is to glide to; 0 once it has. */
    private double arriving;

    AimPieces(AimContent.Scene scene, Aims.Placed placed, Location at, AimCardSet cards) {
        this.map = scene.map();
        this.placed = placed;
        this.arriving = scene.zoom();
        this.zoom = arriving * ARRIVAL;
        this.cards = cards;
        backdrop = spawn(at, AimMap.BACKDROP_SIDE);
        cross = spawn(at, Aims.CROSS_SIDE);
        line = spawn(at, Aims.BLOCK_SIDE);
        folding = spawn(at, Aims.BLOCK_SIDE);
        for (AimMap.Spot s : map.spots()) {
            pictures.add(spawn(at, s.looks().get(0).getHeight()));
            lights.add(spawn(at, Aims.BLOCK_SIDE));
        }
        for (int i = 0; i < map.wires().size(); i++) wires.add(spawn(at, Aims.BLOCK_SIDE));
        set(backdrop, placed.backdrop(), AimShader.EXTRA, 0, 0);
        set(cross, Aims.CROSS, AimShader.EXTRA, 1, 0);
        show(scene);
    }

    AimMap map() {
        return map;
    }

    List<TextDisplay> all() {
        return all;
    }

    /** The lines to the cards as they are now: the open one's, and the one's before it. */
    void lines() {
        line(line, cards.line(false));
        line(folding, cards.line(true));
    }

    private void line(Piece p, AimCardSet.Line l) {
        if (l == null) set(p, 0, AimShader.LINE_CLOSES, 0, AimShader.DONE);
        else set(p, Aims.BLOCK, l.role(), l.spot(), l.look());
    }

    void show(AimContent.Scene scene) {
        if (!scene.map().id().equals(map.id())) throw new IllegalArgumentException("the view is of " + map.id() + ", not " + scene.map().id());
        for (int i = 0; i < pictures.size(); i++) {
            AimContent.Look look = scene.looks().get(i);
            set(pictures.get(i), placed.glyphs()[i][look.picture()], AimShader.PICTURE, i, 0);
            set(lights.get(i), look.glow() == AimContent.Glow.NONE ? 0 : Aims.BLOCK, AimShader.LIGHT, i, look.glow().ordinal());
        }
        for (int i = 0; i < wires.size(); i++) set(wires.get(i), Aims.BLOCK, AimShader.WIRE, i, AimShader.flow(scene.flows().get(i)));
        if (arriving > 0) arriving = scene.zoom();
        else zoom(scene.zoom());
    }

    /** Another map comes in: this one goes behind it, in the very tick of the client's in which the other first shows. */
    void behind() {
        for (TextDisplay d : all) d.setTextOpacity((byte) (d.getTextOpacity() | AimShader.BEHIND));
    }

    /** The client has the map as it comes in: it glides to its zoom. */
    void arrive() {
        double to = arriving;
        arriving = 0;
        if (to > 0) zoom(to);
    }

    private void zoom(double to) {
        if (to == zoom) return;
        zoom = to;
        if (cards != null) cards.zoom(to);
        for (Piece p : List.of(backdrop, cross, line, folding)) glide(p);
        for (List<Piece> some : List.of(pictures, lights, wires)) some.forEach(this::glide);
    }

    private Piece spawn(Location at, int height) {
        TextDisplay display = at.getWorld().spawn(at, TextDisplay.class, d -> {
            // As the pointer's: Spigot drops the location's rotation.
            d.setRotation(at.getYaw(), at.getPitch());
            d.setBackgroundColor(org.bukkit.Color.fromARGB(0));
            d.setShadowed(false);
            d.setBillboard(Display.Billboard.FIXED);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setInterpolationDuration(GLIDE);
            d.setTransformation(sized(height));
            // A map is a player's own, wider than a line of text may be.
            d.setLineWidth(1000);
            d.setPersistent(false);
            d.setVisibleByDefault(false);
        });
        all.add(display);
        return new Piece(display, height);
    }

    /** The glyph's middle on the display, its top {@link AimShader#ZOOM} times the zoom over it. */
    private Transformation sized(int height) {
        return sized(height, zoom);
    }

    static Transformation sized(int height, double zoom) {
        float s = (float) (zoom * AimShader.ZOOM * 2 / (height * 0.025));
        // A line's top is 9 pixels over the display (the client's TextDisplayRenderer: 10 a line, less one), its baseline
        // 7 under that. To the pixel: the shader reads the zoom off a corner's height, and a top and a bottom that say
        // different zooms draw a leaning piece.
        float up = LINE_TOP - 7 + Aims.ascent(height) - height / 2f;
        return new Transformation(new Vector3f(0, -up * 0.025f * s, 0), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf());
    }

    private void glide(Piece p) {
        p.display.setInterpolationDelay(0);
        p.display.setInterpolationDuration(GLIDE);
        p.display.setTransformation(sized(p.height));
    }

    /** [glyph] 0 for none. */
    private void set(Piece p, int glyph, int role, int index, int look) {
        int rgb = AimShader.rgb(placed.number(), index, look), opacity = AimShader.opacity(role, look);
        long shows = (long) glyph << 32 | (long) opacity << 24 | rgb;
        if (shows == p.shown) return;
        p.shown = shows;
        Platform.text(p.display, glyph == 0 ? Component.empty()
                : Component.text(String.valueOf((char) glyph)).font(ResourcePack.AIM_FONT).color(TextColor.color(rgb)));
        p.display.setTextOpacity((byte) opacity);
    }
}
