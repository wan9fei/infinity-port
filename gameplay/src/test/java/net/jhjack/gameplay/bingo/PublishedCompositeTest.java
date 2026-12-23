package net.jhjack.gameplay.bingo;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Exercises production reflection against the optional, real Bingo jar (not the test shadow classes). */
class PublishedCompositeTest {
    @TempDir Path temp;
    private void dependencies(Path jar, List<URL> urls) throws Exception {
        urls.add(jar.toUri().toURL());
        try (var zip = new JarFile(jar.toFile())) {
            for (var entry : Collections.list(zip.entries())) {
                if (!entry.getName().startsWith("META-INF/jars/") || !entry.getName().endsWith(".jar")) continue;
                Path nested = Files.createTempFile(temp, "dep", ".jar");
                try (var in = zip.getInputStream(entry)) { Files.copy(in, nested, StandardCopyOption.REPLACE_EXISTING); }
                dependencies(nested, urls);
            }
        }
    }
    @Test void aPublishedTenOfManyCannotBeRerolledToEleven() throws Exception {
        Path jar = Path.of("run/mods/bingo-2.15.1+mc26.3.jar");
        assumeTrue(Files.isRegularFile(jar), "Bingo is an optional integration");
        var urls = new ArrayList<URL>();
        dependencies(jar, urls);
        urls.add(CompositeGoalRandomizer.class.getProtectionDomain().getCodeSource().getLocation());
        try (var loader = new URLClassLoader(urls.toArray(URL[]::new), getClass().getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("me.jfenn.") || name.startsWith("kotlin.") || name.startsWith("kotlinx.") || name.startsWith("net.jhjack.gameplay.bingo.CompositeGoalRandomizer")) {
                    Class<?> type = findLoadedClass(name);
                    if (type == null) type = findClass(name);
                    if (resolve) resolveClass(type);
                    return type;
                }
                return super.loadClass(name, resolve);
            }
        }) {
            String base = "me.jfenn.bingo.common.card.data.";
            var ref = loader.loadClass(base + "ObjectiveDataReference$Id").getConstructor(String.class);
            var number = loader.loadClass(base + "NumberProvider");
            var dataClass = loader.loadClass(base + "ObjectiveData$SomeOf");
            var one = loader.loadClass(base + "NumberProvider$Constant").getConstructor(int.class).newInstance(1);
            var data = dataClass.getConstructor(Set.class, number, number, boolean.class)
                    .newInstance(Set.of(ref.newInstance("minecraft:clay_ball")), one, one, false);
            var entry = loader.loadClass("me.jfenn.bingo.common.card.objective.BingoObjective$SomeOfEntry");
            var ctor = entry.getConstructor(String.class, loader.loadClass(base + "ObjectiveData"), Set.class, int.class, int.class);
            String id = "infinity_bingo:rand_some_8_16";
            Object raw = ctor.newInstance(id, data, Set.of("minecraft:clay_ball"), 1, 1);
            var rewrite = loader.loadClass(CompositeGoalRandomizer.class.getName()).getMethod("rewrite", String.class, Object.class, Random.class, double.class, int.class, int.class, int.class, int.class);
            Object ten = roll(rewrite, id, raw, 2);
            Object eleven = roll(rewrite, id, raw, 3);
            assertEquals(10, entry.getMethod("getValueMin").invoke(ten));
            assertEquals(11, entry.getMethod("getValueMin").invoke(eleven));
            var members = (Set<?>)entry.getMethod("getSomeOfObjectives").invoke(ten);
            int max = (int)entry.getMethod("getValueMax").invoke(ten);
            assertEquals(members.size(), max);
            Object restored = ctor.newInstance(id, data, Set.copyOf(members), 10, max);
            var draws = new java.util.concurrent.atomic.AtomicInteger();
            assertNull(rewrite.invoke(null, id, restored, new Random(123) {
                @Override protected int next(int bits) { draws.incrementAndGet(); return super.next(bits); }
            }, 0.2, 1, 12, 3, 5));
            assertEquals(0, draws.get(), "must not reroll published members or threshold");
            assertEquals(10, entry.getMethod("getValueMin").invoke(restored));
        }
    }
    private static Object roll(java.lang.reflect.Method rewrite, String id, Object raw, int first) throws Exception {
        Object r = rewrite.invoke(null, id, raw, new Random(123) {
            boolean initial = true;
            @Override public int nextInt(int bound) {
                if (initial) { initial = false; assertEquals(9, bound); return first; }
                return super.nextInt(bound);
            }
        }, 0.2, 1, 12, 3, 5);
        assertNotNull(r);
        return r.getClass().getMethod("objective").invoke(r);
    }
}
