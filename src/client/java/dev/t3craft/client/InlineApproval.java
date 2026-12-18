package dev.t3craft.client;

import com.google.gson.JsonObject;
import static dev.t3craft.client.T3Connection.*;
import static dev.t3craft.client.Conversation.*;

/** Only one-time decisions. Never translate a session grant into a one-time grant. */
record InlineApproval(String thread,long epoch,String id,JsonObject request,JsonObject prompt,
                      String details,boolean approve,boolean decline) {
    static InlineApproval current(Workspace ws) {
        if(!ws.ready() || ws.uploads!=0) return null;
        for(var e:ws.requests.entrySet()) {
            String id=e.getKey();
            var req=e.getValue();
            var p=ws.prompts.get(id);
            if(!ws.canRespond(id) || !"live".equals(str(child(req,"responseCapability"),"type"))
                    || !"approval_request".equals(str(p,"type")) || p.has("pushHooks") || p.has("fullAccessOverride")) continue;
            String message=first(p,"prompt","title");
            if(message.isBlank()) continue;
            boolean approve=!p.has("options"),decline=approve;
            var parts=new java.util.LinkedHashSet<String>();
            for(String field:new String[]{"appName","requestKind","title","prompt","reason"}) {
                String value=str(p,field);
                if(!value.isBlank()) parts.add(value);
            }
            StringBuilder details=new StringBuilder(String.join("\n",parts));
            for(var option:objects(p,"options")) {
                String decision=str(option,"decision");
                if(!"accept".equals(decision) && !"decline".equals(decision)) continue;
                if("accept".equals(decision)) approve=true;else decline=true;
                String warning=str(option,"warning");
                if(!warning.isBlank()) details.append('\n').append(first(option,"label","decision")).append(" - ").append(warning);
            }
            if(approve || decline) return new InlineApproval(ws.thread,ws.epoch,id,req,p,details.toString(),approve,decline);
        }
        return null;
    }
    boolean valid(Workspace ws) {
        return ws.epoch==epoch && thread.equals(ws.thread) && ws.requests.get(id)==request
                && ws.prompts.get(id)==prompt && ws.canRespond(id) && ws.uploads==0;
    }
    void reply(Workspace ws,boolean accept) {
        if(valid(ws) && (accept?approve:decline)) ws.respond(id,obj("decision",accept?"accept":"decline"));
    }
}
