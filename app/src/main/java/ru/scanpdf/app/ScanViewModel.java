package ru.scanpdf.app;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Работает с документами в фоне и переживает поворот экрана. */
public final class ScanViewModel extends AndroidViewModel {

    /** Сообщение для пользователя; created заполнен, если только что создан новый документ. */
    static final class Event {
        final int text;
        final File created;

        Event(int text, File created) {
            this.text = text;
            this.created = created;
        }
    }

    private interface Task {
        Event run() throws Exception;
    }

    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private final DocumentStore store;
    private final MutableLiveData<List<ScanDocument>> documents = new MutableLiveData<>();
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Event> event = new MutableLiveData<>();

    /** Документ, для которого сейчас выбирают место сохранения. */
    File pendingExport;

    public ScanViewModel(@NonNull Application app) {
        super(app);
        store = new DocumentStore(new File(app.getFilesDir(), "scans"));
        disk.execute(() -> documents.postValue(store.list()));
    }

    LiveData<List<ScanDocument>> documents() {
        return documents;
    }

    LiveData<Boolean> busy() {
        return busy;
    }

    LiveData<Event> event() {
        return event;
    }

    void eventShown() {
        event.setValue(null);
    }

    void create(List<Uri> images) {
        String name = "Скан " + new SimpleDateFormat("dd.MM.yyyy HH-mm", Locale.ROOT).format(new Date());
        run(R.string.error_create, () -> new Event(R.string.saved,
                store.create(getApplication().getContentResolver(), images, name)));
    }

    void rename(File file, String name) {
        run(R.string.error_rename, () -> {
            store.rename(file, name);
            return null;
        });
    }

    void delete(File file) {
        run(R.string.error_delete, () -> {
            store.delete(file);
            return new Event(R.string.deleted, null);
        });
    }

    void export(File file, Uri target) {
        run(R.string.error_export, () -> {
            store.export(getApplication().getContentResolver(), file, target);
            return new Event(R.string.exported, null);
        });
    }

    private void run(int errorText, Task task) {
        busy.setValue(true);
        disk.execute(() -> {
            Event result;
            try {
                result = task.run();
            } catch (Exception | OutOfMemoryError e) {
                android.util.Log.e("ScanPDF", "Ошибка операции", e);
                result = new Event(errorText, null);
            }
            documents.postValue(store.list());
            busy.postValue(false);
            if (result != null) event.postValue(result);
        });
    }

    @Override
    protected void onCleared() {
        disk.shutdown();
    }

    static List<ScanDocument> filter(List<ScanDocument> all, String query) {
        if (all == null) return Collections.emptyList();
        String text = query.trim().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) return all;
        List<ScanDocument> found = new java.util.ArrayList<>();
        for (ScanDocument d : all) if (d.name.toLowerCase(Locale.ROOT).contains(text)) found.add(d);
        return found;
    }
}
