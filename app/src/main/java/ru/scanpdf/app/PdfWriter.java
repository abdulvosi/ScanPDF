package ru.scanpdf.app;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Собирает PDF из снимков JPEG без сторонних библиотек.
 *
 * JPEG вкладывается в файл как есть (фильтр DCTDecode), поэтому PDF почти не больше самих снимков.
 * Стандартный android.graphics.pdf.PdfDocument хранит картинки без потерь, и файлы получаются
 * в несколько раз тяжелее.
 *
 * Номера объектов: 1 - каталог, 2 - список страниц, дальше по три объекта на страницу:
 * страница, команды рисования, картинка.
 */
final class PdfWriter {

    /** Размер листа A4 в пунктах (1 пункт = 1/72 дюйма). */
    static final int A4_SHORT = 595;
    static final int A4_LONG = 842;

    static final class Page {
        final byte[] jpeg;
        final int width;
        final int height;

        Page(byte[] jpeg, int width, int height) {
            this.jpeg = jpeg;
            this.width = width;
            this.height = height;
        }
    }

    /** Откуда брать страницы: по одной, чтобы не держать все снимки в памяти сразу. */
    interface PageSource {
        Page get(int index) throws IOException;
    }

    private final OutputStream out;
    private final List<Long> offsets = new ArrayList<>();
    private long position;

    private PdfWriter(OutputStream out) {
        this.out = out;
    }

    static void write(int pageCount, PageSource source, OutputStream out) throws IOException {
        if (pageCount < 1) throw new IllegalArgumentException("В документе нет страниц");
        new PdfWriter(out).writeAll(pageCount, source);
    }

    private void writeAll(int pageCount, PageSource source) throws IOException {
        // Байты больше 127 во второй строке подсказывают программам, что файл двоичный.
        put("%PDF-1.4\n%");
        put(new byte[]{(byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});

        object("<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pageCount; i++) kids.append(3 + i * 3).append(" 0 R ");
        object("<< /Type /Pages /Count " + pageCount + " /Kids [ " + kids + "] >>");

        for (int i = 0; i < pageCount; i++) writePage(3 + i * 3, source.get(i));

        long xref = position;
        put("xref\n0 " + (offsets.size() + 1) + "\n0000000000 65535 f \n");
        for (long offset : offsets) put(String.format(Locale.ROOT, "%010d 00000 n \n", offset));
        put("trailer\n<< /Size " + (offsets.size() + 1) + " /Root 1 0 R >>\nstartxref\n" + xref + "\n%%EOF\n");
        out.flush();
    }

    private void writePage(int id, Page page) throws IOException {
        boolean landscape = page.width > page.height;
        int sheetWidth = landscape ? A4_LONG : A4_SHORT;
        int sheetHeight = landscape ? A4_SHORT : A4_LONG;

        // Вписываем снимок в лист целиком и ставим по центру.
        double scale = Math.min((double) sheetWidth / page.width, (double) sheetHeight / page.height);
        double width = page.width * scale;
        double height = page.height * scale;
        String draw = String.format(Locale.ROOT, "q %.2f 0 0 %.2f %.2f %.2f cm /Im0 Do Q",
                width, height, (sheetWidth - width) / 2, (sheetHeight - height) / 2);

        object("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + sheetWidth + " " + sheetHeight + "]"
                + " /Resources << /XObject << /Im0 " + (id + 2) + " 0 R >> >>"
                + " /Contents " + (id + 1) + " 0 R >>");
        stream("<< /Length " + draw.length() + " >>", draw.getBytes(StandardCharsets.US_ASCII));
        stream("<< /Type /XObject /Subtype /Image /Width " + page.width + " /Height " + page.height
                + " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode"
                + " /Length " + page.jpeg.length + " >>", page.jpeg);
    }

    private void object(String body) throws IOException {
        begin();
        put(body + "\nendobj\n");
    }

    private void stream(String header, byte[] data) throws IOException {
        begin();
        put(header + "\nstream\n");
        put(data);
        put("\nendstream\nendobj\n");
    }

    /** Запоминает место объекта: из этих чисел в конце файла строится таблица xref. */
    private void begin() throws IOException {
        offsets.add(position);
        put(offsets.size() + " 0 obj\n");
    }

    private void put(String text) throws IOException {
        put(text.getBytes(StandardCharsets.US_ASCII));
    }

    private void put(byte[] data) throws IOException {
        out.write(data);
        position += data.length;
    }
}
