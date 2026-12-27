package com.bashar787.documents;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * توليد ملف DOCX بسيط وصالح داخلياً (Java نقي دون أي اعتماديات أندرويد).
 * فقرة لكل سطر، مع اتجاه RTL للفقرات التي تحتوي حروفاً عربية.
 */
public final class DocxExport {
    private DocxExport() {}

    private static final String CONTENT_TYPES =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Override PartName=\"/word/document.xml\" "
            + "ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
            + "</Types>";

    private static final String RELS =
            "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" "
            + "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" "
            + "Target=\"word/document.xml\"/>"
            + "</Relationships>";

    /** يكتب نصاً كملف DOCX إلى المخرج المعطى. لا يغلق المخرج الأصلي. */
    public static void writeDocx(OutputStream out, String text) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        writeEntry(zip, "[Content_Types].xml", CONTENT_TYPES);
        writeEntry(zip, "_rels/.rels", RELS);
        writeEntry(zip, "word/document.xml", documentXml(text == null ? "" : text));
        zip.finish();
        zip.flush();
    }

    private static void writeEntry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String documentXml(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 1024);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
        sb.append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">");
        sb.append("<w:body>");
        // فقرة لكل سطر، مع إبقاء الأسطر الفارغة فقرات فارغة
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        for (String line : lines) {
            sb.append(paragraphXml(line));
        }
        // إعدادات صفحة A4 بهوامش معقولة
        sb.append("<w:sectPr>")
          .append("<w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
          .append("<w:pgMar w:top=\"1134\" w:right=\"1134\" w:bottom=\"1134\" w:left=\"1134\" "
                  + "w:header=\"708\" w:footer=\"708\" w:gutter=\"0\"/>")
          .append("</w:sectPr>");
        sb.append("</w:body></w:document>");
        return sb.toString();
    }

    private static String paragraphXml(String line) {
        boolean rtl = containsArabic(line);
        StringBuilder sb = new StringBuilder(line.length() + 256);
        sb.append("<w:p>");
        if (rtl) {
            // ترتيب عناصر pPr حسب مخطط OOXML: bidi قبل jc
            sb.append("<w:pPr><w:bidi/><w:jc w:val=\"right\"/></w:pPr>");
        }
        if (!line.isEmpty()) {
            sb.append("<w:r><w:rPr>");
            // ترتيب عناصر rPr: sz وszCs قبل rtl
            sb.append("<w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/>");
            if (rtl) sb.append("<w:rtl/>");
            sb.append("</w:rPr>");
            sb.append("<w:t xml:space=\"preserve\">").append(escapeXml(line)).append("</w:t>");
            sb.append("</w:r>");
        }
        sb.append("</w:p>");
        return sb.toString();
    }

    private static boolean containsArabic(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= '\u0600' && c <= '\u06FF')      // العربية الأساسية
                    || (c >= '\u0750' && c <= '\u077F') // العربية الملحقة
                    || (c >= '\u08A0' && c <= '\u08FF') // العربية الموسعة
                    || (c >= '\uFB50' && c <= '\uFDFF') // أشكال العرض أ
                    || (c >= '\uFE70' && c <= '\uFEFF')) { // أشكال العرض ب
                return true;
            }
        }
        return false;
    }

    /** هروب XML مع إزالة أحرف التحكم غير الصالحة في XML 1.0. */
    private static String escapeXml(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&apos;"); break;
                case '\t': sb.append(' '); break;
                default:
                    if (c >= 0x20 || c == '\n') sb.append(c);
                    // غير ذلك: حرف تحكم غير صالح، يُحذف
            }
        }
        return sb.toString();
    }
}
