package net.jhjack.gameplay.bingo;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BingoSettingsNetworkTest {
    @Test void settingsAndNegativeRevisionRoundTrip() {
        var update = new BingoSettingsNetwork.Apply("{\"revision\":-2147483648}");
        var failure = new BingoSettingsNetwork.State(true, "", "准备阶段才可修改");
        var opening = new BingoSettingsNetwork.State(false, update.json(), "");
        ByteBuf buffer = Unpooled.buffer();
        try {
            BingoSettingsNetwork.Apply.CODEC.encode(buffer, update);
            BingoSettingsNetwork.State.CODEC.encode(buffer, failure);
            BingoSettingsNetwork.State.CODEC.encode(buffer, opening);
            assertEquals(update, BingoSettingsNetwork.Apply.CODEC.decode(buffer));
            assertEquals(failure, BingoSettingsNetwork.State.CODEC.decode(buffer));
            assertEquals(opening, BingoSettingsNetwork.State.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
            assertThrows(RuntimeException.class, () -> BingoSettingsNetwork.Apply.CODEC.encode(
                    buffer, new BingoSettingsNetwork.Apply("a".repeat(1025))));
        } finally {
            buffer.release();
        }
    }
}
