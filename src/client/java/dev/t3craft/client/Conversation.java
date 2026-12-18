package dev.t3craft.client;

import com.google.gson.*;
import java.util.*;
import static dev.t3craft.client.T3Connection.*;

/** One bounded projection, updated in place by ID. Older pages never replace newer events. */
class Conversation {
    record Message(String id, String role, String text, boolean streaming) {}
    final Map<String,Message> messages=new LinkedHashMap<>();
    final Map<String,JsonArray> attachments=new LinkedHashMap<>();
    final Map<String,JsonObject> requests=new LinkedHashMap<>(), prompts=new HashMap<>();
    final SequencedMap<String,JsonObject> items=new LinkedHashMap<>(), agents=new LinkedHashMap<>(),
            plans=new LinkedHashMap<>(), checks=new LinkedHashMap<>(), runs=new LinkedHashMap<>(),
            providers=new LinkedHashMap<>(), handoffs=new LinkedHashMap<>();
    String cursor="";
    long revision, changes;
    boolean loadingHistory;

    static boolean yes(JsonObject o,String key) { return "true".equals(str(o,key)); }
    static int number(JsonObject o,String key) {
        try { return Integer.parseInt(str(o,key)); } catch (NumberFormatException e) { return 0; }
    }
    static String first(JsonObject o,String... keys) {
        for (String k:keys) if (!str(o,k).isBlank()) return str(o,k);
        return "";
    }
    static boolean active(String s) {
        return switch(s) {
            case "pending","running","starting","preparing","queued","waiting" -> true;
            default -> false;
        };
    }
    static List<JsonObject> objects(JsonObject o,String key) {
        return rows(o,key).asList().stream().filter(JsonElement::isJsonObject).map(JsonElement::getAsJsonObject).toList();
    }

    void resetContent() {
        for (var map:List.of(messages,attachments,requests,prompts,items,agents,plans,checks,runs,providers,handoffs))
            map.clear();
        cursor="";
        loadingHistory=false;
        revision++; changes++;
    }
    private void message(JsonObject m) {
        String role=str(m,"role"), id=str(m,"id"), text=str(m,"text");
        if (id.isBlank() || (!role.equals("user") && !role.equals("assistant"))) return;
        var files=rows(m,"attachments");
        if (!files.isEmpty()) {
            attachments.put(id,files);
            for (var file:objects(m,"attachments")) if(ChatImage.attachment(file)==null) text+="\n\n[File] "+str(file,"name").replaceAll("[^\\p{L}\\p{N} ._-]"," ");
        }
        messages.put(id,new Message(id,role,text,yes(m,"streaming")));
        revision++;
    }
    private void item(JsonObject i) {
        String type=str(i,"type"), id=str(i,"id");
        if (id.isBlank()) return;
        switch(type) {
            case "approval_request","user_input_request" -> prompts.put(str(i,"requestId"),i);
            case "subagent" -> {
                String aid=first(i,"subagentId","id");
                if (!agents.containsKey(aid) || agents.get(aid).has("subagentId")) agents.put(aid,i);
            }
            case "todo_list","proposed_plan" -> plans.put(first(i,"planId","id"),i);
            case "user_message","assistant_message" -> {
                String mid=first(i,"messageId","id");
                if (!messages.containsKey(mid)) message(obj("id",mid,"role",type.equals("user_message")?"user":"assistant",
                        "text",str(i,"text"),"attachments",rows(i,"attachments")));
                return;
            }
            case "message","reasoning","reasoning_summary","thinking" -> { return; }
        }
        if (!type.contains("reasoning")) items.put(id,i);
    }
    String lastTool() { return items.isEmpty()?"":first(items.lastEntry().getValue(),"title","type"); }
    void event(String type,JsonObject p) {
        String id=str(p,"id");
        switch(type) {
            case "message.updated" -> message(p);
            case "turn-item.updated" -> item(p);
            case "runtime-request.updated" -> {
                if ("pending".equals(str(p,"status"))) requests.put(id,p);
                else requests.remove(id);
            }
            case "subagent.updated" -> agents.put(id,p);
            case "run.created","run.updated" -> runs.put(id,p);
            case "checkpoint.captured" -> checks.put(id,p);
            case "provider-thread.updated" -> providers.put(id,p);
            case "context-handoff.updated" -> handoffs.put(id,p);
            case "plan.updated" -> {
                if (!yes(p,"detailInTurnItem") || !plans.containsKey(id)) plans.put(id,p);
            }
            default -> { return; }
        }
        changes++;
    }
    void snapshot(JsonObject p) {
        for (var m:objects(p,"messages")) message(m);
        for (var r:objects(p,"runtimeRequests")) event("runtime-request.updated",r);
        for (var entry:objects(p,"visibleTurnItems")) item(child(entry,"item"));
        for (var i:objects(p,"turnItems")) item(i);
        for (var a:objects(p,"subagents")) event("subagent.updated",a);
        for (var a:objects(p,"runs")) event("run.created",a);
        for (var a:objects(p,"checkpoints")) event("checkpoint.captured",a);
        for (var a:objects(p,"plans")) event("plan.updated",a);
        for (var a:objects(p,"providerThreads")) event("provider-thread.updated",a);
        for (var a:objects(p,"contextHandoffs")) event("context-handoff.updated",a);
    }
    private static <T> void prepend(Map<String,T> current,Map<String,T> page) {
        page.putAll(current);
        current.clear();
        current.putAll(page);
    }
    void older(JsonObject page) {
        Conversation previous=new Conversation();
        previous.snapshot(page);
        for (var row:objects(page,"items")) {
            var i=child(row,"item");
            previous.item(i);
            if ("message".equals(str(i,"type"))) previous.message(i);
        }
        prepend(messages,previous.messages);
        prepend(attachments,previous.attachments);
        prepend(items,previous.items);
        prepend(agents,previous.agents);
        prepend(plans,previous.plans);
        cursor=yes(page,"hasMoreHistory")?str(page,"nextCursor"):"";
        changes++; revision++;
    }
}
