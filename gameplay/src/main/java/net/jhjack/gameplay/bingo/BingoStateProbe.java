package net.jhjack.gameplay.bingo;

import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 只读 YA Bingo 的精确状态（{@code GameState}），用于「卡池守卫」判断现在是不是 {@code pregame}。
 *
 * <p>本类不 import 任何 Bingo/Kotlin 类型，全部反射；Bingo 未安装、版本不符或字段改名时返回
 * {@code null}，调用方跳过本次检查即可。0.3.0 起本模组<b>不再</b>做 Bingo 队伍同步、胜负判定或
 * 残留状态修复——这些都已由 relay-survival 1.42+ 内置的 Bingo 模式接管。
 */
public final class BingoStateProbe {

    private static final String API_CLASS = "me.jfenn.bingo.api.BingoApi";
    private static final String API_INTERFACE = "me.jfenn.bingo.api.IBingoApi";
    private static final String GAME_INTERFACE = "me.jfenn.bingo.api.data.IBingoGame";

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");
    private static boolean warned;

    private BingoStateProbe() {}

    /**
     * 当前 Bingo 精确状态名（小写）：{@code pregame/starting/preloading/loading/countdown/playing/postgame/...}。
     *
     * @return 读取失败返回 {@code null}
     */
    public static String state() {
        try {
            Object game = game();
            if (game == null) {
                return null;
            }
            Class<?> gameIface = Class.forName(GAME_INTERFACE);
            Object state = gameIface.getMethod("getState").invoke(game);
            return state == null ? null : normalize(state.toString());
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                LOG.warn("[gameplay] 反射读取 Bingo 精确状态失败（卡池守卫暂停，不影响接力换维）: {}",
                        t.toString());
            }
            return null;
        }
    }

    /** 当前 Bingo 游戏对象；读取失败返回 {@code null}。 */
    private static Object game() throws Exception {
        Class<?> apiClass = Class.forName(API_CLASS);
        Object api = instanceOf(apiClass);
        if (api == null) {
            return null;
        }
        Class<?> apiIface = Class.forName(API_INTERFACE);
        return apiIface.getMethod("getGame").invoke(api);
    }

    private static Object instanceOf(Class<?> apiClass) throws Exception {
        try {
            return apiClass.getMethod("getINSTANCE").invoke(null);
        } catch (NoSuchMethodException ignored) {
            // Kotlin object 也可能只有静态字段 INSTANCE。
        }
        try {
            return apiClass.getField("INSTANCE").get(null);
        } catch (NoSuchFieldException ignored) {
            return null;
        }
    }

    private static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.strip().toLowerCase(Locale.ROOT);
    }

    /** 测试/重连用：复位「只警告一次」的标记。 */
    static void resetWarning() {
        warned = false;
    }
}
