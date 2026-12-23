package net.jhjack.gameplay.bingo.client;

import com.google.gson.Gson;
import java.util.Arrays;
import java.util.Random;
import net.jhjack.gameplay.GameplayConfig;
import net.jhjack.gameplay.bingo.BingoDistribution;

/** A screen-local draft. Switching modes never converts or rounds the other mode's values. */
final class BingoSettingsDraft {
    private static final Gson GSON = new Gson();

    boolean probabilityMode;
    int[] itemDistribution;
    int[] slotWeights;
    int allOfMinKinds;
    int allOfMaxKinds;
    int revision;
    int advancementLimit = 25;

    static BingoSettingsDraft defaults(int revision) {
        GameplayConfig.Bingo defaults = new GameplayConfig.Bingo();
        BingoSettingsDraft draft = new BingoSettingsDraft();
        draft.revision = revision;
        draft.probabilityMode = defaults.probabilityMode;
        draft.itemDistribution = defaults.itemDistribution;
        draft.slotWeights = defaults.slotWeights;
        draft.allOfMinKinds = defaults.allOfMinKinds;
        draft.allOfMaxKinds = defaults.allOfMaxKinds;
        return draft;
    }

    static BingoSettingsDraft parse(String json) {
        BingoSettingsDraft draft = GSON.fromJson(json, BingoSettingsDraft.class);
        if (draft == null || !draft.problem().isEmpty()) throw new IllegalArgumentException("Invalid server settings");
        return draft;
    }

    String json() { return GSON.toJson(this); }

    int[] selected() { return probabilityMode ? slotWeights : itemDistribution; }

    int progressTotal() {
        // Empty edit boxes use -1 while the user is typing.
        int[] values = selected();
        return Math.max(0, values[3]) + Math.max(0, values[4]) + Math.max(0, values[5]);
    }

    String problem() {
        if (!BingoDistribution.valid(itemDistribution, 25)) return "固定格数总和须为 25 格";
        if (!BingoDistribution.valid(slotWeights, 100)) return "七类任务的概率总和须为 100%";
        if (allOfMinKinds < 1 || allOfMaxKinds > 16 || allOfMinKinds > allOfMaxKinds)
            return "A 档集齐范围须在 1–16 种内，最少不能大于最多";
        return "";
    }

    /** An illustrative board only. No calls into the live card generator or its RNG. */
    int[] preview(long seed) {
        if (!BingoDistribution.valid(selected(), probabilityMode ? 100 : 25)) return new int[0];
        int[] counts = BingoDistribution.limitAdvancements(
                probabilityMode ? BingoDistribution.sample(seed, slotWeights) : itemDistribution, advancementLimit);
        int[] board = new int[25];
        int offset = 0;
        for (int i = 0; i < counts.length; i++) {
            Arrays.fill(board, offset, offset + counts[i], i);
            offset += counts[i];
        }
        Random random = new Random(~seed);
        for (int end = board.length - 1; end > 0; end--) {
            int j = random.nextInt(end + 1);
            int tmp = board[j];
            board[j] = board[end];
            board[end] = tmp;
        }
        return board;
    }
}
