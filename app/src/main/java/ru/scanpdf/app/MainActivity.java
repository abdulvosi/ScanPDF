package ru.scanpdf.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.activity.EdgeToEdge;
import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import ru.scanpdf.app.databinding.ActivityMainBinding;

public class MainActivity extends AppCompatActivity implements DocumentAdapter.Listener {
    private static final int MAX_PAGES = 50;

    private ActivityMainBinding ui;
    private ScanViewModel model;
    private DocumentAdapter adapter;

    private final ActivityResultLauncher<IntentSenderRequest> scanner =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), this::onScanned);

    private final ActivityResultLauncher<PickVisualMediaRequest> gallery =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(MAX_PAGES), images -> {
                if (!images.isEmpty()) model.create(images);
            });

    private final ActivityResultLauncher<String> exporter =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/pdf"), target -> {
                if (target != null && model.pendingExport != null) model.export(model.pendingExport, target);
                model.pendingExport = null;
            });

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        EdgeToEdge.enable(this);
        ui = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(ui.getRoot());
        ViewCompat.setOnApplyWindowInsetsListener(ui.getRoot(), (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        model = new ViewModelProvider(this).get(ScanViewModel.class);
        adapter = new DocumentAdapter(this);
        ui.list.setLayoutManager(new LinearLayoutManager(this));
        ui.list.setAdapter(adapter);

        ui.scan.setOnClickListener(v -> startScan());
        ui.toolbar.setOnMenuItemClickListener(item -> {
            pickFromGallery();
            return true;
        });
        ui.search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                showDocuments();
            }
        });

        model.documents().observe(this, list -> showDocuments());
        model.busy().observe(this, busy -> {
            ui.progress.setVisibility(busy ? View.VISIBLE : View.GONE);
            ui.scan.setEnabled(!busy);
        });
        model.event().observe(this, this::showEvent);
    }

    @Override
    protected void onDestroy() {
        adapter.close();
        super.onDestroy();
    }

    // --- создание документа

    private void startScan() {
        GmsDocumentScannerOptions options = new GmsDocumentScannerOptions.Builder()
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setGalleryImportAllowed(true)
                .setPageLimit(MAX_PAGES)
                .build();
        GmsDocumentScanning.getClient(options).getStartScanIntent(this)
                .addOnSuccessListener(this, sender -> scanner.launch(new IntentSenderRequest.Builder(sender).build()))
                .addOnFailureListener(this, error -> {
                    android.util.Log.e("ScanPDF", "Сканер не запустился", error);
                    new MaterialAlertDialogBuilder(this)
                            .setTitle(R.string.scanner_unavailable)
                            .setMessage(R.string.scanner_unavailable_text)
                            .setPositiveButton(R.string.from_gallery, (d, w) -> pickFromGallery())
                            .setNegativeButton(R.string.cancel, null)
                            .show();
                });
    }

    private void onScanned(ActivityResult result) {
        GmsDocumentScanningResult scan = GmsDocumentScanningResult.fromActivityResultIntent(result.getData());
        if (result.getResultCode() != RESULT_OK || scan == null || scan.getPages() == null) return;
        List<Uri> images = new ArrayList<>();
        for (GmsDocumentScanningResult.Page page : scan.getPages()) images.add(page.getImageUri());
        if (!images.isEmpty()) model.create(images);
    }

    private void pickFromGallery() {
        gallery.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
    }

    // --- список

    private void showDocuments() {
        List<ScanDocument> all = model.documents().getValue();
        if (all == null) return;
        List<ScanDocument> found = ScanViewModel.filter(all, ui.search.getText().toString());
        adapter.submitList(found);
        ui.empty.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
        ui.empty.setText(all.isEmpty() ? R.string.empty : R.string.nothing_found);
        ui.searchBox.setVisibility(all.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void showEvent(ScanViewModel.Event event) {
        if (event == null) return;
        Snackbar bar = Snackbar.make(ui.getRoot(), event.text, Snackbar.LENGTH_LONG).setAnchorView(ui.scan);
        if (event.created != null) bar.setAction(R.string.rename, v -> askName(event.created));
        bar.show();
        model.eventShown();
    }

    // --- действия с документом

    @Override
    public void onOpen(ScanDocument document) {
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uriOf(document.file), "application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Snackbar.make(ui.getRoot(), R.string.no_viewer, Snackbar.LENGTH_LONG).setAnchorView(ui.scan).show();
        }
    }

    @Override
    public void onMenu(ScanDocument document, View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.inflate(R.menu.document);
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.share) share(document.file);
            else if (id == R.id.rename) askName(document.file);
            else if (id == R.id.export) {
                model.pendingExport = document.file;
                exporter.launch(document.file.getName());
            } else if (id == R.id.delete) confirmDelete(document);
            return true;
        });
        menu.show();
    }

    private void share(File file) {
        Uri uri = uriOf(file);
        Intent intent = new Intent(Intent.ACTION_SEND).setType("application/pdf")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(android.content.ClipData.newRawUri(null, uri));
        startActivity(Intent.createChooser(intent, getString(R.string.share)));
    }

    private void askName(File file) {
        EditText input = new EditText(this);
        String name = file.getName();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setText(name.substring(0, name.length() - DocumentStore.EXTENSION.length()));
        input.selectAll();
        FrameLayout box = new FrameLayout(this);
        int side = Math.round(20 * getResources().getDisplayMetrics().density);
        box.setPadding(side, side / 2, side, 0);
        box.addView(input);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.rename)
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> model.rename(file, input.getText().toString()))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void confirmDelete(ScanDocument document) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_question)
                .setMessage(document.name)
                .setPositiveButton(R.string.delete, (d, w) -> model.delete(document.file))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private Uri uriOf(File file) {
        return FileProvider.getUriForFile(this, getPackageName() + ".files", file);
    }
}
