package ai.resourcepack.ui.framework.pack;

import ai.resourcepack.ui.framework.api.AimMap;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The {@link AimMap}s a pack holds: their places as tables of its text shader ({@link AimShader}), their pictures as a font,
 * and {@link #FILE}, which says which maps they are and where each picture is, so a server can tell what the pack its players
 * have was made from.
 */
public final class Aims {
    /** In a pack: its maps, by id: their number, their print, and the glyph of each spot's pictures. */
    public static final String FILE = "assets/uiengine/aim/maps.json";
    /** At most this many maps (5 bits of a piece's colour). */
    static final int MOST = 32;
    public static final Aims NONE = new Aims(List.of());
    public static final char CROSS = '\uE000', BLOCK = '\uE001';
    /** How high those two are. */
    public static final int CROSS_SIDE = 48, BLOCK_SIDE = 8;
    private static final int FIRST = 0xE010, LAST = 0xF8FF;

    /** Where a pack has a map: its number, its print, its shape's (null in a pack from before shapes), each spot's pictures' glyphs, those of each fold's spots, and each fold's counts'. */
    public record Placed(int number, String print, String shape, int[][] glyphs, int backdrop, int[][][] inner, int[][] counts) {}

    final List<AimMap> maps;
    final Map<String, Placed> placed = new LinkedHashMap<>();
    /** Every distinct picture, by its glyph. */
    private final Map<Integer, BufferedImage> pictures = new LinkedHashMap<>();

    public Aims(List<AimMap> maps) {
        TreeMap<String, AimMap> sorted = new TreeMap<>();
        for (AimMap m : maps) if (sorted.put(m.id(), m) != null) throw new IllegalArgumentException("two maps are " + m.id());
        if (sorted.size() > MOST) throw new IllegalArgumentException(sorted.size() + " maps; at most " + MOST);
        this.maps = List.copyOf(sorted.values());
        Map<String, Integer> known = new HashMap<>();
        for (int n = 0; n < this.maps.size(); n++) {
            AimMap m = this.maps.get(n);
            int[][] glyphs = new int[m.spots().size()][];
            for (int s = 0; s < glyphs.length; s++) glyphs[s] = m.spots().get(s).looks().stream().mapToInt(i -> glyph(known, i)).toArray();
            int[][][] inner = new int[m.folds().size()][][];
            int[][] counts = new int[inner.length][];
            for (int f = 0; f < inner.length; f++) {
                AimMap.Fold fold = m.folds().get(f);
                inner[f] = fold.inner().stream().map(s -> s.looks().stream().mapToInt(i -> glyph(known, i)).toArray()).toArray(int[][]::new);
                counts[f] = fold.counts().stream().mapToInt(i -> glyph(known, i)).toArray();
            }
            placed.put(m.id(), new Placed(n, m.print(), m.shape(), glyphs, glyph(known, m.backdrop()), inner, counts));
        }
    }

    private int glyph(Map<String, Integer> known, BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        int[] px = image.getRGB(0, 0, w, h, null, 0, w);
        return known.computeIfAbsent(w + ":" + Arrays.hashCode(px) + ":" + Arrays.stream(px).asLongStream().reduce(17, (a, b) -> a * 1000003 + b), k -> {
            int glyph = FIRST + pictures.size();
            if (glyph > LAST) throw new IllegalArgumentException("too many pictures");
            pictures.put(glyph, image);
            return glyph;
        });
    }

    public AimMap map(String id) {
        for (AimMap m : maps) if (m.id().equals(id)) return m;
        return null;
    }

    /** The files a pack needs for these, by path. */
    Map<String, byte[]> files() throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        List<String> providers = new ArrayList<>();
        provider(out, providers, "cross", ImageIO.read(Aims.class.getResource("/aim/cross.png")), 1, 1, List.of((int) CROSS));
        BufferedImage block = new BufferedImage(BLOCK_SIDE, BLOCK_SIDE, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < BLOCK_SIDE * BLOCK_SIDE; i++) block.setRGB(i % BLOCK_SIDE, i / BLOCK_SIDE, 0xFFFFFFFF);
        provider(out, providers, "block", block, 1, 1, List.of((int) BLOCK));
        // Pictures of one size share a sheet: a provider each would be hundreds of files.
        Map<String, List<Integer>> sizes = new TreeMap<>();
        pictures.forEach((glyph, i) -> sizes.computeIfAbsent(i.getWidth() + "x" + i.getHeight(), k -> new ArrayList<>()).add(glyph));
        for (Map.Entry<String, List<Integer>> size : sizes.entrySet()) {
            BufferedImage first = pictures.get(size.getValue().get(0));
            int w = first.getWidth(), h = first.getHeight(), per = Math.max(1, Math.min(16, 2048 / Math.max(w, h)));
            for (int from = 0, sheet = 0; from < size.getValue().size(); from += per * per, sheet++) {
                List<Integer> glyphs = size.getValue().subList(from, Math.min(size.getValue().size(), from + per * per));
                int cols = Math.min(per, glyphs.size()), rows = (glyphs.size() + cols - 1) / cols;
                BufferedImage all = new BufferedImage(cols * w, rows * h, BufferedImage.TYPE_INT_ARGB);
                for (int i = 0; i < glyphs.size(); i++) {
                    BufferedImage one = pictures.get(glyphs.get(i));
                    int x = i % cols * w, y = i / cols * h;
                    all.setRGB(x, y, w, h, one.getRGB(0, 0, w, h, null, 0, w), 0, w);
                    // The client measures a glyph to its last column with any alpha: too little to be drawn, in the corner.
                    if (all.getRGB(x + w - 1, y) >>> 24 == 0) all.setRGB(x + w - 1, y, 0x02000000);
                }
                provider(out, providers, size.getKey() + "_" + sheet, all, cols, rows, glyphs);
            }
        }
        out.put("assets/uiengine/font/aim.json", utf8("{\"providers\": [\n  " + String.join(",\n  ", providers) + "\n]}\n"));
        JsonObject all = new JsonObject();
        placed.forEach((id, p) -> {
            JsonObject o = new JsonObject();
            o.addProperty("number", p.number());
            o.addProperty("print", p.print());
            o.addProperty("shape", p.shape());
            o.addProperty("backdrop", p.backdrop());
            o.add("glyphs", json(p.glyphs()));
            JsonArray inner = new JsonArray();
            for (int[][] fold : p.inner()) inner.add(json(fold));
            o.add("inner", inner);
            o.add("counts", json(p.counts()));
            all.add(id, o);
        });
        out.put(FILE, utf8(all.toString()));
        return out;
    }

    private static JsonArray json(int[][] all) {
        JsonArray out = new JsonArray();
        for (int[] glyphs : all) {
            JsonArray one = new JsonArray();
            for (int g : glyphs) one.add(g);
            out.add(one);
        }
        return out;
    }

    private static int[][] glyphs(JsonArray all) {
        int[][] glyphs = new int[all.size()][];
        for (int s = 0; s < glyphs.length; s++) {
            JsonArray one = all.get(s).getAsJsonArray();
            glyphs[s] = new int[one.size()];
            for (int i = 0; i < glyphs[s].length; i++) glyphs[s][i] = one.get(i).getAsInt();
        }
        return glyphs;
    }

    /** What {@link #FILE} says. */
    public static Map<String, Placed> read(byte[] file) {
        Map<String, Placed> out = new LinkedHashMap<>();
        JsonObject all = JsonParser.parseString(new String(file, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : all.entrySet()) {
            JsonObject o = e.getValue().getAsJsonObject();
            // A pack from before folds has neither: its print tells it apart.
            JsonArray folds = o.has("inner") ? o.getAsJsonArray("inner") : new JsonArray();
            int[][][] inner = new int[folds.size()][][];
            for (int f = 0; f < inner.length; f++) inner[f] = glyphs(folds.get(f).getAsJsonArray());
            out.put(e.getKey(), new Placed(o.get("number").getAsInt(), o.get("print").getAsString(), o.has("shape") ? o.get("shape").getAsString() : null, glyphs(o.getAsJsonArray("glyphs")), o.get("backdrop").getAsInt(),
                    inner, o.has("counts") ? glyphs(o.getAsJsonArray("counts")) : new int[0][]));
        }
        return out;
    }

    /** One sheet of [cols] by [rows] pictures and its font provider. */
    private static void provider(Map<String, byte[]> out, List<String> providers, String name, BufferedImage sheet, int cols, int rows, List<Integer> glyphs) throws IOException {
        int h = sheet.getHeight() / rows;
        StringBuilder chars = new StringBuilder();
        for (int r = 0; r < rows; r++) {
            chars.append(r == 0 ? "\"" : ", \"");
            for (int c = 0; c < cols; c++) chars.append(String.format("\\u%04x", r * cols + c < glyphs.size() ? glyphs.get(r * cols + c) : 0));
            chars.append('"');
        }
        providers.add("{\"type\": \"bitmap\", \"file\": \"uiengine:font/aim/" + name + ".png\", \"ascent\": " + ascent(h) + ", \"height\": " + h + ", \"chars\": [" + chars + "]}");
        out.put("assets/uiengine/textures/font/aim/" + name + ".png", ResourcePack.png(sheet));
    }

    /** A picture's font ascent: a line's baseline is 7 pixels under its top. */
    public static int ascent(int height) {
        return Math.min(height, 7);
    }

    private static byte[] utf8(String s) {
        return s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    // ---------------------------------------------------------------- kept on disk, so a start builds the same pack again

    public byte[] save() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(2);
        out.writeInt(maps.size());
        for (AimMap m : maps) {
            out.writeUTF(m.id());
            out.writeInt(m.hue());
            image(out, m.backdrop());
            out.writeInt(m.spots().size());
            for (AimMap.Spot s : m.spots()) spot(out, s);
            out.writeInt(m.wires().size());
            for (AimMap.Wire w : m.wires()) {
                out.writeInt(w.from());
                out.writeInt(w.to());
            }
            out.writeInt(m.folds().size());
            for (AimMap.Fold f : m.folds()) {
                out.writeInt(f.spot());
                out.writeInt(f.inner().size());
                for (AimMap.Spot s : f.inner()) spot(out, s);
                out.writeInt(f.counts().size());
                for (BufferedImage i : f.counts()) image(out, i);
            }
        }
        return bytes.toByteArray();
    }

    private static void spot(DataOutputStream out, AimMap.Spot s) throws IOException {
        out.writeInt(s.x());
        out.writeInt(s.y());
        out.writeUTF(s.shape().name());
        out.writeInt(s.pad());
        out.writeInt(s.looks().size());
        for (BufferedImage i : s.looks()) image(out, i);
    }

    private static List<AimMap.Spot> spots(DataInputStream in) throws IOException {
        List<AimMap.Spot> spots = new ArrayList<>();
        for (int s = in.readInt(); s > 0; s--) {
            int x = in.readInt(), y = in.readInt();
            AimMap.Shape shape = AimMap.Shape.valueOf(in.readUTF());
            int pad = in.readInt();
            spots.add(new AimMap.Spot(x, y, shape, pad, images(in)));
        }
        return spots;
    }

    private static List<BufferedImage> images(DataInputStream in) throws IOException {
        List<BufferedImage> images = new ArrayList<>();
        for (int l = in.readInt(); l > 0; l--) images.add(image(in));
        return images;
    }

    public static Aims load(byte[] saved) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(saved));
        int version = in.readInt();
        if (version != 1 && version != 2) throw new IOException("not a list of maps this version reads");
        List<AimMap> maps = new ArrayList<>();
        for (int n = in.readInt(); n > 0; n--) {
            String id = in.readUTF();
            int hue = in.readInt();
            BufferedImage backdrop = image(in);
            List<AimMap.Spot> spots = spots(in);
            List<AimMap.Wire> wires = new ArrayList<>();
            for (int w = in.readInt(); w > 0; w--) wires.add(new AimMap.Wire(in.readInt(), in.readInt()));
            List<AimMap.Fold> folds = new ArrayList<>();
            for (int f = version < 2 ? 0 : in.readInt(); f > 0; f--) folds.add(new AimMap.Fold(in.readInt(), spots(in), images(in)));
            maps.add(new AimMap(id, hue, backdrop, spots, wires, folds));
        }
        return new Aims(maps);
    }

    private static void image(DataOutputStream out, BufferedImage image) throws IOException {
        byte[] png = ResourcePack.png(image);
        out.writeInt(png.length);
        out.write(png);
    }

    private static BufferedImage image(DataInputStream in) throws IOException {
        byte[] png = in.readNBytes(in.readInt());
        return ImageIO.read(new ByteArrayInputStream(png));
    }
}
