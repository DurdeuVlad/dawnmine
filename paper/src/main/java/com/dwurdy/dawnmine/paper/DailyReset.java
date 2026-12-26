package com.dwurdy.dawnmine.paper;

import com.dwurdy.dawnmine.run.ResetSchedule;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.Set;

/**
 * Starts the scheduled reset, with warnings to the players in the mine. Every scheduled time is used exactly
 * once: a server that was off at that time resets once when it is back.
 */
final class DailyReset {
    private final DawnminePlugin plugin;
    private final MineRun run;
    private final Settings settings;
    private String warnedFor = "";
    private final Set<Integer> warned = new HashSet<>();

    DailyReset(DawnminePlugin plugin, MineRun run, Settings settings) {
        this.plugin = plugin;
        this.run = run;
        this.settings = settings;
    }

    /** The next time the mine really resets, also when it does so only every few days. */
    ZonedDateTime next(ZonedDateTime now) {
        ZonedDateTime next = ResetSchedule.nextOccurrence(now, settings.number("resetHour"),
                settings.number("resetMinute"));
        while (!isResetDay(next)) {
            next = ResetSchedule.nextOccurrence(next, settings.number("resetHour"), settings.number("resetMinute"));
        }
        return next;
    }

    /** Days are counted from the last scheduled reset; a reset by hand does not move them. */
    private boolean isResetDay(ZonedDateTime at) {
        return run.lastDue().isEmpty() || ChronoUnit.DAYS.between(
                LocalDateTime.parse(run.lastDue()).toLocalDate(), at.toLocalDate()) >= settings.number("resetEveryDays");
    }

    String describe() {
        ZonedDateTime now = ZonedDateTime.now(settings.resetZone());
        ZonedDateTime next = next(now);
        Duration left = Duration.between(now, next);
        return next.toLocalDate() + " " + next.toLocalTime() + " (" + next.getZone() + "), in "
                + left.toHours() + " h " + left.toMinutesPart() + " min";
    }

    /** Called once a second. */
    void evaluate(ZonedDateTime now) {
        if (run.status() != MineRun.Status.READY && run.status() != MineRun.Status.UNINITIALIZED) {
            return;
        }
        int hour = settings.number("resetHour");
        int minute = settings.number("resetMinute");
        String schedule = ResetSchedule.signature(hour, minute, now.getZone());
        ZonedDateTime due = ResetSchedule.lastOccurrence(now, hour, minute);
        boolean moved = !run.schedule().isEmpty() && !run.schedule().equals(schedule);
        if (run.status() == MineRun.Status.UNINITIALIZED || run.lastDue().isEmpty() || moved) {
            // No mine to reset, or a time nobody was warned about: the past does not count, the next one does.
            if (moved || !ResetSchedule.key(due).equals(run.lastDue())) {
                run.noteDue(ResetSchedule.key(due), schedule);
            }
            if (moved) {
                plugin.tellStaff("The reset time changed; the next reset is " + describe() + ".");
            }
            return;
        }
        if (due.toLocalDateTime().isAfter(LocalDateTime.parse(run.lastDue())) && isResetDay(due)) {
            run.noteDue(ResetSchedule.key(due), schedule);
            plugin.reset("The daily reset of " + LocalDate.from(due) + " " + due.toLocalTime(), false);
            return;
        }
        warn(now, next(now));
    }

    private void warn(ZonedDateTime now, ZonedDateTime next) {
        String key = ResetSchedule.key(next);
        if (!key.equals(warnedFor)) {
            warnedFor = key;
            warned.clear();
        }
        var due = ResetSchedule.warningsDue(settings.list("resetWarningMinutes"), warned::contains, now, next);
        if (due.isEmpty()) {
            return;
        }
        warned.addAll(due);
        long minutes = Math.max(1, ResetSchedule.minutesRemaining(now, next));
        run.world().getPlayers().forEach(player -> player.sendPlainMessage("The Dawnmine resets in about " + minutes
                + " minute" + (minutes == 1 ? "" : "s") + " - use '/dawnmine leave' to bank what you are carrying."));
    }
}
