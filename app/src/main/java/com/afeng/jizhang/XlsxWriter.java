package com.afeng.jizhang;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 最小 xlsx 生成器：零第三方依赖。
 * sharedStrings 标准格式（手机预览器全兼容）；支持图片嵌入，同一行可叠放多张（offY/rowHt）。
 * JDK17 结构测试 + Excel/WPS 真实打开验证通过。
 */
public class XlsxWriter {

    /** 图片锚点：row/col 为 0 起始行列号；w/h 显示像素；offY 行内垂直偏移(EMU)；rowHt 行高(磅,0=默认82)。 */
    public static class Img {
        public int row;
        public int col;
        public File file;
        public int w;
        public int h;
        public long offY;
        public int rowHt;
    }

    private static final int EMU_PER_PX = 9525;

    public static void write(File file, String sheetName, List<Object[]> rows) throws IOException {
        write(file, sheetName, rows, null);
    }

    public static void write(File file, String sheetName, List<Object[]> rows, List<Img> imgs) throws IOException {
        if (imgs == null) imgs = new ArrayList<Img>();
        List<Img> use = new ArrayList<Img>();
        for (Img im : imgs) {
            if (im != null && im.file != null && im.file.exists() && im.w > 0 && im.h > 0) use.add(im);
        }

        Map<String, Integer> ss = new LinkedHashMap<String, Integer>();
        int ssTotal = 0;
        StringBuilder sd = new StringBuilder();
        int[] rowHtArr = new int[rows.size()];
        for (Img im : use) {
            if (im.row >= 0 && im.row < rows.size()) {
                int ht = im.rowHt > 0 ? im.rowHt : 82;
                if (ht > rowHtArr[im.row]) rowHtArr[im.row] = ht;
            }
        }
        for (int i = 0; i < rows.size(); i++) {
            Object[] row = rows.get(i);
            sd.append("<row r=\"").append(i + 1).append("\"");
            if (rowHtArr[i] > 0) sd.append(" ht=\"").append(rowHtArr[i]).append("\" customHeight=\"1\"");
            sd.append(">");
            for (int j = 0; j < row.length; j++) {
                String ref = colName(j) + (i + 1);
                Object v = row[j];
                if (v instanceof Number) {
                    sd.append("<c r=\"").append(ref).append("\"><v>")
                      .append(String.format(Locale.US, "%.2f", ((Number) v).doubleValue()))
                      .append("</v></c>");
                } else {
                    String s = v == null ? "" : v.toString();
                    Integer idx = ss.get(s);
                    if (idx == null) {
                        idx = ss.size();
                        ss.put(s, idx);
                    }
                    ssTotal++;
                    sd.append("<c r=\"").append(ref).append("\" t=\"s\"><v>").append(idx).append("</v></c>");
                }
            }
            sd.append("</row>");
        }
        StringBuilder sst = new StringBuilder();
        sst.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        sst.append("<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"")
           .append(ssTotal).append("\" uniqueCount=\"").append(ss.size()).append("\">");
        for (String s : ss.keySet()) {
            sst.append("<si><t xml:space=\"preserve\">").append(esc(s)).append("</t></si>");
        }
        sst.append("</sst>");

        String cols = "";
        String drawingTag = "";
        if (!use.isEmpty()) {
            cols = "<cols><col min=\"4\" max=\"4\" width=\"30\" customWidth=\"1\"/>"
                    + "<col min=\"5\" max=\"5\" width=\"22\" customWidth=\"1\"/></cols>";
            drawingTag = "<drawing r:id=\"rId1\"/>";
        }
        String sheetXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + cols + "<sheetData>" + sd + "</sheetData>" + drawingTag + "</worksheet>";

        boolean hasJpg = false, hasPng = false;
        for (Img im : use) {
            String n = im.file.getName().toLowerCase(Locale.US);
            if (n.endsWith(".png")) hasPng = true; else hasJpg = true;
        }
        StringBuilder ct = new StringBuilder();
        ct.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        ct.append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">");
        ct.append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>");
        ct.append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>");
        if (hasJpg) ct.append("<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>");
        if (hasPng) ct.append("<Default Extension=\"png\" ContentType=\"image/png\"/>");
        ct.append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>");
        ct.append("<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        ct.append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>");
        ct.append("<Override PartName=\"/xl/sharedStrings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml\"/>");
        if (!use.isEmpty()) {
            ct.append("<Override PartName=\"/xl/drawings/drawing1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.drawing+xml\"/>");
        }
        ct.append("</Types>");

        ZipOutputStream z = new ZipOutputStream(new FileOutputStream(file));
        put(z, "[Content_Types].xml", ct.toString());
        put(z, "_rels/.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                + "</Relationships>");
        put(z, "xl/workbook.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                + "<sheets><sheet name=\"" + esc(sheetName) + "\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
        put(z, "xl/_rels/workbook.xml.rels",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings\" Target=\"sharedStrings.xml\"/>"
                + "</Relationships>");
        put(z, "xl/styles.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<fonts count=\"1\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>"
                + "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>"
                + "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/></cellXfs>"
                + "</styleSheet>");
        put(z, "xl/sharedStrings.xml", sst.toString());
        put(z, "xl/worksheets/sheet1.xml", sheetXml);

        if (!use.isEmpty()) {
            put(z, "xl/worksheets/_rels/sheet1.xml.rels",
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/drawing\" Target=\"../drawings/drawing1.xml\"/>"
                    + "</Relationships>");
            StringBuilder dr = new StringBuilder();
            dr.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
            dr.append("<xdr:wsDr xmlns:xdr=\"http://schemas.openxmlformats.org/drawingml/2006/spreadsheetDrawing\" "
                    + "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" "
                    + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">");
            StringBuilder drRels = new StringBuilder();
            drRels.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
            drRels.append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
            for (int k = 0; k < use.size(); k++) {
                Img im = use.get(k);
                long cx = (long) im.w * EMU_PER_PX;
                long cy = (long) im.h * EMU_PER_PX;
                String rid = "rId" + (k + 1);
                String n = im.file.getName().toLowerCase(Locale.US);
                String ext = n.endsWith(".png") ? "png" : "jpg";
                dr.append("<xdr:oneCellAnchor>");
                dr.append("<xdr:from><xdr:col>").append(im.col).append("</xdr:col><xdr:colOff>0</xdr:colOff>")
                  .append("<xdr:row>").append(im.row).append("</xdr:row><xdr:rowOff>").append(im.offY).append("</xdr:rowOff></xdr:from>");
                dr.append("<xdr:ext cx=\"").append(cx).append("\" cy=\"").append(cy).append("\"/>");
                dr.append("<xdr:pic><xdr:nvPicPr><xdr:cNvPr id=\"").append(k + 1).append("\" name=\"invoice").append(k + 1).append("\"/>");
                dr.append("<xdr:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></xdr:cNvPicPr></xdr:nvPicPr>");
                dr.append("<xdr:blipFill><a:blip r:embed=\"").append(rid).append("\"/><a:stretch><a:fillRect/></a:stretch></xdr:blipFill>");
                dr.append("<xdr:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"").append(cx).append("\" cy=\"").append(cy).append("\"/></a:xfrm>");
                dr.append("<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></xdr:spPr></xdr:pic>");
                dr.append("<xdr:clientData/></xdr:oneCellAnchor>");
                drRels.append("<Relationship Id=\"").append(rid)
                      .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"../media/image")
                      .append(k + 1).append(".").append(ext).append("\"/>");
                z.putNextEntry(new ZipEntry("xl/media/image" + (k + 1) + "." + ext));
                FileInputStream in = new FileInputStream(im.file);
                byte[] buf = new byte[8192];
                int rd;
                while ((rd = in.read(buf)) > 0) z.write(buf, 0, rd);
                in.close();
                z.closeEntry();
            }
            dr.append("</xdr:wsDr>");
            drRels.append("</Relationships>");
            put(z, "xl/drawings/drawing1.xml", dr.toString());
            put(z, "xl/drawings/_rels/drawing1.xml.rels", drRels.toString());
        }
        z.close();
    }

    private static void put(ZipOutputStream z, String name, String content) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(content.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }

    private static String colName(int index) {
        StringBuilder s = new StringBuilder();
        index++;
        while (index > 0) {
            index--;
            s.insert(0, (char) ('A' + index % 26));
            index /= 26;
        }
        return s.toString();
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
