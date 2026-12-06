package net.jhjack.gameplay.bingo;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import me.jfenn.bingo.common.card.BingoCard;
import me.jfenn.bingo.common.card.objective.BingoObjective;
import me.jfenn.bingo.common.card.objective.BingoObjectiveCapture;
import me.jfenn.bingo.common.card.objective.ObjectiveService;
import me.jfenn.bingo.common.team.BingoTeam;
import me.jfenn.bingo.common.team.BingoTeamKey;
import me.jfenn.bingo.platform.IPlayerHandle;
import me.jfenn.bingo.platform.player.PlayerProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evaluates {@link BingoObjective.SomeOfEntry} progress using team-shared historical ownership
 * (#5) rather than requiring one player to hold all sub-items simultaneously in their inventory.
 *
 * <p>When {@code isInventoryMode()} is disabled, each child objective's {@code hasTeamAchieved}
 * flag (which YA Bingo and {@link BingoProgressPreserver} already maintain across inventory changes
 * and relay handovers) determines how many distinct sub-objectives the team has obtained.
 */
public final class CompositeProgressEvaluator {

    private static final Logger LOG = LoggerFactory.getLogger("gameplay");

    private static final Method TEAM_KEY_METHOD = resolveMethod(BingoTeam.class, "getKey-zo6Dpdc");
    private static final Method BOX_TEAM_KEY_METHOD =
            resolveMethod(BingoTeamKey.class, "box-impl", String.class);
    private static final Method UNBOX_TEAM_KEY_METHOD =
            resolveMethod(BingoTeamKey.class, "unbox-impl");
    private static final Method CAPTURE_TEAM_METHOD =
            resolveMethod(BingoObjectiveCapture.class, "getTeam-zo6Dpdc");
    private static final Method OBJECTIVE_HAS_SEEN_METHOD =
            resolveMethod(BingoObjective.class, "hasSeen-DNZx0G4", String.class);
    private static final Method UPDATE_TEAMS_SEEN_METHOD = resolveUpdateTeamsSeenMethod();
    private static final Constructor<BingoObjectiveCapture> CAPTURE_CTOR = resolveCaptureCtor();

    private static boolean warnedReflection;

    private CompositeProgressEvaluator() {}

    /**
     * Evaluates every {@link BingoObjective.SomeOfEntry} on {@code card} using team historical
     * captures.
     *
     * @return {@code true} if handled cleanly; {@code false} to fall back to vanilla logic.
     */
    public static boolean tickTeamHistorical(BingoCard card, ObjectiveService objectiveService) {
        if (card == null || objectiveService == null
                || TEAM_KEY_METHOD == null || BOX_TEAM_KEY_METHOD == null
                || OBJECTIVE_HAS_SEEN_METHOD == null || CAPTURE_CTOR == null) {
            return false;
        }
        try {
            Map<BingoTeam, List<IPlayerHandle>> playersByTeam = objectiveService.getPlayersByTeam(card);
            for (BingoObjective objective : card.getObjectives().values()) {
                if (!(objective instanceof BingoObjective.SomeOfEntry entry)) {
                    continue;
                }
                List<BingoObjective> children = new ArrayList<>();
                for (String childId : entry.getSomeOfObjectives()) {
                    BingoObjective child = card.getObjectives().get(childId);
                    if (child != null) {
                        children.add(child);
                    }
                }
                updateTeamsSeenReflective(objectiveService, card, entry, children);

                Map<UUID, BingoObjectiveCapture> newHolding = new LinkedHashMap<>();
                Map<BingoTeamKey, Float> teamsProgress = new LinkedHashMap<>();
                for (Map.Entry<BingoTeam, List<IPlayerHandle>> teamEntry : playersByTeam.entrySet()) {
                    BingoTeam team = teamEntry.getKey();
                    List<IPlayerHandle> teamPlayers = teamEntry.getValue();
                    String teamKey = teamKeyOf(team);
                    if (teamKey == null) {
                        continue;
                    }
                    Object rawBoxedKey = BOX_TEAM_KEY_METHOD.invoke(null, teamKey);
                    if (!(rawBoxedKey instanceof BingoTeamKey boxedKey)) {
                        continue;
                    }
                    List<Instant> achievedInstants = new ArrayList<>();
                    for (BingoObjective child : children) {
                        if (child.hasTeamAchieved(teamKey)) {
                            Instant at = child.getTeamsAchieved().get(boxedKey);
                            achievedInstants.add(at != null ? at : Instant.EPOCH);
                        }
                    }
                    CompositeProgressPolicy.Evaluation eval = CompositeProgressPolicy.evaluateTeamProgress(
                            entry.getValueMin(), entry.getValueMax(), children.size(), achievedInstants);
                    teamsProgress.put(boxedKey, eval.progress());
                    if (eval.satisfied()) {
                        addTeamCaptures(entry, children, teamKey, teamPlayers,
                                eval.completionInstant(), newHolding);
                    }
                }

                Map<UUID, BingoObjectiveCapture> mergedPlayers = objectiveService.getPlayers(
                        card,
                        newHolding,
                        entry.getPlayers(),
                        !card.getOptions().isInventoryMode());
                Set<BingoTeamKey> teams = objectiveService.getTeams(mergedPlayers);
                objectiveService.update(entry, newHolding, mergedPlayers, teamsProgress, teams);
            }
            return true;
        } catch (Throwable t) {
            if (!warnedReflection) {
                warnedReflection = true;
                LOG.warn("[gameplay] 复合目标历史累计判定异常，回退默认逻辑: {}", t.toString());
            }
            return false;
        }
    }

    private static void addTeamCaptures(
            BingoObjective.SomeOfEntry entry,
            List<BingoObjective> children,
            String teamKey,
            List<IPlayerHandle> teamPlayers,
            Instant completionInstant,
            Map<UUID, BingoObjectiveCapture> out) {
        boolean credited = false;
        for (Map.Entry<UUID, BingoObjectiveCapture> existing : entry.getPlayers().entrySet()) {
            if (teamKey.equals(captureTeamKey(existing.getValue()))) {
                out.put(existing.getKey(), existing.getValue());
                credited = true;
            }
        }
        if (teamPlayers != null && !teamPlayers.isEmpty()) {
            Instant instant = completionInstant != null ? completionInstant : Instant.now();
            for (IPlayerHandle player : teamPlayers) {
                if (player == null) {
                    continue;
                }
                BingoObjectiveCapture cap = newCapture(teamKey, player.getProfile(), instant);
                if (cap != null) {
                    out.putIfAbsent(player.getUuid(), cap);
                    credited = true;
                }
            }
        }
        if (credited) {
            return;
        }
        for (BingoObjective child : children) {
            for (Map.Entry<UUID, BingoObjectiveCapture> capEntry : child.getPlayers().entrySet()) {
                if (teamKey.equals(captureTeamKey(capEntry.getValue()))) {
                    BingoObjectiveCapture src = capEntry.getValue();
                    BingoObjectiveCapture cap = newCapture(
                            teamKey,
                            src.getPlayer(),
                            completionInstant != null ? completionInstant : src.getInstant());
                    if (cap != null) {
                        out.put(capEntry.getKey(), cap);
                        return;
                    }
                }
            }
        }
    }

    private static BingoObjectiveCapture newCapture(
            String teamKey, PlayerProfile profile, Instant instant) {
        if (CAPTURE_CTOR == null) {
            return null;
        }
        try {
            return CAPTURE_CTOR.newInstance(teamKey, profile, instant);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void updateTeamsSeenReflective(
            ObjectiveService objectiveService,
            BingoCard card,
            BingoObjective.SomeOfEntry entry,
            List<BingoObjective> children) {
        if (UPDATE_TEAMS_SEEN_METHOD == null) {
            return;
        }
        try {
            Class<?> fnCls = UPDATE_TEAMS_SEEN_METHOD.getParameterTypes()[2];
            Object fn = Proxy.newProxyInstance(fnCls.getClassLoader(), new Class<?>[] {fnCls},
                    (proxy, m, args) -> {
                        if (args == null || args.length == 0) {
                            return Boolean.FALSE;
                        }
                        Object arg = args[0];
                        if (arg instanceof BingoTeamKey key) {
                            return anyChildSeen(children, key);
                        }
                        if (arg instanceof String s) {
                            return anyChildHasSeenString(children, s);
                        }
                        return Boolean.FALSE;
                    });
            UPDATE_TEAMS_SEEN_METHOD.invoke(objectiveService, card, entry, fn);
        } catch (Throwable ignored) {
            // Leave teamsSeen unchanged on reflection failure
        }
    }

    private static boolean anyChildSeen(List<BingoObjective> children, BingoTeamKey key) {
        if (key == null) {
            return false;
        }
        String teamKey = key.getId();
        String raw = null;
        if (UNBOX_TEAM_KEY_METHOD != null) {
            try {
                Object res = UNBOX_TEAM_KEY_METHOD.invoke(key);
                if (res instanceof String s) {
                    raw = s;
                }
            } catch (Throwable ignored) {
                // Fall back to getId()
            }
        }
        String effective = raw != null ? raw : teamKey;
        return anyChildHasSeenString(children, effective);
    }

    private static boolean anyChildHasSeenString(List<BingoObjective> children, String teamKey) {
        if (teamKey == null) {
            return false;
        }
        for (BingoObjective child : children) {
            try {
                Object res = OBJECTIVE_HAS_SEEN_METHOD.invoke(child, teamKey);
                if (Boolean.TRUE.equals(res)) {
                    return true;
                }
            } catch (Throwable ignored) {
                // Skip unreadable child seen flag
            }
        }
        return false;
    }

    private static Method resolveUpdateTeamsSeenMethod() {
        for (Method m : ObjectiveService.class.getMethods()) {
            if ("updateTeamsSeen".equals(m.getName()) && m.getParameterCount() == 3) {
                return m;
            }
        }
        LOG.warn("[gameplay] 无法解析 ObjectiveService#updateTeamsSeen");
        return null;
    }

    private static Constructor<BingoObjectiveCapture> resolveCaptureCtor() {
        try {
            Constructor<BingoObjectiveCapture> ctor = BingoObjectiveCapture.class.getDeclaredConstructor(
                    String.class, PlayerProfile.class, Instant.class);
            ctor.setAccessible(true);
            return ctor;
        } catch (Throwable t) {
            LOG.warn("[gameplay] 无法解析 BingoObjectiveCapture 构造器: {}", t.toString());
            return null;
        }
    }

    private static String teamKeyOf(BingoTeam team) throws ReflectiveOperationException {
        Object res = TEAM_KEY_METHOD.invoke(team);
        return res instanceof String s ? s : null;
    }

    private static String captureTeamKey(BingoObjectiveCapture capture) {
        if (capture == null || CAPTURE_TEAM_METHOD == null) {
            return null;
        }
        try {
            Object res = CAPTURE_TEAM_METHOD.invoke(capture);
            return res instanceof String s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Method resolveMethod(Class<?> owner, String name, Class<?>... params) {
        try {
            return owner.getMethod(name, params);
        } catch (Throwable t) {
            LOG.warn("[gameplay] 无法解析 Bingo 方法 {}#{}: {}",
                    owner.getSimpleName(), name, t.toString());
            return null;
        }
    }
}
