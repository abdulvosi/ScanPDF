package ru.scanpdf.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;

/** Проверяет PDF настоящим просмотрщиком Android (PdfRenderer). */
@RunWith(AndroidJUnit4.class)
public class DocumentStoreTest {
    private Context context;
    private File folder;
    private DocumentStore store;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        folder = new File(context.getCacheDir(), "test-scans");
        store = new DocumentStore(folder);
    }

    @After
    public void tearDown() {
        File[] files = folder.listFiles();
        if (files != null) for (File file : files) assertTrue(file.delete());
    }

    private Uri image(String name, int width, int height, int color) throws IOException {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        File file = new File(context.getCacheDir(), name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out);
        }
        return Uri.fromFile(file);
    }

    @Test
    public void createsReadablePdfWithRightColors() throws Exception {
        File file = store.create(context.getContentResolver(), Arrays.asList(
                image("a.jpg", 3000, 4200, Color.RED), image("b.jpg", 800, 500, Color.BLUE)), "Лаба 1");
        assertEquals("Лаба 1.pdf", file.getName());
        ScanDocument document = store.list().get(0);
        assertEquals(2, document.pages);
        Bitmap thumbnail = DocumentStore.thumbnail(file, 120);
        assertNotNull(thumbnail);
        int center = thumbnail.getPixel(60, thumbnail.getHeight() / 2);
        assertTrue(Color.red(center) > 230 && Color.green(center) < 30 && Color.blue(center) < 30);
    }

    @Test
    public void sameNameDoesNotOverwrite() throws Exception {
        Uri page = image("a.jpg", 100, 140, Color.GRAY);
        store.create(context.getContentResolver(), Collections.singletonList(page), "Скан");
        File second = store.create(context.getContentResolver(), Collections.singletonList(page), "Скан");
        assertEquals("Скан (2).pdf", second.getName());
        assertEquals("Конспект.pdf", store.rename(second, "Конспект").getName());
        assertEquals(2, store.list().size());
    }

    @Test
    public void brokenImageLeavesNoFiles() {
        Uri missing = Uri.fromFile(new File(context.getCacheDir(), "missing.jpg"));
        assertThrows(IOException.class, () ->
                store.create(context.getContentResolver(), Collections.singletonList(missing), "Скан"));
        assertFalse(folder.listFiles().length > 0);
    }
}
