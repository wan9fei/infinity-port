package net.jhjack.gameplay.bingo;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import kotlin.sequences.Sequence;
import kotlin.sequences.SequencesKt;
import me.jfenn.bingo.common.utils.InventoryVisitorKt;
import me.jfenn.bingo.platform.IPlayerHandle;
import me.jfenn.bingo.platform.inventory.IInventory;
import me.jfenn.bingo.platform.item.IItemStack;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

class BingoInventorySnapshotTest {
    @Test
    void bingoNestedContainersAreExpandedOncePerPlayerAndCard() {
        // Run Bingo's actual recursive visitor over three test players, including a
        // container holding a bundle. Check both traversal counts and item identity/order.
        IItemStack leaf = stack(null, null);
        IItemStack bundle = stack(inventory(leaf), null);
        IItemStack box = stack(null, inventory(bundle));
        AtomicInteger reads = new AtomicInteger();
        var players = List.of(player(reads, inventory(box, leaf)), player(reads, inventory(leaf)),
                player(reads, inventory()));
        Sequence<List<IItemStack>> lazy = SequencesKt.map(players::iterator,
                p -> SequencesKt.toList(InventoryVisitorKt.allHeldStacks(p)));
        int passes = 26; // 25 non-permanent item entries, then a check for new captures
        for (int i = 0; i < passes; i++) SequencesKt.toList(lazy);
        assertEquals(78, reads.getAndSet(0));

        Sequence<List<IItemStack>> snapshot = BingoInventorySnapshot.capture(lazy);
        for (int i = 0; i < passes; i++) {
            var results = SequencesKt.toList(snapshot);
            assertEquals(3, results.size());
            assertEquals(4, results.get(0).size());
            assertSame(box, results.get(0).get(0));
            assertSame(bundle, results.get(0).get(1));
            assertSame(leaf, results.get(0).get(2));
            assertSame(leaf, results.get(0).get(3));
            assertEquals(1, results.get(1).size());
            assertTrue(results.get(2).isEmpty());
        }
        assertEquals(3, reads.get());
    }

    private static IInventory inventory(IItemStack... contents) {
        return (IInventory) Proxy.newProxyInstance(IInventory.class.getClassLoader(),
                new Class<?>[]{IInventory.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "iterator" -> List.of(contents).iterator();
                    default -> throw new AssertionError(method);
                });
    }

    private static IItemStack stack(IInventory bundle, IInventory box) {
        return (IItemStack) Proxy.newProxyInstance(IItemStack.class.getClassLoader(),
                new Class<?>[]{IItemStack.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getBundleInventory" -> bundle;
                    case "getContainerInventory" -> box;
                    default -> throw new AssertionError(method);
                });
    }

    private static IPlayerHandle player(AtomicInteger reads, IInventory inventory) {
        return (IPlayerHandle) Proxy.newProxyInstance(IPlayerHandle.class.getClassLoader(),
                new Class<?>[]{IPlayerHandle.class}, (proxy, method, args) -> {
                    if (!method.getName().equals("getAllInventories")) throw new AssertionError(method);
                    reads.incrementAndGet();
                    return List.of(inventory);
                });
    }

    @Test
    void manyObjectivesShareOneExpansionAndNextCardReadsAgain() {
        var expansions = new AtomicInteger();
        var teams = new ArrayList<>(List.of("red", "blue", "yellow"));
        Sequence<String> source = () -> {
            expansions.incrementAndGet();
            return teams.iterator();
        };
        BingoObjectiveThrottle.reset();
        Sequence<String> first = BingoInventorySnapshot.capture(source);
        for (int pass = 0; pass < 251; pass++) {
            var collected = new ArrayList<String>();
            first.iterator().forEachRemaining(collected::add);
            assertEquals(teams, collected);
        }
        assertEquals(1, expansions.get());
        teams.clear();
        assertFalse(BingoInventorySnapshot.capture(source).iterator().hasNext());
        assertEquals(2, expansions.get());
        assertTrue(BingoObjectiveThrottle.describe().contains("snapshots=2 playerScans=3"));
        BingoObjectiveThrottle.reset();
    }

    @Test
    void bingoStillMapsPlayerInventoriesBeforeItsObjectiveLoop() throws IOException {
        // A Kotlin compiler change can break an optional injection silently. Check the
        // slice against the actual Bingo jar supplied to this build, without booting MC.
        ClassNode node = new ClassNode();
        try (var input = getClass().getResourceAsStream(
                "/me/jfenn/bingo/common/card/objective/ItemObjectiveManager.class")) {
            assertNotNull(input);
            new ClassReader(input).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        var tick = node.methods.stream().filter(m -> m.name.equals("tick")
                && m.desc.equals("(Lme/jfenn/bingo/common/card/BingoCard;)V")).findFirst().orElseThrow();
        List<String> calls = new ArrayList<>();
        for (var insn : tick.instructions) {
            if (!(insn instanceof MethodInsnNode m)) continue;
            if (m.name.equals("getObjectives")) break;
            if (m.name.equals("getTeamPlayers") || m.name.equals("map")) {
                calls.add(m.owner + "." + m.name + m.desc);
            }
        }
        assertEquals(List.of(
                "me/jfenn/bingo/common/card/objective/ObjectiveService.getTeamPlayers"
                        + "(Lme/jfenn/bingo/common/card/BingoCard;)Lkotlin/sequences/Sequence;",
                "kotlin/sequences/SequencesKt.map"
                        + "(Lkotlin/sequences/Sequence;Lkotlin/jvm/functions/Function1;)Lkotlin/sequences/Sequence;"),
                calls);
    }
}
