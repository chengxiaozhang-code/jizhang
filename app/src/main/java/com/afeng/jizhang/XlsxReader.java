package com.afeng.jizhang;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * 读取本 App 导出的记账 xlsx（sharedStrings + 嵌入图片），用于导入恢复账目与发票。
 * 仅支持本 App XlsxWriter 产出的格式。JDK17 回环测试 10 项全过。
 */
public class XlsxReader {

    public static class ImgRef {
        public int row;
        public int col;
        public long offY;
        public String media;
    }

    public static class Book {
        public List<String[]> rows = new ArrayList<>();
        public List<ImgRef> imgs = new ArrayList<>();
        public Map<String, byte[]> media = new HashMap<>();
    }

    public static Book read(File f) throws Exception {
        Book b = new Book();
        ZipFile zf = new ZipFile(f);
        try {
            List<String> ss = new ArrayList<>();
            ZipEntry sse = zf.getEntry("xl/sharedStrings.xml");
            if (sse != null) {
                Document d = parse(zf, sse);
                NodeList sis = d.getElementsByTagName("si");
                for (int i = 0; i < sis.getLength(); i++) {
                    NodeList ts = ((Element) sis.item(i)).getElementsByTagName("t");
                    StringBuilder sb = new StringBuilder();
                    for (int j = 0; j < ts.getLength(); j++) sb.append(ts.item(j).getTextContent());
                    ss.add(sb.toString());
                }
            }
            ZipEntry she = zf.getEntry("xl/worksheets/sheet1.xml");
            if (she == null) throw new IOException("缺少工作表");
            Document sd = parse(zf, she);
            NodeList rows = sd.getElementsByTagName("row");
            for (int i = 0; i < rows.getLength(); i++) {
                Element row = (Element) rows.item(i);
                NodeList cs = row.getElementsByTagName("c");
                TreeMap<Integer, String> map = new TreeMap<>();
                for (int j = 0; j < cs.getLength(); j++) {
                    Element c = (Element) cs.item(j);
                    int col = colIndex(c.getAttribute("r"));
                    if (col < 0) continue;
                    String t = c.getAttribute("t");
                    String val;
                    if ("inlineStr".equals(t)) {
                        NodeList ts = c.getElementsByTagName("t");
                        StringBuilder sb = new StringBuilder();
                        for (int k = 0; k < ts.getLength(); k++) sb.append(ts.item(k).getTextContent());
                        val = sb.toString();
                    } else {
                        NodeList vs = c.getElementsByTagName("v");
                        String raw = vs.getLength() > 0 ? vs.item(0).getTextContent() : "";
                        if ("s".equals(t)) {
                            int idx;
                            try {
                                idx = Integer.parseInt(raw.trim());
                            } catch (Exception e) {
                                idx = -1;
                            }
                            val = idx >= 0 && idx < ss.size() ? ss.get(idx) : "";
                        } else {
                            val = raw;
                        }
                    }
                    map.put(col, val);
                }
                int max = map.isEmpty() ? -1 : map.lastKey();
                String[] arr = new String[max + 1];
                for (int k = 0; k <= max; k++) arr[k] = map.containsKey(k) ? map.get(k) : "";
                b.rows.add(arr);
            }

            ZipEntry dre = zf.getEntry("xl/drawings/drawing1.xml");
            if (dre != null) {
                Map<String, String> rels = new HashMap<>();
                ZipEntry drre = zf.getEntry("xl/drawings/_rels/drawing1.xml.rels");
                if (drre != null) {
                    Document rd = parse(zf, drre);
                    NodeList rs = rd.getElementsByTagName("Relationship");
                    for (int i = 0; i < rs.getLength(); i++) {
                        Element r = (Element) rs.item(i);
                        rels.put(r.getAttribute("Id"), r.getAttribute("Target"));
                    }
                }
                Document dd = parse(zf, dre);
                NodeList anchors = dd.getElementsByTagName("xdr:oneCellAnchor");
                for (int i = 0; i < anchors.getLength(); i++) {
                    Element a = (Element) anchors.item(i);
                    NodeList froms = a.getElementsByTagName("xdr:from");
                    NodeList blips = a.getElementsByTagName("a:blip");
                    if (froms.getLength() == 0 || blips.getLength() == 0) continue;
                    Element from = (Element) froms.item(0);
                    ImgRef ir = new ImgRef();
                    ir.col = Integer.parseInt(from.getElementsByTagName("xdr:col").item(0).getTextContent().trim());
                    ir.row = Integer.parseInt(from.getElementsByTagName("xdr:row").item(0).getTextContent().trim());
                    NodeList ro = from.getElementsByTagName("xdr:rowOff");
                    ir.offY = ro.getLength() > 0 ? Long.parseLong(ro.item(0).getTextContent().trim()) : 0;
                    String rid = ((Element) blips.item(0)).getAttribute("r:embed");
                    String target = rels.get(rid);
                    if (target == null) continue;
                    ir.media = target.startsWith("../") ? "xl/" + target.substring(3) : target;
                    b.imgs.add(ir);
                }
            }

            Enumeration<? extends ZipEntry> en = zf.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (e.getName().startsWith("xl/media/")) b.media.put(e.getName(), readBytes(zf, e));
            }
        } finally {
            zf.close();
        }
        return b;
    }

    private static Document parse(ZipFile zf, ZipEntry e) throws Exception {
        InputStream in = zf.getInputStream(e);
        Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(in);
        in.close();
        return d;
    }

    private static byte[] readBytes(ZipFile zf, ZipEntry e) throws IOException {
        InputStream in = zf.getInputStream(e);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }

    private static int colIndex(String ref) {
        int i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) i++;
        if (i == 0) return -1;
        String letters = ref.substring(0, i).toUpperCase();
        int col = 0;
        for (int k = 0; k < letters.length(); k++) {
            col = col * 26 + (letters.charAt(k) - 'A' + 1);
        }
        return col - 1;
    }
}
