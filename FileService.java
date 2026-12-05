package com.technova;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Validates, stores and prepares user attachments. Images and PDFs are sent to Claude natively (vision and document
 * understanding); text, code and DOCX files are converted to text. Everything is scoped to the anonymous client id.
 */
@Service
public class FileService {
    public record Info(String id, String name, String kind, String mime, long size, boolean truncated) {}

    static final int MAX_IMAGE = 5_000_000, MAX_PDF = 8_000_000, MAX_DOCX = 8_000_000, MAX_TEXT_BYTES = 2_000_000;
    static final int MAX_CHARS = 60_000, MAX_PER_CLIENT = 60, KEEP_MESSAGES = 3;
    static final long KEEP_BYTES = 20_000_000L;
    static final String DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final Set<String> TEXT_EXT = Set.of("txt", "md", "markdown", "csv", "tsv", "json", "xml", "html", "htm", "css", "js",
            "jsx", "ts", "tsx", "java", "py", "c", "cpp", "h", "cs", "go", "rs", "rb", "php", "sql", "yml", "yaml", "toml", "ini",
            "log", "sh", "kt", "swift", "r");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final StoredFileRepo repo;

    public FileService(StoredFileRepo repo) { this.repo = repo; }

    /* ---------------- upload ---------------- */

    public Info upload(String clientId, String originalName, byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new IllegalArgumentException("The file is empty.");
        String name = cleanName(originalName);
        String kind = kindOf(name, bytes);
        if (kind == null) throw new IllegalArgumentException("Unsupported file type. Use images (PNG, JPEG, GIF, WebP), PDF, DOCX or text files.");
        if (repo.countByClientId(clientId) >= MAX_PER_CLIENT) throw new IllegalArgumentException("File limit reached. Remove some attachments first.");
        StoredFile f = new StoredFile();
        f.id = UUID.randomUUID().toString();
        f.clientId = clientId;
        f.name = name;
        f.sizeBytes = bytes.length;
        switch (kind) {
            case "image" -> {
                if (bytes.length > MAX_IMAGE) throw new IllegalArgumentException("Images can be up to 5 MB.");
                f.kind = "image";
                f.mime = imageMime(bytes);
                f.data = bytes;
            }
            case "pdf" -> {
                if (bytes.length > MAX_PDF) throw new IllegalArgumentException("PDF files can be up to 8 MB.");
                f.kind = "pdf";
                f.mime = "application/pdf";
                f.data = bytes;
            }
            case "docx" -> {
                if (bytes.length > MAX_DOCX) throw new IllegalArgumentException("DOCX files can be up to 8 MB.");
                f.kind = "text";
                f.mime = DOCX_MIME;
                applyText(f, extractDocx(bytes));
            }
            default -> {
                if (bytes.length > MAX_TEXT_BYTES) throw new IllegalArgumentException("Text files can be up to 2 MB.");
                f.kind = "text";
                f.mime = "text/plain";
                applyText(f, decodeText(bytes));
            }
        }
        repo.save(f);
        return new Info(f.id, f.name, f.kind, f.mime, f.sizeBytes, f.truncated);
    }

    private static void applyText(StoredFile f, String text) {
        if (text.isBlank()) throw new IllegalArgumentException("No readable text was found in this file.");
        f.truncated = text.length() > MAX_CHARS;
        f.text = f.truncated ? text.substring(0, MAX_CHARS) : text;
    }

    public void delete(String clientId, String id) { repo.deleteByIdAndClientId(id, clientId); }

    /* ---------------- using files in a conversation ---------------- */

