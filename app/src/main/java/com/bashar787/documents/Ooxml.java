package com.bashar787.documents;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * محلل خفيف لملفات Office الحديثة (OOXML): PPTX وDOCX وXLSX.
 * Java نقي دون أي اعتماد على أندرويد، حتى يعمل ويُختبر على JVM أيضاً.
 * الهدف عرض المحتوى نصاً وصوراً، لا إعادة إنتاج التنسيق الأصلي.
 */
public final class Ooxml {

    private Ooxml() {
    }

    public static final class Slide {
        public int number;
        public List<String> lines = new ArrayList<>();
        public List<byte[]> images = new ArrayList<>();
    }

    public static final class Doc {
        public List<String> blocks = new ArrayList<>();
        public List<byte[]> images = new ArrayList<>();
    }

    public static final class Sheet {
        public String name;
        public List<List<String>> rows = new ArrayList<>();
    }

    // حدود أمان ضد الملفات الضخمة أو الخبيثة (قنابل zip مثلاً).
    private static final int MAX_ENTRIES = 2000;
    private static final long MAX_ENTRY_BYTES = 32L * 1024 * 1024;
    private static final long MAX_TOTAL_BYTES = 128L * 1024 * 1024;

    private static final String REL_NS =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships";

    // ------------------------------------------------------------------ PPTX

    private static final Pattern SLIDE_PATTERN =
            Pattern.compile("^ppt/slides/slide(\\d+)\\.xml$");

    public static List<Slide> parsePptx(InputStream in) throws IOException {
        Map<String, byte[]> entries = readZip(in);

        TreeMap<Integer, String> slidePaths = new TreeMap<>();
        for (String name : entries.keySet()) {
            Matcher m = SLIDE_PATTERN.matcher(name);
            if (m.matches()) {
                slidePaths.put(Integer.parseInt(m.group(1)), name);
            }
        }
        if (slidePaths.isEmpty()) {
            throw new IOException("الملف ليس عرضاً تقديمياً صالحاً (لا توجد شرائح).");
        }

        List<Slide> slides = new ArrayList<>();
        for (Map.Entry<Integer, String> e : slidePaths.entrySet()) {
            int number = e.getKey();
            Document doc = parseXml(entries.get(e.getValue()), "شريحة رقم " + number);
            Slide slide = new Slide();
            slide.number = number;

            List<Element> paragraphs = new ArrayList<>();
            collectByLocalName(doc.getDocumentElement(), "p", paragraphs);
            for (Element p : paragraphs) {
                // فقرات النص في PPTX من نطاق DrawingML (a:p) فقط.
                String ns = p.getNamespaceURI();
                if (ns != null && !ns.contains("drawingml")) continue;
                StringBuilder sb = new StringBuilder();
                appendDescendantText(p, "t", sb);
                String line = sb.toString().trim();
                if (!line.isEmpty()) slide.lines.add(line);
            }

            slide.images = slideImages(entries, number, doc);
            slides.add(slide);
        }
        return slides;
    }

    /** صور الشريحة عبر علاقات r:embed وملف _rels الخاص بها. */
    private static List<byte[]> slideImages(Map<String, byte[]> entries, int number,
                                            Document slideDoc) {
        List<byte[]> images = new ArrayList<>();
        byte[] relsBytes = entries.get("ppt/slides/_rels/slide" + number + ".xml.rels");
        if (relsBytes == null) return images; // لا علاقات: نتجاهل الصور بهدوء.

        Map<String, String> rels;
        try {
            rels = parseRels(relsBytes);
        } catch (IOException e) {
            return images;
        }

        List<String> embedIds = new ArrayList<>();
        collectEmbedIds(slideDoc.getDocumentElement(), embedIds);
        for (String id : embedIds) {
            String target = rels.get(id);
            if (target == null) continue;
            String path = resolvePath("ppt/slides", target);
            byte[] data = entries.get(path);
            if (data != null && !images.contains(data)) images.add(data);
        }
        return images;
    }

