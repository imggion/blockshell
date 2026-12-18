package dev.t3craft.client;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Dedicated Blockshell CLI login. Never reads the T3 desktop or server's credentials. */
final class ConnectAccount {
    static final String RELAY="https://relay.t3.codes";
    private static final String OAUTH="https://clerk.t3.codes/oauth/token";
    // Public T3 Connect CLI OAuth/PKCE registration from the installed T3 client.
    private static final String CLIENT="hzxSgY2cH10sDU2r";
    private static final int PORT=34338;
    private static final String CALLBACK="http://127.0.0.1:"+PORT+"/callback";
    private static final Path DIR=net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("Connect");
    private static final Path LOGIN=DIR.resolve("account.json");
    static final HttpClient HTTP=HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(9)).build();
    static final class Problem extends IOException {
        final int status;
        Problem(String message) {this(message,0);}
        Problem(String message,int status) {super(message);this.status=status;}
    }
    static String base64(byte[] data) {return Base64.getUrlEncoder().withoutPadding().encodeToString(data);}
    static String sha(String text) throws GeneralSecurityException {
        return base64(MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)));
    }
    private static String random() {var bytes=new byte[32];new SecureRandom().nextBytes(bytes);return base64(bytes);}
    static HttpRequest.Builder request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(18))
                .header("Accept","application/json").header("User-Agent","Blockshell/0.8.2");
    }
    static HttpRequest.Builder form(String url,String... pairs) {
        var payload=new StringJoiner("&");
        for(int i=0;i<pairs.length;i+=2) payload.add(pairs[i]+"="+URLEncoder.encode(pairs[i+1],UTF_8));
        return request(url).header("Content-Type","application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString()));
    }
    static JsonObject call(String operation,HttpRequest.Builder req) throws Exception {
        var result=HTTP.send(req.build(),HttpResponse.BodyHandlers.limiting(HttpResponse.BodyHandlers.ofByteArray(),1<<20));
        int status=result.statusCode();
        if(status/100!=2) throw new Problem(operation+" failed ("+status+")",status);
        return JsonParser.parseString(new String(result.body(),UTF_8)).getAsJsonObject();
    }
    static String required(JsonObject json,String key) throws Problem {
        if(json==null || !json.has(key) || !json.get(key).isJsonPrimitive() || json.get(key).getAsString().isBlank())
            throw new Problem("Incomplete T3 response");
        return json.get(key).getAsString();
    }
    static Map<String,String> savedServers() {
        var hosts=new TreeMap<String,String>();
        if(!Files.isDirectory(DIR,LinkOption.NOFOLLOW_LINKS)) return hosts;
        try(var list=Files.newDirectoryStream(DIR,"*.json")) {
            for(Path path:list) {
                String file=path.getFileName().toString();
                String id=file.substring(0,file.length()-5);
                if(!ConnectCatalog.uuid(id)) continue;
                try {
                    var item=load(file);
                    if(id.equals(required(item,"id"))) hosts.put(id,required(item,"name"));
                } catch(Exception ignored) {}
            }
        } catch(IOException ignored) {}
        return hosts;
    }
    static boolean signedIn() {return Files.isRegularFile(LOGIN,LinkOption.NOFOLLOW_LINKS);}
    static boolean exists(String name) {return Files.isRegularFile(DIR.resolve(name),LinkOption.NOFOLLOW_LINKS);}
    static void remove(String name) throws IOException {Files.deleteIfExists(DIR.resolve(name));}
    private static void prepare() throws IOException {
        Files.createDirectories(DIR,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        if(!Files.isDirectory(DIR,LinkOption.NOFOLLOW_LINKS)) throw new IOException();
    }
    static void save(String name,JsonObject value) throws IOException {
        prepare();
        Path tmp=Files.createTempFile(DIR,".new-",".tmp",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        try {
            Files.writeString(tmp,value.toString());
            Files.move(tmp,DIR.resolve(name),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {Files.deleteIfExists(tmp);}
    }
    static JsonObject load(String name) throws IOException {
        Path file=DIR.resolve(name);
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS)) throw new NoSuchFileException(name);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>65536) throw new IOException();
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }
    private static String store(JsonObject token,String oldRefresh) throws Exception {
        var data=new JsonObject();
        String access=required(token,"access_token");
        data.addProperty("access",access);
        data.addProperty("refresh",token.has("refresh_token")?required(token,"refresh_token"):oldRefresh);
        data.addProperty("until",System.currentTimeMillis()+1000L*token.get("expires_in").getAsLong());
        save("account.json",data);
        return access;
    }
    static synchronized String access() throws Exception {
        if(!signedIn()) throw new Problem("Sign in to T3 Connect first");
        var data=load("account.json");
        if(data.get("until").getAsLong()>System.currentTimeMillis()+60000) return required(data,"access");
        String refresh=required(data,"refresh");
        return store(call("Renew login",form(OAUTH,"client_id",CLIENT,"grant_type","refresh_token","refresh_token",refresh)),refresh);
    }
    static synchronized void signOut() throws IOException {Files.deleteIfExists(LOGIN);}
    static synchronized void signIn() throws Exception {
        prepare();
        String state=random(),verifier=random();
        var result=new CompletableFuture<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",PORT),2);
        server.createContext("/callback",exchange->{
            try(exchange) {
                Map<String,String> params=new HashMap<>();
                var query=exchange.getRequestURI().getRawQuery();
                if(query!=null) for(String part:query.split("&")) {
                    int eq=part.indexOf('=');
                    if(eq>0) params.put(part.substring(0,eq),URLDecoder.decode(part.substring(eq+1),UTF_8));
                }
                boolean ok=exchange.getRequestMethod().equals("GET") && "/callback".equals(exchange.getRequestURI().getPath())
                        && ("127.0.0.1:"+PORT).equals(exchange.getRequestHeaders().getFirst("Host"))
                        && state.equals(params.get("state")) && !params.getOrDefault("code","").isBlank();
                byte[] message=(ok?"Blockshell received the T3 Connect authorization. Return to the Terminal. You can close this tab."
                        :"Invalid or cancelled T3 Connect sign-in.").getBytes(UTF_8);
                exchange.getResponseHeaders().set("Cache-Control","no-store");
                exchange.getResponseHeaders().set("Content-Type","text/plain; charset=UTF-8");
                exchange.getResponseHeaders().set("Referrer-Policy","no-referrer");
                exchange.sendResponseHeaders(ok?200:400,message.length);
                exchange.getResponseBody().write(message);
                if(ok) result.complete(params.get("code"));
                else if(state.equals(params.get("state"))) result.completeExceptionally(new IOException());
            }
        });
        String code;
        try {
            server.start();
            String page="https://app.t3.codes/connect#state="+state+"&challenge="+sha(verifier)+"&port="+PORT;
            if(new ProcessBuilder("/usr/bin/open",page).start().waitFor()!=0) throw new Problem("Could not open browser");
            code=result.get(5,TimeUnit.MINUTES);
        } finally {server.stop(0);}
        var token=call("Sign-in",form(OAUTH,"grant_type","authorization_code","code",code,
                "redirect_uri",CALLBACK,"client_id",CLIENT,"code_verifier",verifier));
        store(token,"");
    }
    static JsonArray environments() throws Exception {
        var data=call("T3 Connect catalog",request(RELAY+"/v1/environments").header("Authorization","Bearer "+access()));
        return data.getAsJsonArray("environments");
    }
}
