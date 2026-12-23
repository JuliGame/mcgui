package ai.resourcepack.ui.framework.pack;

import ai.resourcepack.ui.framework.api.AimMap;
import ai.resourcepack.common.shader.PackSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import static ai.resourcepack.ui.framework.pack.TestPacks.PALETTE;
import static org.junit.jupiter.api.Assertions.*;

class AimsTest {
    private static BufferedImage solid(int side, int argb) {
        BufferedImage i = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) i.setRGB(x, y, argb);
        return i;
    }

    private static AimMap map(String id, int color) {
        return new AimMap(id, 205, solid(256, 0xFF000000 | color), List.of(
                new AimMap.Spot(0, 0, AimMap.Shape.BOX, 4, List.of(solid(60, 0xFFFF0000), solid(60, 0xFF00FF00))),
                new AimMap.Spot(100, -200, AimMap.Shape.TRIANGLE, 4, List.of(solid(48, 0x80123456))),
                new AimMap.Spot(-300, -400, AimMap.Shape.OCTAGON, 0, List.of(solid(48, 0xFF654321)))),
                List.of(new AimMap.Wire(0, 1), new AimMap.Wire(1, 2)));
    }

    private static final Aims AIMS = aims();

    private static Aims aims() {
        return new Aims(List.of(map("a/one", 0x101010), map("b", 0x202020)));
    }

    @Test
    void savedMapsLoadTheSame() throws IOException {
        Aims back = Aims.load(AIMS.save());
        assertEquals(2, back.maps.size());
        for (AimMap m : AIMS.maps) {
            assertEquals(m.print(), back.map(m.id()).print());
            assertEquals(AIMS.placed.get(m.id()).number(), back.placed.get(m.id()).number());
        }
    }

    @Test
    void thePackSaysWhichMapsItHolds() throws IOException {
        Map<String, Aims.Placed> read = Aims.read(AIMS.files().get(Aims.FILE));
        assertEquals(AIMS.placed.keySet(), read.keySet());
        for (AimMap m : AIMS.maps) {
            Aims.Placed a = AIMS.placed.get(m.id()), b = read.get(m.id());
            assertEquals(m.print(), b.print());
            assertEquals(a.number(), b.number());
            assertEquals(a.backdrop(), b.backdrop());
            assertArrayEquals(a.glyphs(), b.glyphs());
        }
        assertNotEquals(map("b", 0x202020).print(), map("b", 0x202021).print());
    }

    @Test
    void theBuiltPackCarriesThem(@TempDir Path dir) throws IOException {
        Path sounds = Files.createDirectories(dir.resolve("sounds"));
        Logger log = Logger.getLogger("test");
        Map<String, byte[]> with = ForeignShaders.unzip(ResourcePack.build(PALETTE, sounds, log, AIMS));
        for (String f : AIMS.files().keySet()) assertTrue(with.containsKey(f), f);
        assertFalse(ForeignShaders.unzip(ResourcePack.build(PALETTE, sounds, log)).containsKey(Aims.FILE));
    }

    @Test
    void theAimPicksTheNearestWithinReach() {
        AimMap m = map("m", 0);
        assertEquals(0, m.pick(10, 10));
        assertEquals(1, m.pick(100, -120));
        assertEquals(-1, m.pick(400, 400));
        assertEquals(-100, m.middleX());
        assertEquals(-200, m.middleY());
    }

    /** What ShadersTest asks of the shaders without maps, of those with them. */
    @Test
    void theShadersKeepTheirRulesWithMaps() throws IOException {
        Pattern direct = Pattern.compile("\\*=? *(0x[0-9A-Fa-f]{5,}|\\d{6,})u");
        Pattern array = Pattern.compile("\\[(\\d+)\\]\\s*\\(|\\w+\\[(\\d{2,})\\]");
        for (Shaders.Dialect d : Shaders.Dialect.values()) {
            String vsh = Shaders.textVsh(d, PALETTE, AIMS), fsh = Shaders.textFsh(d, PALETTE, AIMS);
            for (String src : new String[]{vsh, fsh}) {
                assertFalse(src.contains("@AIMS@"), d.name());
                assertFalse(direct.matcher(src).find(), d + ": a 32-bit constant multiplied directly");
                var arrays = array.matcher(src);
                while (arrays.find()) assertTrue(Integer.parseInt(arrays.group(1) != null ? arrays.group(1) : arrays.group(2)) < 32, d + ": " + arrays.group());
            }
            assertTrue(vsh.contains("mcb_aim_vertex") && fsh.contains("mcb_aim_fragment"), d.name());
            assertFalse(Shaders.textVsh(d, PALETTE).contains("mcb_aim_vertex"), d + ": no maps, no code for them");
            Path out = Files.createDirectories(Path.of("build", "aim-dump", d.name()));
            Files.writeString(out.resolve("text.vsh"), vsh, StandardCharsets.UTF_8);
            Files.writeString(out.resolve("text.fsh"), fsh, StandardCharsets.UTF_8);
        }
    }

    @Test
    void betterHudsShadersStillMerge(@TempDir Path dir) throws Exception {
        Path root = Path.of(AimsTest.class.getResource("/foreign-shaders/betterhud-2.2.0/pack.mcmeta").toURI()).getParent();
        Map<String, byte[]> theirs = new java.util.LinkedHashMap<>();
        try (var walk = Files.walk(root)) {
            for (Path f : walk.filter(Files::isRegularFile).toList()) theirs.put(root.relativize(f).toString().replace('\\', '/'), Files.readAllBytes(f));
        }
        byte[] zip = ResourcePack.build(PALETTE, Files.createDirectories(dir.resolve("sounds")), Logger.getLogger("test"), AIMS);
        ForeignShaders.Result r = ForeignShaders.merge(zip, new ForeignShaders.Found("BetterHud", "BetterHud/build", PackSource.ofBytes("BetterHud", theirs)), Shaders.Dialect.V1_21_11.minFormat);
        assertEquals(List.of(), r.refused());
        assertTrue(ForeignShaders.unzip(r.zip()).containsKey(Aims.FILE));
        PackSource merged = PackSource.ofBytes("merged", ForeignShaders.unzip(r.zip()));
        for (Shaders.Dialect d : Shaders.Dialect.values()) {
            Path out = Files.createDirectories(Path.of("build", "aim-merge-dump", d.name()));
            for (String half : new String[]{"vsh", "fsh"}) {
                String src = merged.resolve("assets/minecraft/shaders/core/" + d.textShader() + "." + half, d.minFormat).orElseThrow();
                assertTrue(src.contains("mcb_aim_"), d + " " + half);
                Files.writeString(out.resolve("text." + half), src, StandardCharsets.UTF_8);
            }
        }
    }

    @Test
    void theMapsAreLookedForInTheServersPackNotInANewerBetterHuds(@TempDir Path plugins) throws IOException {
        Path hud = plugins.resolve("BetterHud/build.zip"), nexo = plugins.resolve("Nexo/pack/pack.zip"), rp = plugins.resolve(MergeCheck.OUTPUTS.get("RPEngine"));
        Files.createDirectories(hud.getParent());
        Files.write(hud, new byte[1]);
        assertEquals(hud, MergeCheck.built(plugins));
        for (Path p : List.of(nexo, rp)) {
            Files.createDirectories(p.getParent());
            Files.write(p, new byte[1]);
            p.toFile().setLastModified(1_000_000L);
            hud.toFile().setLastModified(9_000_000L);
            assertEquals(p, MergeCheck.built(plugins));
            Files.delete(p);
        }
    }

    @Test
    void aPackWithNewMapsIsNotCalledAnOlderMcGuis(@TempDir Path plugins) throws IOException {
        Path sounds = Files.createDirectories(plugins.resolve("sounds"));
        Logger log = Logger.getLogger("test");
        byte[] before = ResourcePack.build(PALETTE, sounds, log), now = ResourcePack.build(PALETTE, sounds, log, AIMS);
        Path nexo = plugins.resolve("pack.zip");
        Files.write(nexo, now);
        MergeCheck check = new MergeCheck(plugins, before, log, n -> true);
        try (var zip = new java.util.zip.ZipFile(nexo.toFile())) {
            assertFalse(check.check(zip, new java.util.HashSet<>()).isEmpty());
            check.ours(now);
            assertEquals(List.of(), check.check(zip, new java.util.HashSet<>()));
        }
    }
}
