package dev.t3craft.client;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import javax.xml.stream.*;
import org.brotli.dec.BrotliInputStream;

/** Tiny subset for T3's geometric SVGs. No browser, links, fonts, scripts or external entities. */
final class SimpleIcon {
    private static final int LIMIT=64*1024, SIZE=64;
    static byte[] render(byte[] raw) throws IOException {
        if(raw.length==0 || raw.length>LIMIT) throw new IOException();
        if(raw[0]!='<') try(var br=new BrotliInputStream(new ByteArrayInputStream(raw))) {
            raw=br.readNBytes(LIMIT+1);
            if(raw.length>LIMIT) throw new IOException();
        }
        var factory=XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD,false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES,false);
        var image=new BufferedImage(SIZE,SIZE,BufferedImage.TYPE_INT_ARGB);
        var g=image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            var xml=factory.createXMLStreamReader(new ByteArrayInputStream(raw));
            int depth=0,shapes=0;
            while(xml.hasNext()) {
                int event=xml.next();
                if(event==XMLStreamConstants.DTD || event==XMLStreamConstants.ENTITY_REFERENCE) throw new IOException();
                if(event==XMLStreamConstants.END_ELEMENT) depth--;
                if(event!=XMLStreamConstants.START_ELEMENT) continue;
                String name=xml.getLocalName();
                if(++depth==1) {
                    if(!name.equals("svg")) throw new IOException();
                    String view=xml.getAttributeValue(null,"viewBox");
                    if(view==null) throw new IOException();
                    var parts=view.strip().split("[ ,]+");
                    if(parts.length!=4 || !parts[0].equals("0") || !parts[1].equals("0")) throw new IOException();
                    double side=Double.parseDouble(parts[2]);
                    if(!(side>=1 && side<=8192) || side!=Double.parseDouble(parts[3])) throw new IOException();
                    g.scale(SIZE/side,SIZE/side);
                    continue;
                }
                if(depth!=2 || xml.getAttributeValue(null,"transform")!=null || shapes>=256) throw new IOException();
                if(name.equals("title") || name.equals("desc")) continue;
                String fill=xml.getAttributeValue(null,"fill");
                if(fill==null || !fill.matches("#[a-fA-F0-9]{6}")) throw new IOException();
                g.setColor(Color.decode(fill));
                switch(name) {
                    case "rect" -> {
                        double arc=2*num(xml,"rx");
                        g.fill(new RoundRectangle2D.Double(num(xml,"x"),num(xml,"y"),num(xml,"width"),num(xml,"height"),arc,arc));
                    }
                    case "circle" -> {
                        double r=num(xml,"r");
                        g.fill(new Ellipse2D.Double(num(xml,"cx")-r,num(xml,"cy")-r,2*r,2*r));
                    }
                    default -> throw new IOException();
                }
                shapes++;
            }
            xml.close();
            if(shapes==0) throw new IOException();
        } catch(XMLStreamException | RuntimeException e) {throw new IOException(e);}
        finally {g.dispose();}
        var png=new ByteArrayOutputStream();
        if(!ImageIO.write(image,"png",png)) throw new IOException();
        return png.toByteArray();
    }
    private static double num(XMLStreamReader xml,String key) throws IOException {
        String value=xml.getAttributeValue(null,key);
        if(value==null) return 0;
        double n=Double.parseDouble(value);
        if(!Double.isFinite(n) || Math.abs(n)>16384) throw new IOException();
        return n;
    }
}
