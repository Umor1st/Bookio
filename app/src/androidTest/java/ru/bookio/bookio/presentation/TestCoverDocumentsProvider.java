package ru.bookio.bookio.presentation;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsContract.Root;
import android.provider.DocumentsProvider;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Objects;


public final class TestCoverDocumentsProvider extends DocumentsProvider {
    private static final String ROOT_ID = "test-covers";
    public static final String ROOT_TITLE = "Bookio Test Covers";
    public static final String FILE_NAME = "bookio-test-cover.png";

    @Override public boolean onCreate() {
        return true;
    }

    @Override public Cursor queryRoots(String[] projection) {
        String[] columns = projection != null ? projection : new String[] {
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES, Root.COLUMN_SUMMARY,
            Root.COLUMN_ICON, Root.COLUMN_AVAILABLE_BYTES,
        };
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            switch (column) {
                case Root.COLUMN_ROOT_ID:
                case Root.COLUMN_DOCUMENT_ID: row.add(ROOT_ID); break;
                case Root.COLUMN_TITLE: row.add(ROOT_TITLE); break;
                case Root.COLUMN_FLAGS: row.add(Root.FLAG_LOCAL_ONLY); break;
                case Root.COLUMN_MIME_TYPES: row.add("image/*"); break;
                case Root.COLUMN_ICON: row.add(0); break;
                default: row.add(null);
            }
        }
        return cursor;
    }

    @Override public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
        if (!ROOT_ID.equals(id) && !FILE_NAME.equals(id)) throw new FileNotFoundException(id);
        return document(id, projection);
    }

    @Override public Cursor queryChildDocuments(String parent, String[] projection, String sortOrder)
            throws FileNotFoundException {
        if (!ROOT_ID.equals(parent)) throw new FileNotFoundException(parent);
        return document(FILE_NAME, projection);
    }

    @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        if (!FILE_NAME.equals(id) || !"r".equals(mode)) throw new FileNotFoundException(id);
        File file = new File(Objects.requireNonNull(getContext()).getCacheDir(), FILE_NAME);
        Bitmap bitmap = Bitmap.createBitmap(24, 32, Bitmap.Config.ARGB_8888);
        try (FileOutputStream stream = new FileOutputStream(file)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                throw new IOException("Could not encode the fixture");
            }
        } catch (IOException exception) {
            FileNotFoundException failure = new FileNotFoundException(id);
            failure.initCause(exception);
            throw failure;
        } finally {
            bitmap.recycle();
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private static Cursor document(String id, String[] projection) {
        String[] columns = projection != null ? projection : new String[] {
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_ICON, Document.COLUMN_SUMMARY,
        };
        boolean directory = ROOT_ID.equals(id);
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            switch (column) {
                case Document.COLUMN_DOCUMENT_ID: row.add(id); break;
                case Document.COLUMN_DISPLAY_NAME: row.add(directory ? ROOT_TITLE : FILE_NAME); break;
                case Document.COLUMN_MIME_TYPE: row.add(directory ? Document.MIME_TYPE_DIR : "image/png"); break;
                case Document.COLUMN_FLAGS: row.add(0); break;
                case Document.COLUMN_ICON: row.add(0); break;
                case Document.COLUMN_LAST_MODIFIED: row.add(1767225600000L); break;
                case Document.COLUMN_SIZE: row.add(directory ? null : 100L); break;
                default: row.add(null);
            }
        }
        return cursor;
    }
}
