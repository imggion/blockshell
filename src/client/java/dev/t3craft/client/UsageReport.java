package dev.t3craft.client;

import com.google.gson.JsonObject;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import static dev.t3craft.client.Conversation.*;
import static dev.t3craft.client.T3Connection.*;

/** Aggregate T3 usage buckets for one local time window, preserving unpriced usage. */
final class UsageReport {
    record Window(int days,Instant until,ZoneId zone) {
        static Window now(int days) { return new Window(days,Instant.now().truncatedTo(ChronoUnit.MILLIS),ZoneId.systemDefault()); }
        boolean hourly() {return days==1;}
        int size() {return hourly()?24:days;}
        Instant start() {return until.minus(24,ChronoUnit.HOURS);}
        LocalDate firstDay() {
            return hourly()?start().atZone(zone).toLocalDate():until.atZone(zone).toLocalDate().minusDays(days-1);
        }
        JsonObject query() {
            var r=obj("sinceDay",firstDay().toString(),"untilDay",until.atZone(zone).toLocalDate().toString(),
                    "timeZone",zone.getId(),"resolution",hourly()?"hour":"day","awaitRefresh",true);
            if(hourly()) {
                r.addProperty("sinceTime",start().toString());
                r.addProperty("untilTime",until.toString());
            }
            return r;
        }
        int index(JsonObject b) {
            try {
                long n=hourly()?Math.floorDiv(Duration.between(start(),Instant.parse(str(b,"hourStart"))).toMillis(),3600000)
                        :ChronoUnit.DAYS.between(firstDay(),LocalDate.parse(str(b,"day")));
                return n<0 || n>=size()?-1:(int)n;
            } catch(DateTimeException e) {return -1;}
        }
        String label(int i) {
            if(hourly()) return start().plus(i,ChronoUnit.HOURS).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm",Locale.US));
            return firstDay().plusDays(i).format(DateTimeFormatter.ofPattern("MMM d",Locale.US));
        }
    }
    static double decimal(JsonObject o,String key) {
        try {
            double n=Double.parseDouble(str(o,key));
            return Double.isFinite(n)?n:0;
        } catch(NumberFormatException e) {return 0;}
    }
    static long count(JsonObject o,String key) {
        try {return Long.parseLong(str(o,key));} catch(NumberFormatException e){return 0;}
    }
    static class Totals {
        long input,read,write,output,unpriced,sessions;
        double cost,savings,fast,ultra,premium;
        final double[] prices=new double[4];
        private static final String[] KEYS={"input","cacheRead","cacheWrite","output"};
        long tokens() { return input+read+write+output; }
        double value(boolean money) { return money?cost:tokens(); }
        void add(JsonObject b) {
            var v=child(b,"totals");
            input+=count(v,"uncachedInputTokens");read+=count(v,"cachedInputTokens");
            write+=count(v,"cacheCreationTokens");output+=count(v,"outputTokens");
            // Reasoning tokens already contribute to output. Session counts come from sources.
            unpriced+=count(b,"unpricedRecords");cost+=decimal(b,"costUsd");savings+=decimal(b,"cacheSavingsUsd");
            fast+=decimal(b,"fastCostUsd");ultra+=decimal(b,"ultrafastCostUsd");premium+=decimal(b,"speedPremiumUsd");
            var pricesByType=child(b,"categoryCostUsd");
            for(int i=0;i<4;i++) prices[i]+=decimal(pricesByType,KEYS[i]);
        }
    }
    final Map<String,Totals> providers=new LinkedHashMap<>(),models=new LinkedHashMap<>();
    final Map<String,Totals[]> series=new LinkedHashMap<>();
    final Totals all=new Totals();
    final Totals[] periods;
    final Window window;
    final Set<String> available=new TreeSet<>();
    boolean partial,access,refreshing;
    int records;
    private static Totals[] empty(int length) {
        var a=new Totals[length];Arrays.setAll(a,i->new Totals());return a;
    }
    UsageReport(Window window,JsonObject summary,String filter) {
        this.window=window;periods=empty(window.size());
        for(var s:objects(summary,"sources")) {
            String id=str(child(s,"fingerprint"),"provider");
            if(!filter.isBlank() && !filter.equals(id)) continue;
            partial|=Set.of("failed","partial").contains(str(s,"status"));
            refreshing|=yes(s,"refreshing");
            long sessions=count(s,"distinctSessions");
            if(sessions<=0) continue;
            providers.computeIfAbsent(id,k->new Totals()).sessions+=sessions;
            all.sessions+=sessions;
        }
        for(var r:objects(summary,"accessRequests")) if(filter.isBlank() || filter.equals(str(r,"provider"))) access=true;
        for(var b:objects(summary,"buckets")) {
            String id=str(b,"provider");
            available.add(id);
            if(!filter.isBlank() && !filter.equals(id)) continue;
            int index=window.index(b);
            if(index<0) { partial=true; continue; }
            records++;
            all.add(b);
            providers.computeIfAbsent(id,k->new Totals()).add(b);
            models.computeIfAbsent(str(b,"model"),k->new Totals()).add(b);
            series.computeIfAbsent(id,k->empty(periods.length))[index].add(b);
            periods[index].add(b);
        }
    }
}
