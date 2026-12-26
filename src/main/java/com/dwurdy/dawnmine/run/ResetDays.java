package com.dwurdy.dawnmine.run;

import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** The weekdays the mine resets on. All of them = every day, none = only when an operator starts it. */
public record ResetDays(Set<DayOfWeek> days) {
    public static final ResetDays EVERY = new ResetDays(EnumSet.allOf(DayOfWeek.class));
    public static final ResetDays NEVER = new ResetDays(EnumSet.noneOf(DayOfWeek.class));

    /** Reads "every", "never" or a comma-separated list of weekdays ("saturday" or "sat"). */
    public static Optional<ResetDays> parse(String text) {
        String value = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        if (value.equals("every") || value.equals("daily")) return Optional.of(EVERY);
        if (value.equals("never") || value.equals("off")) return Optional.of(NEVER);
        EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (String part : value.split(",", -1)) {
            String name = part.trim();
            DayOfWeek found = null;
            for (DayOfWeek day : DayOfWeek.values()) {
                String full = day.name().toLowerCase(Locale.ROOT);
                if (name.equals(full) || name.equals(full.substring(0, 3))) found = day;
            }
            if (found == null) return Optional.empty();
            days.add(found);
        }
        return Optional.of(new ResetDays(days));
    }

    public boolean isNever() { return days.isEmpty(); }

    public boolean includes(DayOfWeek day) { return days.contains(day); }

    /** "every day", "every Monday and Thursday", or "when an operator resets it", for texts players read. */
    public String rhythm() {
        if (equals(EVERY)) return "every day";
        if (isNever()) return "when an operator resets it";
        String names = days.stream().sorted().map(day -> day.getDisplayName(TextStyle.FULL, Locale.ENGLISH))
                .collect(Collectors.joining(", "));
        int last = names.lastIndexOf(", ");
        return "every " + (last < 0 ? names : names.substring(0, last) + " and " + names.substring(last + 2));
    }

    /** The text {@link #parse} reads back. */
    @Override
    public String toString() {
        return equals(EVERY) ? "every" : isNever() ? "never" : days.stream().sorted()
                .map(day -> day.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(","));
    }
}
