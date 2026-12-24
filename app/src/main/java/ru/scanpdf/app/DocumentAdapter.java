package ru.scanpdf.app;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.util.LruCache;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import ru.scanpdf.app.databinding.ItemDocumentBinding;

/** Карточки документов. Миниатюры рисуются в фоне и хранятся в памяти. */
final class DocumentAdapter extends ListAdapter<ScanDocument, DocumentAdapter.Holder> {

    interface Listener {
        void onOpen(ScanDocument document);

        void onMenu(ScanDocument document, View anchor);
    }

    private static final int THUMBNAIL_WIDTH = 180;

    private final Listener listener;
    private final ExecutorService drawing = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> thumbnails = new LruCache<>(60);

    DocumentAdapter(Listener listener) {
        super(new DiffUtil.ItemCallback<ScanDocument>() {
            @Override
            public boolean areItemsTheSame(@NonNull ScanDocument a, @NonNull ScanDocument b) {
                return a.file.equals(b.file);
            }

            @Override
            public boolean areContentsTheSame(@NonNull ScanDocument a, @NonNull ScanDocument b) {
                return a.key().equals(b.key());
            }
        });
        this.listener = listener;
    }

    void close() {
        drawing.shutdownNow();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        return new Holder(ItemDocumentBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        holder.bind(getItem(position));
    }

    final class Holder extends RecyclerView.ViewHolder {
        private final ItemDocumentBinding ui;
        private String shownKey;

        Holder(ItemDocumentBinding ui) {
            super(ui.getRoot());
            this.ui = ui;
        }

        void bind(ScanDocument document) {
            var context = ui.getRoot().getContext();
            ui.name.setText(document.name);
            ui.details.setText(context.getString(R.string.details, document.pages,
                    Formatter.formatShortFileSize(context, document.size),
                    DateFormat.format("dd.MM.yyyy", document.modified)));
            ui.getRoot().setOnClickListener(v -> listener.onOpen(document));
            ui.menu.setOnClickListener(v -> listener.onMenu(document, v));

            String key = document.key();
            shownKey = key;
            Bitmap ready = thumbnails.get(key);
            ui.thumbnail.setImageBitmap(ready);
            if (ready != null || drawing.isShutdown()) return;
            drawing.execute(() -> {
                Bitmap bitmap = DocumentStore.thumbnail(document.file, THUMBNAIL_WIDTH);
                if (bitmap == null) return;
                main.post(() -> {
                    thumbnails.put(key, bitmap);
                    // Пока рисовали, карточку могли занять другим документом.
                    if (key.equals(shownKey)) ui.thumbnail.setImageBitmap(bitmap);
                });
            });
        }
    }
}
