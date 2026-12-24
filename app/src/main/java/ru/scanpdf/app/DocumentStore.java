package ru.scanpdf.app;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** Хранит PDF в личной папке приложения. Все методы работают с диском: вызывать не из главного потока. */
final class DocumentStore {
    static final String EXTENSION = ".pdf";
    private static final int MAX_NAME = 80;
    /** Длинная сторона снимка: около 200 точек на дюйм для A4, мелкий текст остаётся чётким. */
    private static final int MAX_SIDE = 2300;
    private static final int JPEG_QUALITY = 82;

    private final File folder;

    DocumentStore(File folder) {
        this.folder = folder;
    }

    List<ScanDocument> list() {
        List<ScanDocument> result = new ArrayList<>();
        File[] files = folder.listFiles((dir, name) -> name.endsWith(EXTENSION));
        if (files == null) return result;
        for (File file : files) result.add(new ScanDocument(file, countPages(file)));
        result.sort((a, b) -> Long.compare(b.modified, a.modified));
        return result;
    }

    /** Создаёт PDF из снимков. Пишет во временный файл, чтобы при сбое не остался испорченный документ. */
    File create(ContentResolver resolver, List<Uri> images, String name) throws IOException {
        Files.createDirectories(folder.toPath());
        File temp = File.createTempFile("scan", ".tmp", folder);
        try {
            try (OutputStream out = new BufferedOutputStream(new FileOutputStream(temp))) {
                PdfWriter.write(images.size(), i -> readPage(resolver, images.get(i)), out);
            }
            File target = freeFile(cleanName(name));
            Files.move(temp.toPath(), target.toPath());
            return target;
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    File rename(File file, String newName) throws IOException {
        String clean = cleanName(newName);
        if (clean.isEmpty() || file.getName().equals(clean + EXTENSION)) return file;
        File target = freeFile(clean);
        Files.move(file.toPath(), target.toPath());
        return target;
    }

    void delete(File file) throws IOException {
        Files.deleteIfExists(file.toPath());
    }

    void export(ContentResolver resolver, File file, Uri target) throws IOException {
        try (OutputStream out = resolver.openOutputStream(target, "wt")) {
            if (out == null) throw new IOException("Не удалось открыть выбранное место");
            Files.copy(file.toPath(), out);
        }
    }

    /** Картинка первой страницы для списка или null, если файл не читается. */
    static Bitmap thumbnail(File file, int width) {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd);
             PdfRenderer.Page page = renderer.openPage(0)) {
            Bitmap bitmap = Bitmap.createBitmap(width, width * page.getHeight() / page.getWidth(), Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return bitmap;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Убирает из имени символы, недопустимые в файлах Windows и Android. */
    static String cleanName(String name) {
        String clean = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() > MAX_NAME) clean = clean.substring(0, MAX_NAME).trim();
        // Точка в начале сделала бы файл скрытым.
        return clean.replaceAll("^\\.+", "").trim();
    }

    private File freeFile(String name) {
        File file = new File(folder, name + EXTENSION);
        for (int i = 2; file.exists(); i++) file = new File(folder, name + " (" + i + ")" + EXTENSION);
        return file;
    }

    private static int countPages(File file) {
        try (ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(fd)) {
            return renderer.getPageCount();
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    private static PdfWriter.Page readPage(ContentResolver resolver, Uri uri) throws IOException {
        // ImageDecoder сам учитывает поворот, записанный камерой в снимок.
        Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri), (decoder, info, src) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            int longest = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
            if (longest > MAX_SIDE) {
                float scale = (float) MAX_SIDE / longest;
                decoder.setTargetSize(Math.max(1, Math.round(info.getSize().getWidth() * scale)),
                        Math.max(1, Math.round(info.getSize().getHeight() * scale)));
            }
        });
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        try {
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, jpeg);
            return new PdfWriter.Page(jpeg.toByteArray(), bitmap.getWidth(), bitmap.getHeight());
        } finally {
            bitmap.recycle();
        }
    }
}
