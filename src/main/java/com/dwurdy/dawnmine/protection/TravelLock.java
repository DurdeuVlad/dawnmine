package com.dwurdy.dawnmine.protection;

import com.dwurdy.dawnmine.config.DawnmineConfig;
import com.dwurdy.dawnmine.run.MineManager;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.Util;
import net.minecraft.server.level.ServerPlayer;

/**
 * Players who hit each other cannot leave the fight with a travel command for a few seconds. The
 * lodestones in the hub and at the checkpoints always work.
 */
public final class TravelLock {
    private static final Map<UUID, Long> LAST_HIT_MILLIS = new ConcurrentHashMap<>();

    private TravelLock() { }

    static void hit(ServerPlayer attacker, ServerPlayer target) {
        long now = Util.getMillis();
        LAST_HIT_MILLIS.put(attacker.getUUID(), now);
        LAST_HIT_MILLIS.put(target.getUUID(), now);
    }

    static void release(ServerPlayer player) {
        LAST_HIT_MILLIS.remove(player.getUUID());
    }

    /** Seconds until travel commands work again, 0 when they do now. */
    static long secondsLeft(long hitMillis, long nowMillis, int lockSeconds) {
        long left = hitMillis + lockSeconds * 1000L - nowMillis;
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    /** Why this player cannot travel by command right now, or an empty text. */
    public static String reason(ServerPlayer player) {
        Long hit = LAST_HIT_MILLIS.get(player.getUUID());
        if (hit == null || !player.level().dimension().equals(MineManager.MINE_DIMENSION)
                || MineManager.get(player.getServer()).data().isInSafeZone(player.serverLevel(), player.blockPosition())) {
            return "";
        }
        long left = secondsLeft(hit, Util.getMillis(), DawnmineConfig.pvpTravelLockSeconds());
        return left == 0 ? "" : "You are in a fight with another player: travel by command works again in " + left
                + " second" + (left == 1 ? "" : "s") + ". The lodestones in the hub and at the checkpoints always work.";
    }
}
