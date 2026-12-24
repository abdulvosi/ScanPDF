package ru.scanpdf.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PdfWriterTest {

    private static String pdf(PdfWriter.Page... pages) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfWriter.write(pages.length, i -> pages[i], out);
        // ISO_8859_1: один байт - один символ, поэтому позиции в строке равны позициям в файле.
        return new String(out.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    @Test
    public void xrefPointsAtEveryObject() throws Exception {
        String pdf = pdf(new PdfWriter.Page(new byte[]{1, 2, (byte) 200}, 100, 200),
                new PdfWriter.Page(new byte[]{4, 5}, 300, 200));
        int xref = Integer.parseInt(pdf.replaceAll("(?s).*startxref\n(\\d+)\n%%EOF\n", "$1"));
        assertTrue(pdf.startsWith("xref\n0 9\n", xref));
        Matcher row = Pattern.compile("(\\d{10}) 00000 n ").matcher(pdf);
        int id = 0;
        while (row.find()) {
            id++;
            assertTrue("объект " + id, pdf.startsWith(id + " 0 obj\n", Integer.parseInt(row.group(1))));
        }
        assertEquals(8, id);
    }

    @Test
    public void wideImageGetsLandscapeSheetAndIsCentered() throws Exception {
        String wide = pdf(new PdfWriter.Page(new byte[]{1}, 400, 200));
        assertTrue(wide.contains("/MediaBox [0 0 842 595]"));
        assertTrue(wide.contains("q 842.00 0 0 421.00 0.00 87.00 cm"));
        assertTrue(pdf(new PdfWriter.Page(new byte[]{1}, 200, 400)).contains("/MediaBox [0 0 595 842]"));
    }

    @Test
    public void emptyDocumentIsRejected() {
        assertThrows(IllegalArgumentException.class, PdfWriterTest::pdf);
    }

    @Test
    public void namesAreSafeForFiles() {
        assertEquals("Лаба 1 сети", DocumentStore.cleanName("  Лаба/1:  сети?? "));
        assertEquals("etc", DocumentStore.cleanName("../etc"));
        assertEquals("", DocumentStore.cleanName("..."));
        assertEquals(80, DocumentStore.cleanName("я".repeat(200)).length());
    }
}