    private static void collectEmbedIds(Node node, List<String> out) {
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            Element el = (Element) node;
            String embed = el.getAttributeNS(REL_NS, "embed");
            if (embed == null || embed.isEmpty()) {
                NamedNodeMap attrs = el.getAttributes();
                for (int i = 0; i < attrs.getLength(); i++) {
                    Attr a = (Attr) attrs.item(i);
                    if ("embed".equals(localName(a))) embed = a.getValue();
                }
            }
            if (embed != null && !embed.isEmpty() && !out.contains(embed)) out.add(embed);
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            collectEmbedIds(children.item(i), out);
        }
    }

    // ------------------------------------------------------------------ DOCX

    public static Doc parseDocx(InputStream in) throws IOException {
        Map<String, byte[]> entries = readZip(in);
        byte[] documentBytes = entries.get("word/document.xml");
        if (documentBytes == null) {
            throw new IOException("الملف ليس مستند Word صالحاً (لا يوجد word/document.xml).");
        }
        Document document = parseXml(documentBytes, "المستند");

        Doc doc = new Doc();
        Element body = firstByLocalName(document.getDocumentElement(), "body");
        Element root = body != null ? body : document.getDocumentElement();

        // نمشي على أبناء w:body مباشرة حتى يبقى ترتيب الفقرات والجداول كما هو.
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            Element el = (Element) child;
            String local = localName(el);
            if ("p".equals(local)) {
                String text = paragraphText(el).trim();
                if (!text.isEmpty()) doc.blocks.add(text);
            } else if ("tbl".equals(local)) {
                addTableBlocks(el, doc.blocks);
            }
        }

        List<String> media = new ArrayList<>();
        for (String name : entries.keySet()) {
            if (name.startsWith("word/media/") && !name.endsWith("/")) media.add(name);
        }
        Collections.sort(media);
        for (String name : media) doc.images.add(entries.get(name));
        return doc;
    }

    private static void addTableBlocks(Element tbl, List<String> blocks) {
        for (Element tr : directChildren(tbl, "tr")) {
            List<String> cells = new ArrayList<>();
            boolean anyText = false;
            for (Element tc : directChildren(tr, "tc")) {
                String cell = cellText(tc).trim();
                if (!cell.isEmpty()) anyText = true;
                cells.add(cell);
            }
            if (anyText) blocks.add(String.join(" | ", cells));
        }
    }

    private static String cellText(Element tc) {
        List<String> parts = new ArrayList<>();
        NodeList children = tc.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            Element el = (Element) child;
            if ("p".equals(localName(el))) {
                String t = paragraphText(el).trim();
                if (!t.isEmpty()) parts.add(t);
            } else if ("tbl".equals(localName(el))) {
                // جدول متداخل: نسطّح صفوفه نصاً داخل الخلية.
                List<String> nested = new ArrayList<>();
                addTableBlocks(el, nested);
                parts.addAll(nested);
            }
        }
        return String.join(" ", parts);
    }

    /** نص فقرة Word: w:t كما هو، w:tab مسافة، w:br/w:cr سطر جديد. */
    private static String paragraphText(Element p) {
        StringBuilder sb = new StringBuilder();
        appendWordText(p, sb);
        return sb.toString();
    }

    private static void appendWordText(Node node, StringBuilder sb) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            String local = localName(child);
            switch (local) {
                case "t":
                    sb.append(child.getTextContent());
                    break;
                case "tab":
                    sb.append(' ');
                    break;
                case "br":
                case "cr":
                    sb.append('\n');
                    break;
                case "pPr":
                case "rPr":
                case "instrText":
                case "delText":
                    // خصائص أو تعليمات حقول أو نص محذوف: لا تُعرض.
                    break;
                default:
                    appendWordText(child, sb);
                    break;
            }
        }
    }

    // ------------------------------------------------------------------ XLSX

    public static List<Sheet> parseXlsx(InputStream in) throws IOException {
        Map<String, byte[]> entries = readZip(in);
        byte[] workbookBytes = entries.get("xl/workbook.xml");
        if (workbookBytes == null) {
            throw new IOException("الملف ليس جدول بيانات صالحاً (لا يوجد xl/workbook.xml).");
        }

        List<String> shared = new ArrayList<>();
        byte[] sharedBytes = entries.get("xl/sharedStrings.xml");
        if (sharedBytes != null) {
            Document sharedDoc = parseXml(sharedBytes, "النصوص المشتركة");
            List<Element> items = new ArrayList<>();
            collectByLocalName(sharedDoc.getDocumentElement(), "si", items);
            for (Element si : items) shared.add(concatTextNodes(si));
        }

        Map<String, String> rels = new LinkedHashMap<>();
        byte[] relsBytes = entries.get("xl/_rels/workbook.xml.rels");
        if (relsBytes != null) {
            try {
                rels = parseRels(relsBytes);
            } catch (IOException ignored) {
                // سنحاول المسارات الافتراضية بعدها.
            }
        }

        Document workbook = parseXml(workbookBytes, "المصنف");
        List<Element> sheetEls = new ArrayList<>();
        collectByLocalName(workbook.getDocumentElement(), "sheet", sheetEls);
        if (sheetEls.isEmpty()) {
            throw new IOException("الملف ليس جدول بيانات صالحاً (لا توجد أوراق).");
        }

        List<Sheet> sheets = new ArrayList<>();
        for (int i = 0; i < sheetEls.size(); i++) {
            Element sheetEl = sheetEls.get(i);
            Sheet sheet = new Sheet();
            sheet.name = sheetEl.getAttribute("name");
            if (sheet.name == null || sheet.name.isEmpty()) sheet.name = "ورقة " + (i + 1);

            String rid = sheetEl.getAttributeNS(REL_NS, "id");
            if (rid == null || rid.isEmpty()) {
                NamedNodeMap attrs = sheetEl.getAttributes();
                for (int a = 0; a < attrs.getLength(); a++) {
                    Attr attr = (Attr) attrs.item(a);
                    if ("id".equals(localName(attr))
                            && REL_NS.equals(attr.getNamespaceURI())) {
                        rid = attr.getValue();
                    }
                }
            }

            byte[] sheetBytes = null;
            String target = rid != null ? rels.get(rid) : null;
            if (target != null) {
                sheetBytes = entries.get(resolvePath("xl", target));
            }
            if (sheetBytes == null) {
                sheetBytes = entries.get("xl/worksheets/sheet" + (i + 1) + ".xml");
            }
            if (sheetBytes != null) {
                sheet.rows = parseSheetRows(sheetBytes, shared, sheet.name);
            }
            sheets.add(sheet);
        }
        return sheets;
    }

    private static List<List<String>> parseSheetRows(byte[] sheetBytes, List<String> shared,
                                                     String sheetName) throws IOException {
        Document doc = parseXml(sheetBytes, "الورقة «" + sheetName + "»");
        List<Element> rowEls = new ArrayList<>();
        collectByLocalName(doc.getDocumentElement(), "row", rowEls);

        List<List<String>> rows = new ArrayList<>();
        for (Element rowEl : rowEls) {
            int rowIndex = rows.size();
            String rAttr = rowEl.getAttribute("r");
            if (rAttr != null && !rAttr.isEmpty()) {
                try {
                    rowIndex = Math.max(0, Integer.parseInt(rAttr.trim()) - 1);
                } catch (NumberFormatException ignored) {
                    // نبقي الترتيب التسلسلي.
                }
            }
            while (rows.size() <= rowIndex) rows.add(new ArrayList<>());

            List<String> row = new ArrayList<>();
            int nextCol = 0;
            for (Element c : directChildren(rowEl, "c")) {
                int col = columnOf(c.getAttribute("r"), nextCol);
                while (row.size() <= col) row.add("");
                row.set(col, cellValue(c, shared));
                nextCol = col + 1;
            }
            rows.set(rowIndex, row);
        }

        // حذف الصفوف الفارغة تماماً في النهاية.
        while (!rows.isEmpty()) {
            List<String> last = rows.get(rows.size() - 1);
            boolean empty = true;
            for (String v : last) {
                if (v != null && !v.trim().isEmpty()) {
                    empty = false;
                    break;
                }
            }
            if (!empty) break;
            rows.remove(rows.size() - 1);
        }
        return rows;
    }

    private static String cellValue(Element c, List<String> shared) {
        String type = c.getAttribute("t");
        if ("inlineStr".equals(type)) {
            Element is = firstDirectChild(c, "is");
            return is != null ? concatTextNodes(is) : "";
        }
        Element v = firstDirectChild(c, "v");
        String raw = v != null ? v.getTextContent() : "";
        if (raw == null) raw = "";
        raw = raw.trim();
        switch (type == null ? "" : type) {
            case "s":
                try {
                    int idx = Integer.parseInt(raw);
                    return (idx >= 0 && idx < shared.size()) ? shared.get(idx) : "";
                } catch (NumberFormatException e) {
                    return "";
                }
            case "str":
            case "e":
                return raw;
            case "b":
                return "1".equals(raw) ? "TRUE" : "FALSE";
            default:
                return trimTrailingDotZero(raw);
        }
    }

    /** "42.0" تصبح "42"، والأعداد العشرية الحقيقية تبقى كما هي. */
    private static String trimTrailingDotZero(String raw) {
        if (raw.matches("-?\\d+\\.0+")) {
            return raw.substring(0, raw.indexOf('.'));
        }
        return raw;
    }

    /** عمود الخلية من مرجع مثل B3 (صفر-الأساس)، أو التسلسلي عند غيابه. */
    private static int columnOf(String ref, int fallback) {
        if (ref == null || ref.isEmpty()) return fallback;
        int col = 0;
        boolean any = false;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (ch >= 'A' && ch <= 'Z') {
                col = col * 26 + (ch - 'A' + 1);
                any = true;
            } else if (ch >= 'a' && ch <= 'z') {
                col = col * 26 + (ch - 'a' + 1);
                any = true;
            } else {
                break;
            }
        }
        return any ? col - 1 : fallback;
    }

    // ------------------------------------------------------------- أدوات عامة

    /** قراءة كل إدخالات zip في خريطة اسم→بايتات مع حدود حجم وعدد. */
    private static Map<String, byte[]> readZip(InputStream in) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry entry;
            byte[] buffer = new byte[8192];
            while ((entry = zip.getNextEntry()) != null) {
                if (entries.size() >= MAX_ENTRIES) {
                    throw new IOException("الملف كبير جداً (عدد الملفات الداخلية تجاوز الحد).");
                }
                String name = entry.getName().replace('\\', '/');
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                long entryBytes = 0;
                int read;
                while ((read = zip.read(buffer)) != -1) {
                    entryBytes += read;
                    total += read;
                    if (entryBytes > MAX_ENTRY_BYTES) {
                        throw new IOException("الملف كبير جداً (جزء داخلي تجاوز 32 ميغابايت).");
                    }
                    if (total > MAX_TOTAL_BYTES) {
                        throw new IOException("الملف كبير جداً (الحجم الكلي تجاوز الحد المسموح).");
                    }
                    out.write(buffer, 0, read);
                }
                if (!entry.isDirectory()) entries.put(name, out.toByteArray());
                zip.closeEntry();
            }
        }
        if (entries.isEmpty()) {
            throw new IOException("الملف ليس ملف Office صالحاً (لا يمكن قراءته كأرشيف).");
        }
        return entries;
    }

    /** تحليل XML مع تعطيل DTD والكيانات الخارجية للأمان. */
    private static Document parseXml(byte[] bytes, String what) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            setFeatureQuietly(factory,
                    "http://apache.org/xml/features/disallow-doctype-decl", true);
            setFeatureQuietly(factory,
                    "http://xml.org/sax/features/external-general-entities", false);
            setFeatureQuietly(factory,
                    "http://xml.org/sax/features/external-parameter-entities", false);
            setFeatureQuietly(factory,
                    "http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.parse(new ByteArrayInputStream(bytes));
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("تعذّرت قراءة " + what + " داخل الملف.", e);
        }
    }

    private static void setFeatureQuietly(DocumentBuilderFactory factory,
                                          String feature, boolean value) {
        try {
            factory.setFeature(feature, value);
        } catch (Exception ignored) {
            // بعض محللات أندرويد لا تدعم كل خاصية؛ الباقي يكفي عملياً.
        }
    }

    /** ملف علاقات .rels: خريطة Id → Target (تُستبعد الأهداف الخارجية). */
    private static Map<String, String> parseRels(byte[] bytes) throws IOException {
        Document doc = parseXml(bytes, "العلاقات");
        Map<String, String> rels = new LinkedHashMap<>();
        List<Element> relEls = new ArrayList<>();
        collectByLocalName(doc.getDocumentElement(), "Relationship", relEls);
        for (Element rel : relEls) {
            String id = rel.getAttribute("Id");
            String target = rel.getAttribute("Target");
            String mode = rel.getAttribute("TargetMode");
            if (id != null && !id.isEmpty() && target != null && !target.isEmpty()
                    && !"External".equals(mode)) {
                rels.put(id, target);
            }
        }
        return rels;
    }

    /** حلّ مسار نسبي (مثل ../media/image1.png) مقابل مجلد الأساس داخل الأرشيف. */
    private static String resolvePath(String baseDir, String target) {
        String combined;
        if (target.startsWith("/")) {
            combined = target.substring(1);
        } else {
            combined = baseDir + "/" + target;
        }
        List<String> parts = new ArrayList<>();
        for (String part : combined.split("/")) {
            if (part.isEmpty() || ".".equals(part)) continue;
            if ("..".equals(part)) {
                if (!parts.isEmpty()) parts.remove(parts.size() - 1);
            } else {
                parts.add(part);
            }
        }
        return String.join("/", parts);
    }

    private static String localName(Node node) {
        String local = node.getLocalName();
        if (local != null) return local;
        String name = node.getNodeName();
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    private static void collectByLocalName(Node node, String local, List<Element> out) {
        if (node == null) return;
        if (node.getNodeType() == Node.ELEMENT_NODE && local.equals(localName(node))) {
            out.add((Element) node);
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            collectByLocalName(children.item(i), local, out);
        }
    }

    private static Element firstByLocalName(Node node, String local) {
        List<Element> found = new ArrayList<>();
        collectByLocalName(node, local, found);
        return found.isEmpty() ? null : found.get(0);
    }

    private static List<Element> directChildren(Element parent, String local) {
        List<Element> out = new ArrayList<>();
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() == Node.ELEMENT_NODE
                    && local.equals(localName(child))) {
                out.add((Element) child);
            }
        }
        return out;
    }

    private static Element firstDirectChild(Element parent, String local) {
        List<Element> found = directChildren(parent, local);
        return found.isEmpty() ? null : found.get(0);
    }

    /** تجميع نص كل عناصر t المتحدرة (مع تخطي النطق الصوتي rPh في Excel). */
    private static String concatTextNodes(Node node) {
        StringBuilder sb = new StringBuilder();
        appendDescendantText(node, "t", sb);
        return sb.toString();
    }

    private static void appendDescendantText(Node node, String local, StringBuilder sb) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child.getNodeType() != Node.ELEMENT_NODE) continue;
            String childLocal = localName(child);
            if ("rPh".equals(childLocal)) continue;
            if (local.equals(childLocal)) {
                sb.append(child.getTextContent());
            } else {
                appendDescendantText(child, local, sb);
            }
        }
    }
}
