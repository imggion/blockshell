package dev.t3craft.client;

import com.google.gson.JsonObject;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import static dev.t3craft.client.T3Connection.*;

/** A reference from a message. Parsing never contacts a server or opens a file. */
record ChatImage(Kind kind,String id,String name,String root) {
    enum Kind { ATTACHMENT, LOCAL, EXTERNAL, ICON }
    private static final String EXT="(?:png|jpe?g|gif|bmp|webp)";
    private static final Pattern RAW=Pattern.compile("(?i)(?:^|[\\s`(])((?:/|\\./|[\\p{L}\\d._-]+/)[^\\s`<>\\[\\]()]+\\."+EXT+")(?=$|[\\s`),.!])");
    static ChatImage attachment(JsonObject file) {
        String id=str(file,"id"),name=str(file,"name");
        if(id.isBlank() || !("image".equals(str(file,"type")) || str(file,"mimeType").startsWith("image/"))) return null;
        return new ChatImage(Kind.ATTACHMENT,id,name.isBlank()?"Image":name,"");
    }
    static ChatImage icon(Workspace.Project p) {
        return new ChatImage(Kind.ICON,p.favicon(),p.id(),p.cwd());
    }
    static void scan(String value,String root,Set<ChatImage> out) {
        var match=RAW.matcher(value);
        while(out.size()<20 && match.find()) {
            var ref=local(match.group(1),root);
            if(ref!=null) out.add(ref);
        }
    }
    static ChatImage local(String dest,String cwd) {
        if(cwd==null || dest.length()>4096 || dest.isBlank() || dest.startsWith("//")) return null;
        try {
            if(dest.startsWith("file:/")) dest=Path.of(URI.create(dest)).toString();
            else {
                if(dest.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*")) return null;
                dest=URLDecoder.decode(dest.split("[?#]",2)[0].replace("+","%2B"),java.nio.charset.StandardCharsets.UTF_8);
            }
            if(!dest.matches("(?i).+\\."+EXT) || dest.startsWith("//") || dest.indexOf('\\')>=0) return null;
            var dir=cwd.isBlank()?null:Path.of(cwd).normalize();
            var path=Path.of(dest);
            if(!path.isAbsolute()) {
                if(dir==null || !dir.isAbsolute()) return null;
                path=dir.resolve(path);
            }
            path=path.normalize();
            boolean inside=dir!=null && dir.isAbsolute() && dir.getNameCount()>=2 && path.startsWith(dir);
            return new ChatImage(inside?Kind.LOCAL:Kind.EXTERNAL,path.toString(),path.getFileName().toString(),inside?dir.toString():"");
        } catch(IllegalArgumentException e) { return null; }
    }
    JsonObject resource() {
        if(kind==Kind.ATTACHMENT) return obj("_tag","attachment","attachmentId",id);
        if(kind!=Kind.ICON) throw new IllegalStateException();
        var r=obj("_tag","project-favicon","cwd",root);
        if(!id.isBlank()) r.addProperty("path",id);
        return r;
    }
    byte[] read(int limit,boolean approved) throws IOException {
        var file=Path.of(id);
        if(kind==Kind.LOCAL) {
            var dir=Path.of(root);
            if(!file.startsWith(dir) || !file.toRealPath().startsWith(dir.toRealPath())) throw new IOException();
        } else if(kind!=Kind.EXTERNAL || !approved) throw new IOException();
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>limit) throw new IOException();
        try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)) {
            var bytes=in.readNBytes(limit+1);
            if(bytes.length>limit) throw new IOException();
            return bytes;
        }
    }
}
