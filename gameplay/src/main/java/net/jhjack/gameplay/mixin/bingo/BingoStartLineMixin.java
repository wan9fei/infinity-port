package net.jhjack.gameplay.mixin.bingo;

import java.util.List;
import java.util.Map;
import me.jfenn.bingo.common.text.MessageService;
import me.jfenn.bingo.impl.TextImpl;
import me.jfenn.bingo.platform.text.IText;
import net.jhjack.gameplay.bingo.BingoStartLine;
import net.jhjack.gameplay.relay.RelayBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MessageService.class, remap = false)
abstract class BingoStartLineMixin {
    @Inject(method = "getLines", at = @At("RETURN"), cancellable = true, require = 0)
    private void gameplay$compactStart(String key, Map<String, List<IText>> values,
                                       CallbackInfoReturnable<List<IText>> cir) {
        if (!"game_start".equals(key) || !RelayBridge.isAvailable() || !RelayBridge.isBingo()) return;
        var title = values.get("%game_start%");
        var rules = values.get("%game_options%");
        if (title == null || rules == null) return;
        var line = BingoStartLine.compact(cir.getReturnValue().stream().map(IText::getValue).toList(),
                title.stream().map(IText::getValue).toList(), rules.stream().map(IText::getValue).toList());
        if (line != null) cir.setReturnValue(List.of(new TextImpl(line.copy())));
    }
}
