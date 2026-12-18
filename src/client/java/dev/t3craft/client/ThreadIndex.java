package dev.t3craft.client;

import java.util.*;
import static dev.t3craft.client.ThreadPlacement.Section.*;
import dev.t3craft.client.ThreadPlacement.Section;
import dev.t3craft.client.Workspace.Chat;

/** Rebuilt on shell changes and wake deadlines, never once per rendered frame. */
final class ThreadIndex {
    final EnumMap<Section,List<Chat>> lists=new EnumMap<>(Section.class);
    final Map<String,Section> sections=new HashMap<>();
    final Map<String,List<Chat>> children=new HashMap<>();
    final Set<String> childRequests=new HashSet<>();
    List<Chat> inbox=List.of();
    long nextWake=Long.MAX_VALUE,revision;
    ThreadIndex() { for (var section:Section.values()) lists.put(section,new ArrayList<>()); }

    void update(List<Chat> all,Map<String,Chat> threads,Set<String> projects,long now) {
        revision++;nextWake=Long.MAX_VALUE;
        lists.values().forEach(List::clear);
        children.clear();childRequests.clear();sections.clear();
        for (Chat c:all) {
            if (!c.agent()) continue;
            children.computeIfAbsent(c.parent(),key->new ArrayList<>()).add(c);
            if (!c.reason().equals("Question") && !c.reason().equals("Approval")) continue;
            Chat parent=threads.get(c.parent());
            while (parent!=null && childRequests.add(parent.id()) && parent.agent()) parent=threads.get(parent.parent());
        }
        var attention=new ArrayList<Chat>();
        for (Chat c:all) {
            // A child can bring its parent back into view without re-alerting an old parent request.
            var own=c.placement().section(c,now,false);
            var section=own==SNOOZED && childRequests.contains(c.id())
                    ? c.placement().section(c,now,true) : own;
            sections.put(c.id(),section);
            if (own==SNOOZED) nextWake=Math.min(nextWake,c.placement().until());
            if (!projects.contains(c.project())) continue;
            if (!c.agent()) lists.get(section).add(c);
            if (own!=SNOOZED && !c.attention().isEmpty()) attention.add(c);
        }
        lists.get(SNOOZED).sort(Comparator.comparingLong(c->c.placement().until()));
        lists.get(SETTLED).sort(Comparator.<Chat>comparingLong(c->c.placement().settledAt()).reversed());
        inbox=List.copyOf(attention);
    }
    Section section(Chat c) { return sections.getOrDefault(c.id(),ACTIVE); }
    List<Chat> rows(Section section) { return lists.get(section); }
    boolean asleep(Chat c) { return section(c)==SNOOZED; }
    boolean attention(Chat c) { return !asleep(c) && (!c.attention().isEmpty() || childRequests.contains(c.id())); }
}
