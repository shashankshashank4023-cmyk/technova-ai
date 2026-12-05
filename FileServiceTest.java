package com.technova;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class FileServiceTest {
    private static byte[] bytes(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) b[i] = (byte) v[i];
        return b;
    }

    @Test
    void detectsKindsFromRealBytes() {
        assertEquals("image", FileService.kindOf("a.png", bytes(0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0)));
        assertEquals("image", FileService.kindOf("renamed.txt", bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0)));
        assertEquals("pdf", FileService.kindOf("doc.pdf", "%PDF-1.7 rest".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("text", FileService.kindOf("notes.md", "# hello".getBytes(StandardCharsets.UTF_8)));
        assertEquals("text", FileService.kindOf("Main.java", "class A {}".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void rejectsUnsupportedOrDisguisedFiles() {
        assertNull(FileService.kindOf("tool.exe", bytes('M', 'Z', 0, 0, 0, 0)));
        assertNull(FileService.kindOf("fake.txt", bytes('a', 0, 'b', 0, 'c')));      // binary content with a text name
        assertNull(FileService.kindOf("page.pdf", "not really a pdf".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test
    void cleansFileNames() {
        assertEquals("passwd", FileService.cleanName("../../etc/passwd"));
        assertEquals("my_file_.txt", FileService.cleanName("my<file>.txt"));
        assertEquals("file", FileService.cleanName("   "));
    }

    @Test
    void stripsByteOrderMark() {
        assertEquals("hi", FileService.decodeText("\uFEFFhi".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void extractsTextFromDocx() throws Exception {
        String xml = "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"
                + "<w:p><w:r><w:t>Hello</w:t></w:r><w:r><w:t> there</w:t></w:r></w:p>"
                + "<w:p><w:r><w:t>Second line</w:t></w:r></w:p></w:body></w:document>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("word/document.xml"));
            z.write(xml.getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        assertEquals("Hello there\nSecond line", FileService.extractDocx(out.toByteArray()));
    }

    @Test
    void rejectsDocxWithoutDocumentXml() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("other.txt"));
            z.write(1);
            z.closeEntry();
        }
        assertThrows(IllegalArgumentException.class, () -> FileService.extractDocx(out.toByteArray()));
    }

    @Test
    void messageDropsMalformedFileIds() {
        ClaudeService.Msg m = new ClaudeService.Msg("user", "hi", java.util.Arrays.asList("not-an-id", null, "123e4567-e89b-12d3-a456-426614174000"));
        assertEquals(1, m.fileIds().size());
    }
}