    /**
     * Drops attachment ids the client does not own and keeps only the most recent file-bearing messages within a size budget,
     * so a long conversation never re-sends dozens of megabytes to the model.
     */
    public List<ClaudeService.Msg> prepare(String clientId, List<ClaudeService.Msg> msgs) {
        Set<String> all = new HashSet<>();
        for (ClaudeService.Msg m : msgs) all.addAll(m.fileIds());
        if (all.isEmpty() || clientId == null) return stripFiles(msgs);
        Map<String, Long> owned = new HashMap<>();
        for (StoredFileRepo.IdSize s : repo.sizesOf(clientId, all)) owned.put(s.getId(), s.getSizeBytes());
        ClaudeService.Msg[] out = new ClaudeService.Msg[msgs.size()];
        int kept = 0;
        long bytes = 0;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            ClaudeService.Msg m = msgs.get(i);
            List<String> ids = new ArrayList<>();
            long size = 0;
            for (String id : m.fileIds()) if (owned.containsKey(id)) { ids.add(id); size += owned.get(id); }
            if (!ids.isEmpty() && (kept >= KEEP_MESSAGES || bytes + size > KEEP_BYTES)) ids = List.of();
            if (!ids.isEmpty()) { kept++; bytes += size; }
            out[i] = new ClaudeService.Msg(m.role(), m.content(), ids);
        }
        return List.of(out);
    }

    private static List<ClaudeService.Msg> stripFiles(List<ClaudeService.Msg> msgs) {
        List<ClaudeService.Msg> out = new ArrayList<>();
        for (ClaudeService.Msg m : msgs) out.add(new ClaudeService.Msg(m.role(), m.content()));
        return out;
    }

    /** Content blocks for the Messages API: images and PDFs natively, text files as quoted text. */
    public List<ObjectNode> blocks(List<String> ids) {
        List<ObjectNode> out = new ArrayList<>();
        for (String id : ids) repo.findById(id).ifPresent(f -> out.add(toBlock(f)));
        return out;
    }

    private static ObjectNode toBlock(StoredFile f) {
        ObjectNode b = MAPPER.createObjectNode();
        if ("image".equals(f.kind) || "pdf".equals(f.kind)) {
            b.put("type", "image".equals(f.kind) ? "image" : "document");
            ObjectNode src = b.putObject("source");
            src.put("type", "base64");
            src.put("media_type", f.mime);
            src.put("data", Base64.getEncoder().encodeToString(f.data));
            if ("pdf".equals(f.kind)) b.put("title", f.name);
        } else {
            b.put("type", "text");
            b.put("text", "Attached file \"" + f.name + "\" (" + (f.truncated ? "first " + MAX_CHARS + " characters" : "complete") + "):\n\n" + f.text);
        }
        return b;
    }

    /* ---------------- pure helpers (unit tested) ---------------- */

    static String cleanName(String original) {
        String n = original == null ? "file" : original.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[^\\w.\\- ()]", "_").trim();
        if (n.isEmpty()) n = "file";
        return n.length() > 120 ? n.substring(n.length() - 120) : n;
    }

    static String extension(String name) {
        int i = name.lastIndexOf('.');
        return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.ROOT);
    }

    /** Decides the kind from the file's real bytes (not the client-supplied type). Returns null if unsupported. */
    static String kindOf(String name, byte[] b) {
        if (imageMime(b) != null) return "image";
        if (b.length > 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') return "pdf";
        String ext = extension(name);
        if ("docx".equals(ext) && b.length > 4 && b[0] == 'P' && b[1] == 'K') return "docx";
        if (TEXT_EXT.contains(ext) && !hasNul(b)) return "text";
        return null;
    }

    static String imageMime(byte[] b) {
        if (b.length > 8 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
        if (b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (b.length > 6 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8') return "image/gif";
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
        return null;
    }

    private static boolean hasNul(byte[] b) {
        for (int i = 0; i < Math.min(b.length, 8000); i++) if (b[i] == 0) return true;
        return false;
    }

    static String decodeText(byte[] b) {
        String s = new String(b, StandardCharsets.UTF_8);
        return s.startsWith("\uFEFF") ? s.substring(1) : s;
    }

    static String extractDocx(byte[] bytes) {
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry e;
            while ((e = zin.getNextEntry()) != null) {
                if ("word/document.xml".equals(e.getName())) return docxText(readLimited(zin, 8_000_000));
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Could not read this DOCX file.");
        }
        throw new IllegalArgumentException("This DOCX file has no readable text.");
    }

    private static byte[] readLimited(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > max) throw new IllegalArgumentException("This file is too large to read.");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String docxText(byte[] xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // no XXE
        f.setXIncludeAware(false);
        f.setExpandEntityReferences(false);
        f.setNamespaceAware(true);
        Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        StringBuilder sb = new StringBuilder();
        NodeList paragraphs = doc.getElementsByTagNameNS("*", "p");
        for (int i = 0; i < paragraphs.getLength(); i++) {
            NodeList runs = ((Element) paragraphs.item(i)).getElementsByTagNameNS("*", "t");
            for (int j = 0; j < runs.getLength(); j++) sb.append(runs.item(j).getTextContent());
            sb.append('\n');
        }
        return sb.toString().trim();
    }

    public static String newId() { return UUID.randomUUID().toString(); }
}
