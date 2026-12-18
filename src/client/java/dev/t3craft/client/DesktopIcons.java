package dev.t3craft.client;

import com.google.gson.JsonParser;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static dev.t3craft.client.T3Connection.*;

/** Offline icon cache. Only T3 project-favicon resources are eligible. No URLs are replayed. */
final class DesktopIcons {
    private static final long START=0xfcfb6d1ba7725c30L, END=0xf4fa6f45970d41d8L;
    private static final int LIMIT=2<<20;
    // Only decode project icon descriptors. Other T3 assets are unrelated to this catalog.
    private static final String PREFIX=Base64.getUrlEncoder().withoutPadding().encodeToString(
            "{\"version\":1,\"kind\":\"project-favicon".getBytes(StandardCharsets.US_ASCII)).substring(0,44);
    private record Asset(Path file,int offset,int size,long modified,String root,String path) {
        byte[] bytes() throws IOException {
            try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
                in.skipNBytes(offset);
                byte[] raw=in.readNBytes(size);
                if(raw.length!=size) throw new EOFException();
                return path.toLowerCase(Locale.ROOT).endsWith(".svg")?SimpleIcon.render(raw):raw;
            }
        }
    }
    static Map<String,byte[]> read(Path folder,List<ConnectCatalog.Server> servers) {
        if(servers.isEmpty()) return Map.of();
        var assets=new ArrayList<Asset>();
        try(var stream=Files.newDirectoryStream(folder,"*_0")) {
            int scanned=0;
            for(var f:stream) {
                if(++scanned>20000) break;
                try {
                    var item=inspect(f);
                    if(item!=null) assets.add(item);
                } catch(IOException | RuntimeException ignored) {}
            }
        } catch(IOException ignored) {return Map.of();}
        assets.sort(Comparator.comparingLong(Asset::modified).reversed());
        // A cache descriptor has a path but no environment ID. Skip ambiguous locations.
        var owners=new HashMap<String,String>();
        for(var server:servers) for(var project:server.projects())
            owners.merge(location(project),server.id(),(a,b)->a.equals(b)?a:"");
        var found=new HashMap<String,byte[]>();
        int size=0;
        for(var server:servers) for(var project:server.projects()) {
            if(project.icon().size()>0 || project.cwd().isBlank()) continue;
            String location=location(project);
            if(!server.id().equals(owners.get(location))) continue;
            for(var icon:assets) {
                if(!location.equals(project.favicon().isEmpty()?icon.root:icon.path)) continue;
                try {
                    var data=icon.bytes();
                    if(size+data.length>16<<20) continue;
                    size+=data.length;
                    found.put(project.id(),data);
                    break;
                } catch(IOException ignored) {}
            }
        }
        return Map.copyOf(found);
    }
    private static String location(Workspace.Project p) {
        if(p.favicon().isEmpty()) return p.cwd();
        return p.favicon().startsWith("/") || p.favicon().matches("^[a-zA-Z]:.*")?p.favicon():p.cwd()+"/"+p.favicon();
    }
    private static Asset inspect(Path file) throws IOException {
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)) return null;
        try(var in=Files.newByteChannel(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)) {
            long length=in.size();
            if(length<100 || length>LIMIT+32768) return null;
            var header=ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
            if(in.read(header)<24 || header.getLong(0)!=START) return null;
            int n=header.getInt(12);
            if(n<50 || n>8192) return null;
            var raw=ByteBuffer.allocate(n);
            if(in.read(raw)!=n) return null;
            String key=new String(raw.array(),StandardCharsets.US_ASCII);
            int i=key.indexOf("/api/assets/");
            if(i<0 || !key.substring(0,i).endsWith(".t3coderelay.com")) return null;
            int a=i+12,b=key.indexOf('.',a);
            if(b<=a || !key.startsWith(PREFIX,a)) return null;
            var meta=JsonParser.parseString(new String(Base64.getUrlDecoder().decode(key.substring(a,b)),StandardCharsets.UTF_8)).getAsJsonObject();
            String kind=str(meta,"kind");
            if(!kind.equals("project-favicon") && !kind.equals("project-favicon-external")) return null;
            String root=str(meta,"workspaceRoot");
            String path=root.isEmpty()?str(meta,"filePath"):root+"/"+str(meta,"relativePath");
            if(!path.toLowerCase(Locale.ROOT).matches(".*\\.(png|ico|webp|svg|gif|bmp|jpe?g)")) return null;
            in.position(length-24);header.clear();
            if(in.read(header)!=24 || header.getLong(0)!=END) return null;
            int offset=24+n;
            long body=length-offset-48-((header.getInt(8)&2)==0?0:32)-header.getInt(16);
            if(body<=0 || body>LIMIT) return null;
            in.position(offset+body);header.clear();
            if(in.read(header)!=24 || header.getLong(0)!=END) return null;
            return new Asset(file,offset,(int)body,Files.getLastModifiedTime(file).toMillis(),root,path);
        }
    }
}
