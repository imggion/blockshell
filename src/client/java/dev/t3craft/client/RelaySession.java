package dev.t3craft.client;

import com.google.gson.JsonObject;
import java.math.BigInteger;
import java.net.*;
import java.net.http.HttpRequest;
import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static dev.t3craft.client.ConnectAccount.*;
import static dev.t3craft.client.T3Connection.obj;

/** T3 Connect transport. Each server grants its own scoped access token bound to this installation. */
final class RelaySession {
    private static final String GRANT="urn:ietf:params:oauth:grant-type:token-exchange";
    private static final String ACCESS="urn:ietf:params:oauth:token-type:access_token";
    private static final String SCOPES="orchestration:read orchestration:operate";
    private final String id;
    private final String origin;
    private volatile String token;
    private volatile long until;
    private final Device device;
    private RelaySession(Device device,String id,String origin,String token,long until) {
        this.id=id;this.device=device;this.origin=origin;this.token=token;this.until=until;
    }

    static final class Device {
        private final PrivateKey key;
        private final JsonObject jwk;
        private final String thumbprint;
        Device(KeyPair keys) throws Exception {
            key=keys.getPrivate();
            var point=((ECPublicKey)keys.getPublic()).getW();
            jwk=obj("crv","P-256","kty","EC","x",coordinate(point.getAffineX()),"y",coordinate(point.getAffineY()));
            thumbprint=sha(jwk.toString());
        }
        private static String coordinate(BigInteger n) {
            var bytes=n.toByteArray();
            int len=Math.min(32,bytes.length);
            byte[] out=new byte[32];
            System.arraycopy(bytes,bytes.length-len,out,32-len,len);
            return base64(out);
        }
        static synchronized Device loadOrCreate() throws Exception {
            try {
                var j=load("device.json");
                var f=KeyFactory.getInstance("EC");
                var d=Base64.getUrlDecoder();
                return new Device(new KeyPair(f.generatePublic(new X509EncodedKeySpec(d.decode(required(j,"public")))),
                        f.generatePrivate(new PKCS8EncodedKeySpec(d.decode(required(j,"private"))))));
            } catch(java.nio.file.NoSuchFileException e) {
                var gen=KeyPairGenerator.getInstance("EC");
                gen.initialize(new ECGenParameterSpec("secp256r1"));
                var pair=gen.generateKeyPair();
                save("device.json",obj("public",base64(pair.getPublic().getEncoded()),"private",base64(pair.getPrivate().getEncoded())));
                return new Device(pair);
            }
        }
        String proof(String method,String url,String access) throws Exception {
            var header=obj("typ","dpop+jwt","alg","ES256","jwk",jwk);
            var claims=obj("htm",method,"htu",url.split("[?#]",2)[0],"jti",UUID.randomUUID().toString(),"iat",System.currentTimeMillis()/1000);
            if(access!=null) claims.addProperty("ath",sha(access));
            String data=base64(header.toString().getBytes(UTF_8))+"."+base64(claims.toString().getBytes(UTF_8));
            var sig=Signature.getInstance("SHA256withECDSAinP1363Format");
            sig.initSign(key);
            sig.update(data.getBytes(UTF_8));
            return data+"."+base64(sig.sign());
        }
    }

