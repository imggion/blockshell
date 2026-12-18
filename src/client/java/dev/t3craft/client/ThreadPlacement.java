package dev.t3craft.client;

import com.google.gson.JsonObject;
import java.time.*;
import java.util.*;
import static dev.t3craft.client.Conversation.*;
import static dev.t3craft.client.T3Connection.*;

/** Visibility is independent of the last run's status. All deadlines use server UTC instants. */
record ThreadPlacement(String override,long settledAt,long reopenedAt,long snoozedAt,long until,
                       long requestAt,long completedAt,String latestRun,String pinOrder,String activeOrder,
                       long activeOrderAt,boolean guest,boolean autoSettleDisabled) {
    enum Section {
        ACTIVE("Active"), SNOOZED("Snoozed"), SETTLED("Settled");
        final String label;
        Section(String label) { this.label=label; }
    }
    static final long INDEFINITE=Instant.parse("9999-12-31T23:59:59Z").toEpochMilli();

    static ThreadPlacement read(JsonObject t) {
        return new ThreadPlacement(str(t,"settledOverride"),time(t,"settledAt"),time(t,"unsettledAt"),
                time(t,"snoozedAt"),time(t,"snoozedUntil"),time(child(t,"pendingRuntimeRequest"),"createdAt"),
                time(t,"latestRunCompletedAt"),str(t,"latestRunId"),str(t,"pinOrderKey"),str(t,"activeOrderKey"),
                time(t,"activeOrderAt"),number(t,"pendingGuestMessageCount")>0,!str(t,"autoSettleDisabledAt").isBlank());
    }
    private static long time(JsonObject t,String key) { return instant(str(t,key)); }
    static long instant(String s) {
        if (s.isBlank()) return 0;
        try { return Instant.parse(s).toEpochMilli(); }
        catch (DateTimeException | ArithmeticException e) { return 0; }
    }
    boolean settled() { return "settled".equals(override); }
    boolean wakes(String reason,boolean childRequest) {
        return childRequest || guest || switch(reason) {
            case "Approval" -> true;
            case "Question" -> requestAt==0 || requestAt>snoozedAt;
            case "Run failed" -> snoozedAt==0 || completedAt>snoozedAt;
            default -> false;
        };
    }
    Section section(Workspace.Chat c,long now,boolean childRequest) {
        if (until>now && !wakes(c.reason(),childRequest)) return Section.SNOOZED;
        if (settled() && !"queued".equals(c.status())) return Section.SETTLED;
        return Section.ACTIVE;
    }
    String remaining(long now) {
        if (until>=INDEFINITE) return "Held";
        long ms=Math.max(1,until-now);
        if (ms>=86400000) return Math.ceilDiv(ms,86400000)+"d";
        if (ms>=3600000) return Math.ceilDiv(ms,3600000)+"h";
        if (ms>=60000) return Math.ceilDiv(ms,60000)+"m";
        return Math.ceilDiv(ms,1000)+"s";
    }

    // T3's default positions are descending millisecond stamps encoded as sortable letters.
    static String byTime(long time) {
        long value=141167095653375L-Math.clamp(time,0L,141167095653375L);
        char[] chars="0aaaaaaaaaan".toCharArray();
        for (int i=10;i>=1;i--) { chars[i]=(char)('a'+value%26); value/=26; }
        return new String(chars);
    }
    String orderKey(Workspace.Chat c) {
        if (c.pinned() && !pinOrder.isBlank()) return pinOrder;
        long wake=Math.max(reopenedAt,until>=INDEFINITE?0:until);
        if (!activeOrder.isBlank() && (activeOrderAt==0 || wake<=activeOrderAt)) return activeOrder;
        return byTime(Math.max(instant(c.updated()),wake));
    }
}
