package ru.scanpdf.app;

import java.io.File;

/** Один сохранённый документ в списке. */
final class ScanDocument {
    final File file;
    final String name;
    final int pages;
    final long size;
    final long modified;

    ScanDocument(File file, int pages) {
        this.file = file;
        this.name = file.getName().substring(0, file.getName().length() - DocumentStore.EXTENSION.length());
        this.pages = pages;
        this.size = file.length();
        this.modified = file.lastModified();
    }

    /** Меняется вместе с содержимым файла, поэтому годится как ключ для кэша миниатюр. */
    String key() {
        return file.getName() + ':' + modified + ':' + size;
    }
}
