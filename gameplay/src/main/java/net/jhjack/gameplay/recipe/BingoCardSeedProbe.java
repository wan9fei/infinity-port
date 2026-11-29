package net.jhjack.gameplay.recipe;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 只读 Bingo 当前活动卡的「id + seed」（动态配方换卡检测用，比 {@code BingoCardProbe.readActiveCard()}
 * 轻得多：只读 2 个字段，不遍历 25 格）。
 *
 * <p>链路（与 {@code BingoCardProbe} 相同的官方 API，全部反射、不 import 任何 Bingo/Kotlin 类型）：
 *
 * <pre>
 * BingoApi.getINSTANCE() → IBingoApi.getCards() → ICardService.getActiveCard()
 *   → ICard.getId() / ICard.getSeed()
 * </pre>
 *
 * <p>Bingo 未安装、版本不符、还没生成卡面或反射失败 → 返回 {@code null}（只 WARN 一次），
 * 调用方退回兜底种子。本类只读，绝不修改 Bingo 状态。
 */
public final class BingoCardSeedProbe {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private static final String API_CLASS = "me.jfenn.bingo.api.BingoApi";
    private static final String API_INTERFACE = "me.jfenn.bingo.api.IBingoApi";
    private static final String CARD_SERVICE = "me.jfenn.bingo.api.card.ICardService";
    private static final String CARD = "me.jfenn.bingo.api.card.ICard";

    /** 一张活动卡的标识：card id + card seed。 */
    public record CardSeed(String cardId, long seed) {}

    private static boolean warned;

    private BingoCardSeedProbe() {}

    /**
     * 读当前活动卡（可能为 {@code null}：没装 Bingo / 还没生成卡 / 反射失败）。
     *
     * <p>每次调用都重新反射取卡对象（成本很低），这样换卡后立刻能读到新值。
     */
    public static CardSeed poll() {
        try {
            Object api = Class.forName(API_CLASS).getMethod("getINSTANCE").invoke(null);
            if (api == null) {
                return null;
            }
            Object cardService = Class.forName(API_INTERFACE).getMethod("getCards").invoke(api);
            if (cardService == null) {
                return null;
            }
            Object card = Class.forName(CARD_SERVICE).getMethod("getActiveCard").invoke(cardService);
            if (card == null) {
                return null;
            }
            Class<?> cardInterface = Class.forName(CARD);
            Object id = cardInterface.getMethod("getId").invoke(card);
            Object seed = cardInterface.getMethod("getSeed").invoke(card);
            long seedValue = seed instanceof Number number ? number.longValue() : 0L;
            return new CardSeed(String.valueOf(id), seedValue);
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOG.warn("[gameplay] 反射读取 Bingo 卡种子失败（动态配方改用兜底种子）: {}", t.toString());
            }
            return null;
        }
    }

    /** 测试/重连用：复位「只警告一次」的标记。 */
    static void resetWarning() {
        warned = false;
    }
}