    static String origin(JsonObject endpoint) throws Exception {
        String base=required(endpoint,"httpBaseUrl");
        var url=URI.create(base);
        if(!"https".equals(url.getScheme()) || url.getHost()==null || !url.getHost().endsWith(".t3coderelay.com")
                || url.getPort()!=-1 || url.getUserInfo()!=null || url.getQuery()!=null || url.getFragment()!=null
                || !url.getPath().matches("/?")) throw new Problem("Unsupported remote address");
        return "https://"+url.getHost();
    }
    record Target(String id,String name,String origin) {}
    static String file(String id) {
        if(!ConnectCatalog.uuid(id)) throw new IllegalArgumentException();
        return id+".json";
    }
    static boolean paired(String id) {return ConnectCatalog.uuid(id) && ConnectAccount.exists(file(id));}
    static void forget(String id) throws Exception {ConnectAccount.remove(file(id));}
    static Target target(String id) throws Exception {
        for(var item:environments()) {
            var data=item.getAsJsonObject();
            if(id.equals(required(data,"environmentId"))) return verify(id,origin(data.getAsJsonObject("endpoint")));
        }
        throw new Problem("Server not in this account");
    }
    static Target verify(String id,String origin) throws Exception {
        if(!ConnectCatalog.uuid(id) || !origin.equals(origin(obj("httpBaseUrl",origin)))) throw new Problem("Invalid server");
        var descriptor=call("Server",request(origin+"/.well-known/t3/environment"));
        if(!id.equals(required(descriptor,"environmentId")) || !required(descriptor,"orchestrationProtocolVersion").equals("2"))
            throw new Problem("Server identity or version changed");
        return new Target(id,required(descriptor,"label"),origin);
    }
    static RelaySession pair(String id,String code) throws Exception {
        code=code.strip().replace("-","").replace(" ","").toUpperCase(Locale.ROOT);
        if(!code.matches("[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{12}")) throw new Problem("Copy the 12-character pairing code");
        var server=target(id);
        return exchange(server,code,false);
    }
    private static synchronized RelaySession exchange(Target server,String secret,boolean renewal) throws Exception {
        var device=Device.loadOrCreate();
        String url=server.origin+"/oauth/token";
        var data=form(url,"grant_type",GRANT,"subject_token",secret,
                "subject_token_type",renewal?ACCESS:"urn:t3:params:oauth:token-type:environment-bootstrap",
                "requested_token_type",ACCESS,"scope",SCOPES,"client_label","Blockshell","client_device_type","desktop","client_os","macOS");
        var res=call(renewal?"Renew session":"Pairing",data.header("DPoP",device.proof("POST",url,null)));
        if(!"DPoP".equals(required(res,"token_type")) || !new HashSet<>(List.of(required(res,"scope").split(" ")))
                .equals(Set.of("orchestration:read","orchestration:operate"))) throw new Problem("Pair with View and Operate permissions");
        String token=required(res,"access_token");
        long expiry=System.currentTimeMillis()+1000L*res.get("expires_in").getAsLong();
        save(file(server.id),obj("id",server.id,"name",server.name,"origin",server.origin,"token",token,"until",expiry));
        return new RelaySession(device,server.id,server.origin,token,expiry);
    }
    static RelaySession open(String id) throws Exception {
        if(!paired(id)) throw new Problem("Pair this server in Servers");
        var saved=load(file(id));
        if(!id.equals(required(saved,"id"))) throw new Problem("Server mismatch");
        return resume(verify(id,required(saved,"origin")));
    }
    private static synchronized RelaySession resume(Target server) throws Exception {
        // Another connection may have refreshed the same token while we checked the descriptor.
        String id=server.id;
        var saved=load(file(id));
        if(!id.equals(required(saved,"id")) || !server.origin.equals(required(saved,"origin"))) throw new Problem("Server mismatch");
        String token=required(saved,"token");
        if(saved.get("until").getAsLong()<=System.currentTimeMillis()+60000) return exchange(server,token,true);
        return new RelaySession(Device.loadOrCreate(),id,server.origin,token,saved.get("until").getAsLong());
    }
    HttpRequest.Builder authorized(String method,String path) throws Exception {
        if(!path.startsWith("/api/")) throw new Problem("Invalid API path");
        if(until<=System.currentTimeMillis()+30000) {
            var fresh=open(id);
            if(!fresh.origin.equals(origin)) throw new Problem("Reconnect to this server");
            token=fresh.token;until=fresh.until;
        }
        String access=token;
        return request(origin+path).header("Authorization","DPoP "+access)
                .header("DPoP",device.proof(method,origin+path,access));
    }
    URI socket() throws Exception {
        var result=call("WebSocket ticket",authorized("POST","/api/auth/websocket-ticket/rpc")
                .POST(HttpRequest.BodyPublishers.noBody()));
        String ticket=required(result,"ticket");
        String proof=device.proof("GET",origin+"/ws",ticket);
        return URI.create("wss"+origin.substring(5)+"/ws?orchestrationProtocol=2&wsTicket="+URLEncoder.encode(ticket,UTF_8)
                +"&dpop="+proof+"&clientDeviceType=desktop&clientOs=macOS&clientAppVersion=0.8.2");
    }
}
