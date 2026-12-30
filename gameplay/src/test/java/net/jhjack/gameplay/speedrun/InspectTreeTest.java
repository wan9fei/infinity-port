package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.SpeedWire.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InspectTreeTest {
    private final Routes book = new Routes();
    private final Reason reason = new Reason(13, "", "stick", 8, List.of("oak_log", "oak_planks", "stick"),
            List.of(8, 32, 64));

    private Frame state(boolean restricted) {
        return new Frame(7, 0, null, "", List.of(), Map.of("oak_log", 8), 0, restricted, 0,
                false, 3, 0, "", Map.of("oak_log", List.of(reason)), List.of(), false);
    }

    @Test void versionTwoInventoryStillHasTheKnownCountOnly() {
        var old = new Gson().fromJson("""
                {"slot":2,"title":"","icon":"stick","count":3,"path":["oak_log","oak_planks","stick"]}
                """, Reason.class);
        assertEquals(List.of(3, 0, 0), old.counts());
        var frame = state(false);
        var restored = new Gson().fromJson(SpeedWire.payloads(frame).getFirst(), Frame.class);
        assertEquals(frame.reasons(), restored.reasons());
        assertEquals(List.of(8, 32, 64), restored.reasons().get("oak_log").getFirst().counts());
    }

    @Test void exactCardPathComesFromServerEvenIfClientAsksForDifferentQuantity() {
        book.add("stick", 4, Action.CRAFT, "", 0, new Input(List.of("birch_planks", "oak_planks"), 2, false));
        book.add("oak_planks", 4, Action.CRAFT, "", 0, Input.one("oak_log"));
        var packet = new Inspect(9, "oak_log", 12, 0, reason.hashCode(), 0);
        var frame = state(false);
        var tree = Speedrun.expand(packet, book, Map.of("oak_log", 7), frame);
        assertNotNull(tree);
        assertEquals("stick", tree.root());
        assertEquals(64, tree.quantity());
        assertEquals(List.of(64, 32, 8), tree.nodes().stream().map(RecipeTree.Node::count).toList());
        assertEquals(7, tree.nodes().getLast().held());
        assertEquals(tree, Speedrun.expand(packet, book, Map.of("oak_log", 7), frame.spectator()));
        assertNull(Speedrun.expand(packet, book, Map.of(), state(true)));
        assertNull(Speedrun.expand(new Inspect(1,"oak_log", 1, 0, 0, 0), book, Map.of(), frame));
        assertNull(Speedrun.expand(new Inspect(2,"oak_log", 1, 1, reason.hashCode(), 0), book, Map.of(), frame));
        assertNull(Speedrun.expand(new Inspect(3,"^hidden", 1, -1, 0, 0), book, Map.of(), frame));
    }

    @Test void ordinaryItemDoesNotRequireAnyHighlightAndUsesRequestedCardAmount() {
        book.add("iron_door", 3, Action.CRAFT, "crafting_table", 0, Input.of("iron_ingot", 6));
        var request = new Inspect(10, "iron_door", 7, -1, 0, 0);
        var tree = Speedrun.expand(request, book, Map.of(), state(false));
        assertEquals(18, tree.nodes().getLast().count());
        var data = Unpooled.buffer();
        try {
            Inspect.CODEC.encode(data, request);
            assertEquals(request, Inspect.CODEC.decode(data));
            var reply = new TreeReply(request.serial(), new Gson().toJson(tree));
            TreeReply.CODEC.encode(data, reply);
            assertEquals(tree, TreeReply.CODEC.decode(data).tree());
            assertEquals(0, data.readableBytes());
        } finally { data.release(); }
    }
}
