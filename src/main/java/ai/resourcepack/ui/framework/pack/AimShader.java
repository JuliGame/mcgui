package ai.resourcepack.ui.framework.pack;

import ai.resourcepack.ui.framework.api.AimCards;
import ai.resourcepack.ui.framework.api.AimContent;
import ai.resourcepack.ui.framework.api.AimMap;

import ai.resourcepack.ui.framework.render.Palette;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What {@code text.vsh} and {@code text.fsh} hold for the {@link AimMap}s: their places as tables, and the code that moves
 * them under the aim, picks, zooms, and draws the energy, all from the camera's turn and the clock, every frame.
 *
 * <p>Every piece of a map (a spot's picture, its light, a wire, the backdrop, the aim) is one glyph of text hanging where a
 * client-placed pointer would, so its distance says the pointer's speed ({@link Shaders#clientPointerDistance}). Its colour
 * and opacity say which piece it is ({@link #rgb}, {@link #opacity}), which side of the middle a corner is on says which
 * corner, and how far above or below says the zoom ({@link #ZOOM}): a display's scale glides on the client, so the zoom does.
 */
public final class AimShader {
    /** The red of a piece's text. */
    static final int RED = 251;
    /** Blocks from a piece's middle to its top, per canvas pixel to a unit of zoom. */
    public static final double ZOOM = 0.1;
    /** What a piece is; {@link #EXTRA} is the backdrop (index 0) or the aim (1). */
    public static final int PICTURE = 0, WIRE = 1, LIGHT = 2, EXTRA = 3;
    /** The line from spot [index] to its card, running out, back in, or out with light on it, since the tick of {@link #TICKS} its look is ({@link #DONE}: long since). */
    public static final int LINE_OPENS = 4, LINE_CLOSES = 5, LINE_LIT = 6;
    /** Added to a piece's opacity: behind every piece without it, those of a map on its way out as another comes in. */
    public static final int BEHIND = 32;
    public static final int TICKS = 60, DONE = 63;
    /** Ticks a line takes to run out, its card after it to unfold, and light to run over both ({@code AimCards.pulse}); all goes back twice as fast. */
    public static final int LINE = 3, UNFOLD = 5, PULSE = 12;
    /** What is written over a fold's spot. */
    public static final int COUNT = 7;
    /** Ticks a fold takes to open, its spots out of the one that holds them and the rest over to make room. */
    public static final int FOLD = 8;
    /** Half a piece's width over the display, in blocks: {@link #FOLD_LEAST}, and a step for each of {@link #fold}. */
    public static final double FOLD_LEAST = 0.25, FOLD_STEP = 1 / 8192.0;
    /** What text.fsh gets a piece's code from, in vertexColor's alpha; under {@link Shaders#ENCODED_VIEW}. */
    private static final int ENCODED = 1024;
    /** The clock of the energy, a second, and how many of its steps fit. */
    private static final int STEPS = 30;

    private AimShader() {}

    /** The colour of piece [index] of map [number], looking as [look] (6 bits) says. */
    public static int rgb(int number, int index, int look) {
        return RED << 16 | (number << 3 | index >> 4) << 8 | (index & 15) << 4 | look & 15;
    }

    /** The opacity of a piece that is a [role]; the top bits of its look are in it. */
    public static int opacity(int role, int look) {
        return 64 + role * 4 + (look >> 4 & 3);
    }

    /** A wire's look: 0 for none, 1 lit, then how far along its colour has come. */
    public static int flow(float flow) {
        return flow < 0 ? 0 : flow > 1 ? 1 : 2 + Math.round(flow * 61);
    }

    /** Fold [to] opens in place of [from] (-1 for none) since tick [stamp] of {@link #TICKS} ({@link #DONE}: long since), as one number. */
    public static int fold(int from, int to, int stamp) {
        return ((from + 1) * 32 + to + 1) * 64 + stamp;
    }

    /** {@link #fold} of a map with none open. */
    public static final int FLAT = fold(-1, -1, 60);

    /** Half a piece's width that says [fold]. */
    public static double foldWidth(int fold) {
        return FOLD_LEAST + fold * FOLD_STEP;
    }

    private static int[] padded(List<Integer> words) {
        int n = Math.max(4, Integer.highestOneBit(Math.max(1, words.size() * 2 - 1)));
        int[] out = new int[n];
        for (int i = 0; i < words.size(); i++) out[i] = words.get(i);
        return out;
    }

    /** One function that gives word [i] of map [map]'s, a chain of a tree each: no array, which some drivers copy whole. */
    private static String table(String name, List<List<Integer>> perMap) {
        StringBuilder sb = new StringBuilder();
        for (int m = 0; m < perMap.size(); m++) {
            sb.append("uint ").append(name).append(m).append("(uint i) {\n").append(Shaders.selectTree(padded(perMap.get(m)))).append("}\n");
        }
        sb.append("uint ").append(name).append("(uint map, uint i) {\n");
        for (int m = 0; m < perMap.size(); m++) sb.append("if (map == ").append(m).append("u) return ").append(name).append(m).append("(i);\n");
        return sb.append("return 0u;\n}\n").toString();
    }

    private record Size(int w, int h, AimMap.Shape shape, int pad) {}

    static String vertex(Aims aims) {
        if (aims.maps.isEmpty()) return "";
        List<Size> sizes = new ArrayList<>();
        List<List<Integer>> spots = new ArrayList<>(), wires = new ArrayList<>();
        List<List<Integer>> folds = new ArrayList<>();
        List<Integer> maps = new ArrayList<>();
        for (AimMap m : aims.maps) {
            List<Integer> s = new ArrayList<>(), w = new ArrayList<>();
            for (AimMap.Spot p : m.spots()) {
                Size size = new Size(p.width(), p.height(), p.shape(), p.pad());
                if (!sizes.contains(size)) sizes.add(size);
                if (sizes.size() > 256) throw new IllegalArgumentException("over 256 sizes of spot");
                s.add(p.x() - m.middleX() + 2048 << 20 | p.y() - m.middleY() + 2048 << 8 | sizes.indexOf(size));
            }
            for (AimMap.Wire p : m.wires()) w.add(p.from() << 7 | p.to());
            List<Integer> f = new ArrayList<>();
            for (AimMap.Fold p : m.folds()) {
                AimMap.Spot in = p.inner().get(0);
                Size size = new Size(in.width(), in.height(), in.shape(), in.pad());
                if (!sizes.contains(size)) sizes.add(size);
                if (sizes.size() > 256) throw new IllegalArgumentException("over 256 sizes of spot");
                f.add(sizes.indexOf(size) << 17 | p.rows() << 14 | p.inner().size() << 7 | p.spot());
            }
            folds.add(f);
            spots.add(s);
            wires.add(w);
            maps.add(m.reachX() << 21 | m.reachY() << 10 | m.hue() / 2 << 2);
        }
        List<Integer> counts = aims.maps.stream().map(m -> m.spots().size()).toList();
        return (table("mcb_aim_spot", spots) + table("mcb_aim_wire", wires) + table("mcb_aim_fold", folds)
                + "uint mcb_aim_map(uint i) {\n" + Shaders.selectTree(padded(maps)) + "}\n"
                + "uint mcb_aim_count(uint i) {\n" + Shaders.selectTree(padded(counts)) + "}\n"
                + "uint mcb_aim_sizes(uint i) {\n" + Shaders.selectTree(padded(sizes.stream().map(s -> s.w() << 16 | s.h() << 8 | s.pad() << 2 | s.shape().ordinal()).toList())) + "}\n"
                + cards(VERTEX)).replace("@RED@", String.valueOf(RED)).replace("@ZOOM@", String.format(Locale.ROOT, "%.1f", 1 / ZOOM))
                .replace("@SCALE@", String.format(Locale.ROOT, "%.4f", AimMap.MOUSE_SCALE))
                .replace("@HALF@", (AimContent.ROWS * 64) + ".0").replace("@REACH@", AimMap.REACH + ".0").replace("@FADE@", AimMap.FADE + ".0")
                .replace("@FOLDLEAST@", String.format(Locale.ROOT, "%.4f", FOLD_LEAST)).replace("@FOLDSTEPS@", String.format(Locale.ROOT, "%.1f", 1 / FOLD_STEP))
                .replace("@FOLDTICKS@", FOLD + ".0").replace("@FOLDSTEP@", AimMap.FOLD_STEP + ".0").replace("@FOLDGAP@", AimMap.FOLD_GAP + ".0")
                .replace("@COUNTW@", AimMap.COUNT_WIDTH / 2 + ".0").replace("@COUNTH@", AimMap.COUNT_HEIGHT / 2 + ".0")
                .replace("@BPIXEL@", AimMap.BACKDROP_PIXEL + ".0").replace("@BSIDE@", AimMap.BACKDROP_SIDE + ".0")
                .replace("@ENCODED@", String.valueOf(ENCODED)).replace("@STEPS@", (1200 * STEPS) + ".0");
    }

    static String fragment(Aims aims) {
        return aims.maps.isEmpty() ? "" : cards(FRAGMENT).replace("@STEPS@", STEPS + ".0").replace("@BSIDE@", String.valueOf(AimMap.BACKDROP_SIDE));
    }

    /** At the head of mcb_fragment: a piece is drawn by {@link #FRAGMENT}. */
    static String fragmentHook(Aims aims) {
        return aims.maps.isEmpty() ? "" : "if (code.w >= " + (ENCODED - 0.5) + " && code.w < 65535.5) return mcb_aim_fragment(code, mcbFootprint);\n";
    }

    /** How a line or card is placed and opened, for both shaders' constants. */
    private static String cards(String glsl) {
        return glsl.replace("@CARDW@", AimCards.WIDTH + ".0").replace("@LINEY@", AimCards.LINE_Y + ".0")
                .replace("@LINE@", LINE + ".0").replace("@UNFOLD@", UNFOLD + ".0").replace("@PULSE@", PULSE + ".0").replace("@NOSTAMP@", Palette.NO_STAMP + ".0")
                .replace("@CARDZOOM@", Palette.CARD_ZOOM + ".0").replace("@SYMBOLS@", String.valueOf(Palette.SYMBOLS));
    }

    /** In text.vsh, before a view's maps are placed: what {@link #vertexCard} calls. */
    static String vertexDeclared(Aims aims) {
        return aims.maps.isEmpty() ? "" : "\nint mcb_aim_card(vec2 uv, out ivec4 card);\n";
    }

    /** In text.vsh, where a hover layer is placed: a card ({@code Palette.markCard}) is placed here instead. */
    static String vertexCard(Aims aims) {
        return aims.maps.isEmpty() ? "" : "if (mcb_symbol(ivec2(2, 0)) == 0) mcbPriority = mcb_aim_card(mcbUv, mcbCard);\n                        else ";
    }

    /** In text.fsh, once a map's pixel is worked out: a card's is unfolded and lit. */
    static String fragmentCard(Aims aims) {
        return aims.maps.isEmpty() ? "" : "if (mcbMap == 7 && mcb_symbol(ivec2(2, 0)) == 0) mcbPicture = mcb_aim_card_colour(mcbPicture, mcbTex, int(round(code.b)), code.w - @EVIEW@);\n";
    }

    private static final String VERTEX = """

            // The fold that is open or opens, how many spots it holds, how many to a column, and the size of them; 0 for none.
            uint mcbFoldCount = 0u, mcbFoldRows = 1u, mcbFoldSize = 0u;
            // Where its spot is, how far it has opened, and how much room it makes; and of the one it takes the place of, where its
            // spot is, how much room it still has, and whether the opening one's spot was moved over by it.
            vec2 mcbFoldAt = vec2(0.0);
            float mcbFoldOpen = 0.0, mcbFoldRoom = 0.0, mcbUnfoldAt = 0.0, mcbUnfoldRoom = 0.0, mcbUnfoldMoved = 0.0;

            vec2 mcb_aim_base(uint map, uint i) {
                uint w = mcb_aim_spot(map, i);
                return vec2(float(w >> 20) - 2048.0, float((w >> 8) & 4095u) - 2048.0);
            }

            // Sets them from AimShader.fold's three: before any of a map's places is asked for.
            void mcb_aim_unfold(uint map, uint from, uint to, float stamp) {
                float since = stamp > 59.5 ? 1.0e6 : mod(GameTime * 24000.0 - stamp, 60.0);
                if (since > 50.0 && since < 60.0) since = 0.0;
                float left = 1.0 - clamp(since / @FOLDTICKS@, 0.0, 1.0);
                left = left * left * left;
                if (to > 0u) {
                    uint f = mcb_aim_fold(map, to - 1u);
                    mcbFoldCount = (f >> 7) & 127u;
                    mcbFoldRows = max((f >> 14) & 7u, 1u);
                    mcbFoldSize = f >> 17;
                    mcbFoldAt = mcb_aim_base(map, f & 127u);
                    mcbFoldOpen = 1.0 - left;
                    mcbFoldRoom = float((mcbFoldCount + mcbFoldRows - 1u) / mcbFoldRows) * @FOLDSTEP@ * mcbFoldOpen;
                }
                if (from > 0u) {
                    uint f = mcb_aim_fold(map, from - 1u);
                    uint rows = max((f >> 14) & 7u, 1u);
                    mcbUnfoldAt = mcb_aim_base(map, f & 127u).x;
                    mcbUnfoldRoom = float((((f >> 7) & 127u) + rows - 1u) / rows) * @FOLDSTEP@ * left;
                    mcbUnfoldMoved = to > 0u && mcbFoldAt.x < mcbUnfoldAt ? 1.0 : 0.0;
                }
            }

            // How many spots there are, the open fold's last.
            uint mcb_aim_all(uint map) { return mcb_aim_count(map) + mcbFoldCount; }

            // Spot [i] of a map: its middle from the map's, and half its width and height; its shape, and its picture's pad times 4.
            // AimMap.place is this, once all has opened. While it does, the opening fold's own spot stays where it is.
            vec4 mcb_aim_place(uint map, uint i, out int shape) {
                uint own = mcb_aim_count(map);
                uint s;
                vec2 at;
                if (i < own) {
                    uint w = mcb_aim_spot(map, i);
                    s = mcb_aim_sizes(w & 255u);
                    at = vec2(float(w >> 20) - 2048.0, float((w >> 8) & 4095u) - 2048.0);
                    float x = at.x;
                    if (x < mcbFoldAt.x) at.x -= mcbFoldRoom;
                    at.x -= mcbUnfoldRoom * ((x < mcbUnfoldAt ? 1.0 : 0.0) - mcbUnfoldMoved);
                } else {
                    s = mcb_aim_sizes(mcbFoldSize);
                    uint k = i - own, column = k / mcbFoldRows;
                    float high = float(min(mcbFoldRows, mcbFoldCount - min(mcbFoldCount, column * mcbFoldRows)));
                    at = mcbFoldAt + vec2(-@FOLDGAP@ - float(column) * @FOLDSTEP@, (float(k - column * mcbFoldRows) - (high - 1.0) * 0.5) * @FOLDSTEP@) * mcbFoldOpen;
                }
                shape = int(s & 255u);
                return vec4(at, float(s >> 16) * 0.5, float((s >> 8) & 255u) * 0.5);
            }

            // Which spot is picked with the aim at [aim], and by how much: nothing is at 0 or less. AimMap.pick is this.
            float mcb_aim_near(uint map, vec2 aim, out uint which) {
                float best = 1.0e6, second = 1.0e6;
                uint count = mcb_aim_all(map);
                which = 0u;
                int shape;
                for (uint k = 0u; k < count; k++) {
                    vec4 s = mcb_aim_place(map, k, shape);
                    float d = length(aim - s.xy) - max(s.z, s.w);
                    if (d < best) { second = best; best = d; which = k; }
                    else if (d < second) second = d;
                }
                return min(second - best, @REACH@ - best);
            }

            // The aim: so many units for a degree of turn, held inside the map. The server's is the same (Views.turnedClient).
            vec2 mcb_aim_aim(uint map, vec3 ahead, float speed) {
                uint info = mcb_aim_map(map);
                vec3 right = vec3(-ahead.z, 0.0, ahead.x);
                vec3 lookAt = normalize(-vec3(ModelViewMat[0][2], ModelViewMat[1][2], ModelViewMat[2][2]));
                vec2 turn = degrees(vec2(atan(dot(lookAt, right), dot(lookAt, ahead)), asin(clamp(-lookAt.y, -1.0, 1.0))));
                vec2 limit = vec2(float(info >> 21), float((info >> 10) & 2047u));
                return clamp(turn * (speed / @SCALE@), -limit, limit);
            }

            // Square whatever the window's shape: so many canvas pixels high, as wide as that makes it.
            vec2 mcb_aim_window() { return vec2(@HALF@ * ScreenSize.x / ScreenSize.y, @HALF@); }

            // Half how far out of a spot of [half_] its line starts, whole; and from its middle to where the line meets the card.
            float mcb_aim_out(vec2 half_, float zoom) { return min(511.0, floor(max(half_.x, half_.y) * 0.61 * zoom + 3.5)); }
            vec2 mcb_aim_tip(float at, float out_) {
                float rise = out_ * 1.42 + 34.0;
                return vec2(floor(clamp(mcb_aim_window().x - @CARDW@ - 24.0 - at, 40.0, rise + 76.0)), -rise);
            }

            // Ticks since [stamp], a tick of the server's: under 0 while still to come, very many for none.
            float mcb_aim_since(float stamp) {
                if (stamp >= @NOSTAMP@) return 1.0e6;
                float since = mod(GameTime * 24000.0 - stamp, 24000.0);
                return since > 12000.0 ? since - 24000.0 : since;
            }

            // How far along, in ticks, what opens or closes since [since] is: the line's first, then the card's.
            float mcb_aim_run(float since, bool closes) { return closes ? @LINE@ + @UNFOLD@ - 2.0 * max(since, 0.0) : since; }

            // A map of a spot's card (Palette.markCard), over the view while its spot is open or closes. Its priority if it shows, else 0.
            int mcb_aim_card(vec2 uv, out ivec4 card) {
                card = ivec4(0);
                uint map = uint(mcb_symbol(ivec2(3, 0))), me = uint(mcb_symbol(ivec2(2, 1)));
                int state = mcb_symbol(ivec2(3, 1));
                if (state == 0) return 0;
                int flags = mcb_symbol(ivec2(5, 1));
                uint fold = uint(mcb_layer_edge(14, 1));
                mcb_aim_unfold(map, uint(flags >> 2), fold >> 6, float(fold & 63u));
                if (me >= mcb_aim_all(map)) return 0;
                float speed = float((mcb_symbol(ivec2(4, 0)) * @SYMBOLS@ + mcb_symbol(ivec2(5, 0))) * @SYMBOLS@ + mcb_symbol(ivec2(4, 1))) / @LAYERSPEED@;
                vec3 axis = (flags & 2) == 0 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 0.0, 1.0);
                vec2 aim = mcb_aim_aim(map, (flags & 1) == 1 ? -axis : axis, speed);
                // Its spot's own zoom glides on the client over as many ticks (AimPieces.GLIDE).
                float zoom = mix(mcb_layer_edge(10, 0), mcb_layer_edge(10, 1), clamp(mcb_aim_since(mcb_layer_edge(12, 0)) / 4.0, 0.0, 1.0)) / @CARDZOOM@;
                float open = clamp((mcb_aim_run(mcb_aim_since(mcb_layer_edge(12, 1)), state == 2) - @LINE@) / @UNFOLD@, 0.0, 1.0);
                if (open <= 0.0) return 0;
                int shape;
                vec4 s = mcb_aim_place(map, me, shape);
                vec2 window = mcb_aim_window(), at = (s.xy - aim) * zoom;
                at += mcb_aim_tip(at.x, mcb_aim_out(s.zw, zoom)) - vec2(0.0, @LINEY@);
                at.y = clamp(at.y, 16.0 - window.y, max(16.0 - window.y, window.y - 16.0 - mcb_layer_edge(8, 1)));
                // On whole pixels of the window, or its text shimmers as it moves.
                float unit = window.y * 2.0 / ScreenSize.y;
                at = floor(at / unit + 0.5) * unit;
                at += vec2(mcb_layer_edge(6, 0), mcb_layer_edge(6, 1) - 2.0) + uv * 128.0;
                gl_Position = mcb_flat(vec2(at.x, -at.y) / window);
                float run = mcb_aim_since(mcb_layer_edge(14, 0)) / @PULSE@;
                int lit = run > 0.0 && run < 1.0 ? 1 + int(run * 62.0) : 0;
                card = ivec4(0, int(open * 1000.0) | lit << 10, 0, int((mcb_aim_map(map) >> 2) & 255u));
                return state == 2 ? 1 : 2;
            }

            void mcb_aim_vertex() {
                ivec4 c = ivec4(round(Color * 255.0));
                if (c.r != @RED@ || c.a < 64 || c.a >= 128) return;
                int flagged = mcb_flag_axis();
                gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
                if (flagged != 0 && flagged != 2) return;
                uint map = uint(c.g >> 3), me = uint((c.g & 7) << 4 | c.b >> 4);
                int role = (c.a & 31) >> 2, look = (c.b & 15) | ((c.a & 3) << 4);

                vec3 axis = flagged == 0 ? vec3(1.0, 0.0, 0.0) : vec3(0.0, 0.0, 1.0);
                float along = dot(Position, axis);
                vec3 ahead = axis * sign(along);
                vec3 right = vec3(-ahead.z, 0.0, ahead.x);
                vec2 corner = vec2(dot(Position, right) < 0.0 ? -1.0 : 1.0, Position.y > 0.0 ? -1.0 : 1.0);
                float zoom = abs(Position.y) * @ZOOM@;

                if (role != 3) {
                    uint fold = uint(max(round((abs(dot(Position, right)) - @FOLDLEAST@) * @FOLDSTEPS@), 0.0));
                    mcb_aim_unfold(map, fold >> 11, (fold >> 6) & 31u, float(fold & 63u));
                }

                float hue = float((mcb_aim_map(map) >> 2) & 255u);
                vec2 aim = mcb_aim_aim(map, ahead, (abs(along) - 0.5) * 512.0);
                vec2 halfWindow = mcb_aim_window();
                uint which;
                float near = mcb_aim_near(map, aim, which);
                float pick = which == me && near > 0.0 ? mix(0.4, 1.0, smoothstep(0.0, @FADE@, near)) : 0.0;

                // The clock of the energy, in steps, as two numbers under 256.
                int clock = int(mod(floor(GameTime * @STEPS@), 65536.0));
                vec2 ticks = vec2(float(clock & 255), float(clock >> 8)) * 2048.0;
                float layer = 0.0;
                vec2 at = vec2(0.0);
                vertexColor = vec4(1.0, 0.0, 0.0, 0.0);
                if (role == 0) {
                    int shape;
                    vec4 s = mcb_aim_place(map, me, shape);
                    at = (s.xy - aim + corner * (s.zw + float(shape >> 2)) * (1.0 + 0.22 * pick)) * zoom;
                    layer = pick > 0.0 ? 6.0 : 5.0;
                    vertexColor.rg = mix(vec2(0.86, 0.0), vec2(1.12, 0.04), pick);
                } else if (role == 1) {
                    uint ends = mcb_aim_wire(map, me);
                    int shape;
                    vec2 from = mcb_aim_place(map, ends >> 7, shape).xy, to = mcb_aim_place(map, ends & 127u, shape).xy;
                    vec2 way = to - from;
                    float size = max(length(way), 1.0);
                    vec2 dir = way / size;
                    vec2 p = way * 0.5 + dir * (corner.x * (size * 0.5 + 6.0)) + vec2(-dir.y, dir.x) * (corner.y * 14.0);
                    at = (from + p - aim) * zoom;
                    layer = 3.0;
                    texCoord0 = p;
                    vertexColor.rgb = vec3(way + 1024.0 + ticks, float(look) * 256.0 + hue);
                } else if (role == 2) {
                    int shape;
                    vec4 s = mcb_aim_place(map, me, shape);
                    vec2 p = corner * (look == 3 ? vec2(max(s.z, s.w) * 3.2) : vec2(max(s.z, s.w) + 15.0));
                    at = (s.xy - aim + p * (1.0 + 0.22 * pick)) * zoom;
                    layer = pick > 0.0 ? 4.0 : 2.0;
                    texCoord0 = p;
                    vertexColor.rgb = vec3(s.zw * 2.0 + ticks, float(look * 4 + (shape & 3)) * 256.0 + hue);
                } else if (role == 7) {
                    // What is written over a fold's spot.
                    int shape;
                    vec4 s = mcb_aim_place(map, me, shape);
                    at = (s.xy - aim + (vec2(0.0, -s.w - @COUNTH@ + 2.0) + corner * vec2(@COUNTW@, @COUNTH@)) * (1.0 + 0.22 * pick)) * zoom;
                    layer = 7.0;
                    vertexColor.rg = vec2(1.0, 0.0);
                    role = 0;
                } else if (role > 3) {
                    // The line from a spot to its card.
                    int shape;
                    vec4 s = mcb_aim_place(map, me, shape);
                    vec2 from = (s.xy - aim) * zoom;
                    float out_ = mcb_aim_out(s.zw, zoom);
                    vec2 tip = mcb_aim_tip(from.x, out_);
                    vec2 p = vec2(corner.x < 0.0 ? 0.0 : max(tip.x, -tip.y) + 14.0, corner.y < 0.0 ? tip.y - 24.0 : 0.0);
                    float since = look >= 60 ? 1.0e6 : mod(GameTime * 24000.0 - float(look), 60.0);
                    // The client's clock may be a little behind the server's.
                    if (since > 50.0 && since < 60.0) since = 0.0;
                    float open = role == 6 ? 1.0 : clamp(mcb_aim_run(since, role == 5) / @LINE@, 0.0, 1.0);
                    if (open <= 0.0) return;
                    float lit = role == 6 && since < @PULSE@ ? 1.0 + floor(since / @PULSE@ * 62.0) : 0.0;
                    at = from + p;
                    layer = 7.0;
                    texCoord0 = p;
                    vertexColor.rgb = vec3(tip.x + out_ * 2048.0, floor(open * 127.0) + float(clock & 2047) * 128.0, hue + lit * 256.0);
                    role = 3;
                    me = 2u;
                } else if (me == 0u) {
                    // The backdrop: the whole window, and where its picture is in the font's texture.
                    vec2 size = vec2(textureSize(Sampler0, 0));
                    vec2 base = round(texCoord0 * size - (corner * 0.5 + 0.5) * @BSIDE@);
                    at = corner * halfWindow;
                    texCoord0 = (aim + at / zoom) / @BPIXEL@;
                    vertexColor.rg = base;
                } else {
                    at = corner * 24.0;
                    layer = 8.0;
                }
                gl_Position = mcb_flat(vec2(at.x, -at.y) / halfWindow);
                bool rev = mcb_reversed() > 0.5;
                vertexColor.a = float(@ENCODED@ + role + (role == 3 && me == 1u ? -3 : 0) + int(layer) * 4 + (rev ? 64 : 0) + int(me) * 128 + ((c.a & 32) != 0 ? 32768 : 0));
            }
            """;

    private static final String FRAGMENT = """

            // ---- A piece of an aimed map (AimShader) ----
            float mcb_aim_hash(vec3 p) {
                p = fract(p * vec3(0.1031, 0.1030, 0.0973));
                p += dot(p, p.yzx + 33.33);
                return fract((p.x + p.y) * p.z);
            }
            float mcb_aim_corner(vec2 cell, vec2 d) {
                float a = mcb_aim_hash(vec3(mod(cell, 1024.0), 5.0)) * 6.2831853;
                return cos(a) * d.x + sin(a) * d.y;
            }
            float mcb_aim_noise(vec2 p) {
                vec2 i = floor(p), f = p - i;
                vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
                float n = mix(mix(mcb_aim_corner(i, f), mcb_aim_corner(i + vec2(1.0, 0.0), f - vec2(1.0, 0.0)), u.x),
                              mix(mcb_aim_corner(i + vec2(0.0, 1.0), f - vec2(0.0, 1.0)), mcb_aim_corner(i + vec2(1.0), f - vec2(1.0)), u.x), u.y);
                return clamp(0.5 + n * 0.95, 0.0, 1.0);
            }
            // A number that eases to another at each whole step of [drift].
            float mcb_aim_drift(float x, float salt, float seed, float drift) {
                float stage = floor(drift), f = drift - stage;
                f = f * f * (3.0 - 2.0 * f);
                stage = mod(stage, 512.0);
                return mix(mcb_aim_hash(vec3(x, stage * 7.0 + salt, seed)), mcb_aim_hash(vec3(x, stage * 7.0 + 7.0 + salt, seed)), f);
            }
            vec3 mcb_aim_hsl(float hue, float s, float l) {
                vec3 k = mod(vec3(0.0, 8.0, 4.0) + hue / 30.0, 12.0);
                return l - s * min(l, 1.0 - l) * clamp(min(k - 3.0, 9.0 - k), -1.0, 1.0);
            }
            // The energy's four colours, light to deep, over the stone.
            vec4 mcb_aim_ink(float v, float hue, float sat) {
                const vec3 stone = vec3(0.075, 0.07, 0.08);
                if (v > 0.8) return vec4(mcb_aim_hsl(hue, 0.5 * sat, 0.84), 1.0);
                if (v > 0.52) return vec4(mix(stone, mcb_aim_hsl(hue, 0.58 * sat, 0.6), 0.94), 1.0);
                if (v > 0.3) return vec4(mix(stone, mcb_aim_hsl(hue, 0.5 * sat, 0.4), 0.84), 1.0);
                if (v > 0.16) return vec4(mix(stone, mcb_aim_hsl(hue, 0.42 * sat, 0.24), 0.67), 1.0);
                return vec4(0.0);
            }
            float mcb_aim_bayer(vec2 q) {
                ivec2 p = ivec2(floor(q)) & 3;
                int e = p.x ^ p.y;
                return float((e & 1) * 8 + (p.y & 1) * 4 + (e >> 1) * 2 + (p.y >> 1)) / 16.0;
            }
            // [f] is how near the energy is, [core] 0 for its light, 1 for a strong core, 2 a faint one, 3 behind a spot.
            vec4 mcb_aim_glow(vec2 q, float f, float boost, int core, float t, float hue, float sat, float seed) {
                if (f <= 0.03) return vec4(0.0);
                float n = mcb_aim_noise(q * 0.27 + vec2(seed * 17.0, seed * 5.0 - t));
                float v = core == 0 ? f * (0.1 + 1.3 * n) + boost * 0.9
                        : core == 3 ? 0.28 + 0.3 * n : (0.8 + 0.35 * n) * (core == 2 ? 0.55 : 1.0) + boost;
                return mcb_aim_ink(v + (mcb_aim_bayer(q) - 0.5) * 0.16, hue, sat);
            }

            // All of it in the energy's own pixels, a unit and a half each.
            vec4 mcb_aim_wire_at(vec2 q, vec2 way, int look, float t, float hue, float seed) {
                float size = max(length(way), 0.01);
                vec2 dir = way / size;
                float a = dot(q, dir), b = dot(q, vec2(-dir.y, dir.x)), along = clamp(a / size, 0.0, 1.0);
                // A long one has a few kinks, a short one none.
                float kinks = floor(size * 1.5 / 52.0 + 0.5), bend = 0.0, slope = 0.0;
                if (kinks >= 2.0) {
                    float i = min(floor(along * kinks), kinks - 1.0), most = min(7.0, size * 0.09);
                    float x = i < 0.5 ? 0.0 : floor((mcb_aim_hash(vec3(i, 11.0, seed)) * 2.0 - 1.0) * most * 0.5 + 0.5) * 1.333;
                    float y = i > kinks - 1.5 ? 0.0 : floor((mcb_aim_hash(vec3(i + 1.0, 11.0, seed)) * 2.0 - 1.0) * most * 0.5 + 0.5) * 1.333;
                    bend = mix(x, y, along * kinks - i);
                    slope = (y - x) * kinks / size;
                }
                float d = length(vec2((b - bend) / sqrt(1.0 + slope * slope), max(0.0, max(-a, a - size))));
                vec4 groove = vec4(0.33, 0.268, 0.212, 1.0);
                if (look == 0) return d < 0.9 ? groove : vec4(0.0);
                bool lit = look == 1, strong = lit || (look > 2 && along <= float(look - 2) / 61.0);
                float f = d > 3.2 ? 0.0 : d < 0.9 ? 1.0 : pow(1.0 - (d - 0.9) / 2.3, 1.7);
                float away = (along - fract(t * (lit ? 0.22 : 0.12) + mcb_aim_hash(vec3(seed, 3.0, 9.0)))) * size;
                float boost = exp(-away * away / 20.0) * (strong ? 1.0 : 0.6) * f;
                vec4 c = mcb_aim_glow(q, f, boost, d < 0.9 ? (strong ? 1 : 2) : 0, t, hue, strong ? 1.0 : 0.0, seed);
                return c.a > 0.0 ? c : d <= 1.8 ? groove : vec4(0.0);
            }

            float mcb_aim_side(vec2 q, vec2 a, vec2 b, inout bool inside) {
                vec2 e = b - a, p = q - a;
                if (e.x * p.y - e.y * p.x < 0.0) inside = false;
                return length(p - e * clamp(dot(p, e) / max(dot(e, e), 1.0e-6), 0.0, 1.0));
            }
            // The light round a spot [size] big: its outline, and with [look] 3 the arcs that crackle out of it.
            vec4 mcb_aim_light_at(vec2 q, vec2 size, int look, int shape, float t, float hue, float seed) {
                vec2 h = size * 0.5;
                bool bright = look >= 2;
                float strength = bright ? 1.0 : 0.5;
                float most = max(h.x, h.y), round_ = length(q) - most;
                float f = shape != 0 && round_ >= 0.0 && round_ <= 4.5 ? pow(1.0 - round_ / 4.5, 1.6) * 0.75 * strength : 0.0;
                float boost = 0.0;
                int core = 0;
                vec2 p = vec2(abs(q.x), shape == 0 ? q.y : abs(q.y));
                vec2 a = shape == 0 ? vec2(0.0, -h.y) : vec2(h.x, 0.0), b = shape == 1 ? vec2(h.x, 0.42 * h.y) : h;
                vec2 c = shape == 1 ? vec2(0.42 * h.x, h.y) : h;
                bool inside = true;
                float d = min(min(mcb_aim_side(p, a, b, inside), mcb_aim_side(p, b, c, inside)), mcb_aim_side(p, c, vec2(0.0, h.y), inside));
                if (inside) {
                    if (!bright) return vec4(0.0);
                    f = 1.0;
                    core = 3;
                } else if (bright && d <= 1.8) {
                    f = 1.0;
                    core = 1;
                } else if (d <= 7.8) {
                    f = max(f, pow(1.0 - min(1.0, (d - (bright ? 1.8 : 0.0)) / 6.0), 1.4) * 1.05 * strength);
                }
                if (look == 3 && core == 0) {
                    float count = size.x > 48.0 ? 9.0 : 7.0, part = 6.2831853 / count;
                    float turn = mcb_aim_hash(vec3(seed, 1.0, 2.0)) * 6.2831853 + t * 0.08, start = (size.x + size.y) * 0.1875;
                    float nearest = floor((atan(q.y, q.x) - turn) / part + 0.5);
                    for (float n = -1.0; n < 1.5; n++) {
                        float k = mod(nearest + n + 4096.0 * count, count);
                        float r1 = mcb_aim_hash(vec3(k, 3.0, seed)), r2 = mcb_aim_hash(vec3(k, 5.0, seed)), drift = t * 0.6 + r1;
                        float angle = turn + (k + (r1 - 0.5) * 0.6) * part;
                        vec2 dir = vec2(cos(angle), sin(angle));
                        float reach = size.x * (0.6 + r2 * 0.35) * (0.8 + 0.2 * mcb_aim_drift(k, 1.0, seed, drift));
                        float along = (dot(q, dir) - start) / reach;
                        if (along < 0.0 || along > 1.0) continue;
                        float i = min(floor(along * 5.0), 4.0), jag = size.x * 0.22;
                        float x = i < 0.5 ? 0.0 : (mcb_aim_drift(k * 31.0 + i, 0.0, seed, drift) - 0.5) * jag * (0.4 + i * 0.2);
                        float y = (mcb_aim_drift(k * 31.0 + i + 1.0, 0.0, seed, drift) - 0.5) * jag * (0.6 + i * 0.2);
                        float slope = (y - x) * 5.0 / reach, taper = 1.0 - along;
                        float off = abs(dot(q, vec2(-dir.y, dir.x)) - mix(x, y, along * 5.0 - i)) / sqrt(1.0 + slope * slope);
                        float wide = 3.2 * (0.55 + 0.65 * taper), middle = 0.9 * (0.6 + 0.9 * taper);
                        if (off > wide) continue;
                        float g = (off < middle ? 1.0 : pow(1.0 - (off - middle) / (wide - middle), 1.7)) * (0.7 + 0.3 * taper);
                        float away = (along - fract(t * 0.3 + mcb_aim_hash(vec3(k, 13.0, seed)))) * reach;
                        boost = max(boost, exp(-away * away / 20.0) * g);
                        if (g > f) {
                            f = g;
                            if (off < middle) core = 1;
                        }
                    }
                }
                return mcb_aim_glow(q, f, boost, core, t, hue, bright ? 1.0 : 0.0, seed + 40.0);
            }

            // The line from a spot out to its card's edge at [tip]: up at a slant, then across. [p] in canvas pixels from the spot.
            vec4 mcb_aim_callout(vec2 p, float tip, float out_, float grown, float lit, float t, float hue) {
                p = (floor(p / 3.0) + 0.5) * 3.0;
                float rise = out_ * 1.42 + 34.0;
                const vec2 slant = vec2(0.70711, -0.70711);
                vec2 a = slant * (out_ * 2.0 + 4.0), k = vec2(rise, -rise);
                float first = length(k - a), second = abs(tip - rise), all = first + second, way = tip < rise ? -1.0 : 1.0;
                float s1 = clamp(dot(p - a, slant), 0.0, first), s2 = clamp((p.x - k.x) * way, 0.0, second);
                float d1 = length(p - a - slant * s1), d2 = length(p - k - vec2(s2 * way, 0.0));
                float s = d1 <= d2 ? s1 : first + s2, d = min(d1, d2), head = grown * all;
                // Its two ends: a stud on the spot, and a bar where the card hangs.
                d = min(d, max(0.0, length(p - a) - 4.0));
                if (grown > 0.98) d = min(d, length(vec2(p.x - tip, max(0.0, abs(p.y - k.y) - 13.0))));
                else if (s > head) return vec4(0.0);
                float f = d < 2.2 ? 1.0 : d > 9.0 ? 0.0 : pow(1.0 - (d - 2.2) / 6.8, 1.7);
                float away = s - fract(t * 0.55) * all, boost = exp(-away * away / 260.0) * 0.8;
                if (grown < 0.98) boost += exp(-(head - s) * (head - s) / 200.0);
                if (lit > 0.0) { away = s - lit * 1.6 * all; boost += 1.6 * exp(-away * away / 900.0); }
                return mcb_aim_glow(p / 3.0, f, boost * f, d < 2.2 ? 1 : 0, t, hue, 1.0, 91.0);
            }

            float mcb_aim_edge(int x, int y) { return float(mcb_symbol(ivec2(x, y)) * @SYMBOLS@ + mcb_symbol(ivec2(x + 1, y))); }
            // [c], the pixel [t] of a map of a card (Palette.markCard), as far as the card is open: out of the line's end across,
            // then up and down, its edges alight as they go.
            vec4 mcb_aim_card_colour(vec4 c, vec2 t, int state, float hue2) {
                if (c.a < 0.5) return c;
                vec2 p = vec2(mcb_aim_edge(6, 0), mcb_aim_edge(6, 1)) + t - vec2(0.0, 2.0);
                vec2 size = vec2(mcb_aim_edge(8, 0), mcb_aim_edge(8, 1));
                float open = float(state & 1023) / 1000.0, lit = float(state >> 10) / 63.0, hue = hue2 * 2.0;
                float across = 1.0 - pow(1.0 - clamp(open / 0.6, 0.0, 1.0), 3.0), down = clamp((open - 0.3) / 0.7, 0.0, 1.0);
                down = 1.0 - pow(1.0 - down, 3.0);
                float top = mix(@LINEY@ - 5.0, 0.0, down), bottom = mix(@LINEY@ + 5.0, size.y, down);
                float d = min(across * size.x - p.x, min(p.y - top, bottom - p.y));
                if (d < 0.0) return vec4(0.0);
                vec3 light = mcb_aim_hsl(hue, 0.6, 0.62), bright = mcb_aim_hsl(hue, 0.55, 0.86);
                float shut = 1.0 - smoothstep(0.55, 1.0, open);
                c.rgb = mix(c.rgb, light, 0.55 * shut * (1.0 - down));
                c.rgb = mix(c.rgb, bright, (1.0 - smoothstep(2.0, 12.0, d)) * shut);
                // The edge the line holds it by.
                if (p.x < 5.0) c.rgb = mix(light, bright, exp(-abs(p.y - @LINEY@) / 26.0));
                if (lit > 0.0) {
                    float away = p.x + p.y * 0.6 - (lit * 1.5 - 0.35) * (size.x + size.y * 0.6);
                    c.rgb = mix(c.rgb, bright, 0.65 * exp(-away * away / 3200.0));
                }
                return c;
            }

            bool mcb_aim_fragment(vec4 code, vec2 footprint) {
                int w = int(round(code.w)) - 1024;
                int role = w & 3, layer = (w >> 2) & 15;
                bool rev = (w & 64) != 0;
                bool behind = w >= 32768;
                w &= 32767;
                float seed = float(w >> 7);
                vec4 c;
                if (role == 0) {
                    // Its picture, sharp, each edge between two of its pixels as wide as one of the window's.
                    vec2 size = vec2(textureSize(Sampler0, 0)), wide = max(footprint * size / 128.0, vec2(1.0e-4));
                    vec2 p = texCoord0 * size - 0.5, i = floor(p), mixed = clamp((p - i - 0.5) / wide + 0.5, 0.0, 1.0);
                    ivec2 at = ivec2(i), most = ivec2(size) - 1;
                    vec4 c00 = texelFetch(Sampler0, clamp(at, ivec2(0), most), 0), c10 = texelFetch(Sampler0, clamp(at + ivec2(1, 0), ivec2(0), most), 0);
                    vec4 c01 = texelFetch(Sampler0, clamp(at + ivec2(0, 1), ivec2(0), most), 0), c11 = texelFetch(Sampler0, clamp(at + ivec2(1), ivec2(0), most), 0);
                    c00.rgb *= c00.a; c10.rgb *= c10.a; c01.rgb *= c01.a; c11.rgb *= c11.a;
                    c = mix(mix(c00, c10, mixed.x), mix(c01, c11, mixed.x), mixed.y);
                    if (c.a < 0.5) discard;
                    c = vec4(mix(min(c.rgb / c.a * code.r, vec3(1.0)), vec3(1.0), code.g), 1.0);
                } else if (role == 3 && w >> 7 > 0) {
                    ivec3 k = ivec3(round(code.rgb));
                    c = mcb_aim_callout(texCoord0, float(k.x & 2047), float(k.x >> 11), float(k.y & 127) / 127.0, float(k.z >> 8) / 63.0,
                                        float(k.y >> 7) / @STEPS@, float(k.z & 255) * 2.0);
                    if (c.a < 0.5) discard;
                } else if (role == 3) {
                    // The backdrop, repeated.
                    ivec2 at = ivec2(floor(mod(floor(texCoord0), @BSIDE@.0)));
                    c = vec4(texelFetch(Sampler0, ivec2(round(code.rg)) + clamp(at, ivec2(0), ivec2(@BSIDE@ - 1)), 0).rgb, 1.0);
                } else {
                    ivec3 k = ivec3(round(code.rgb));
                    float t = float((k.x >> 11) | (k.y >> 11) << 8) / @STEPS@, hue = float(k.z & 255) * 2.0;
                    vec2 size = vec2(float(k.x & 2047), float(k.y & 2047)), q = floor(texCoord0 / 1.5) + 0.5;
                    c = role == 1 ? mcb_aim_wire_at(q, (size - 1024.0) / 1.5, k.z >> 8, t, hue, seed)
                                  : mcb_aim_light_at(q, size / 1.5, k.z >> 10, (k.z >> 8) & 3, t, hue, seed);
                    if (c.a < 0.5) discard;
                }
                // Behind the view's canvas, in front of the world, each kind in its place whatever is drawn first.
                float step_ = 8.0e-6 * float(behind ? layer - 16 : layer), depth = rev ? 0.9999 + step_ : 0.0001 - step_;
                gl_FragDepth = depth;
                mcb_emit(c, depth, false);
                return true;
            }
            """;
}
