package com.thrym.app.data.backup;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.ProxyFileDescriptorCallback;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.provider.DocumentsContract.Document;
import android.provider.DocumentsProvider;
import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/**
 * A storage app that can misbehave, see {@link #fault}. Document IDs are paths below the files
 * directory of the test package.
 *
 * <p>Java on purpose: it runs in the process of the test package, and the test APK does not
 * contain the Kotlin library because the app already has it.
 */
public final class FlakyDocumentsProvider extends DocumentsProvider {
    static final String NONE = "none";
    static final String FULL = "full";
    static final String BREAKS_OFF = "breaks off";
    static final String CORRUPTS = "corrupts";
    static final String RENAMES = "renames";
    static final String KEEPS_FILES = "keeps files";
    static final String FOLDER_GONE = "folder gone";
    static final String HANGS = "hangs";
    /** Crashes, as an app can, when it is to create a file or while it takes in the bytes. */
    static final String DIES_CREATING = "dies creating";
    static final String DIES_WRITING = "dies writing";

    static volatile String fault = NONE;

    private static final String[] COLUMNS = {
        Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
        Document.COLUMN_FLAGS, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED
    };

    private Handler handler;

    @Override
    public boolean onCreate() {
        HandlerThread thread = new HandlerThread("flaky-documents");
        thread.start();
        handler = new Handler(thread.getLooper());
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        return new MatrixCursor(new String[0]);
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection) throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        addRow(cursor, existing(documentId), documentId);
        return cursor;
    }

    @Override
    public Cursor queryChildDocuments(String parentId, String[] projection, String sortOrder)
        throws FileNotFoundException {
        MatrixCursor cursor = new MatrixCursor(COLUMNS);
        for (String name : existing(parentId).list()) {
            addRow(cursor, existing(parentId + "/" + name), parentId + "/" + name);
        }
        return cursor;
    }

    @Override
    public boolean isChildDocument(String parentId, String documentId) {
        return documentId.startsWith(parentId + "/");
    }

    @Override
    public String createDocument(String parentId, String mimeType, String displayName) throws FileNotFoundException {
        String id = parentId + "/" + displayName + (fault.equals(RENAMES) ? ".txt" : "");
        existing(parentId);
        if (fault.equals(DIES_CREATING)) Process.killProcess(Process.myPid());
        try {
            if (!file(id).createNewFile()) throw new IllegalStateException("exists already");
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        return id;
    }

    @Override
    public void deleteDocument(String documentId) throws FileNotFoundException {
        if (fault.equals(KEEPS_FILES)) throw new UnsupportedOperationException("Delete not supported");
        if (!existing(documentId).delete()) throw new IllegalStateException("not deleted");
    }

    @Override
    public ParcelFileDescriptor openDocument(String documentId, String mode, CancellationSignal signal)
        throws FileNotFoundException {
        File file = existing(documentId);
        while (fault.equals(HANGS)) SystemClock.sleep(50);
        if (mode.equals("r")) return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        try {
            if (fault.equals(DIES_WRITING)) return pipeThatDies();
            return getContext().getSystemService(StorageManager.class).openProxyFileDescriptor(
                ParcelFileDescriptor.MODE_WRITE_ONLY, new Upload(file), handler);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    /**
     * A pipe whose reader crashes with the first byte. Not in {@link Upload#onWrite}: Android can
     * deadlock when the process behind a proxy file descriptor dies during a write. The process
     * then stays as a zombie, and every later call to it waits forever.
     */
    private ParcelFileDescriptor pipeThatDies() throws IOException {
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
        handler.post(() -> {
            try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(pipe[0])) {
                in.read();
            } catch (IOException ignored) {
                // Dies all the same.
            }
            Process.killProcess(Process.myPid());
        });
        return pipe[1];
    }

    /** Takes the bytes in as a cloud app does: they reach the file as they come. */
    private static final class Upload extends ProxyFileDescriptorCallback {
        private final File file;
        private long size;

        Upload(File file) {
            this.file = file;
        }

        @Override
        public long onGetSize() {
            return size;
        }

        @Override
        public int onWrite(long offset, int size, byte[] data) throws ErrnoException {
            if (fault.equals(FULL)) throw new ErrnoException("write", OsConstants.ENOSPC);
            if (fault.equals(BREAKS_OFF) && offset > 0) throw new ErrnoException("write", OsConstants.EIO);
            byte[] bytes = Arrays.copyOf(data, size);
            if (fault.equals(CORRUPTS)) bytes[size / 2] ^= 1;
            if (fault.equals(BREAKS_OFF)) bytes = Arrays.copyOf(bytes, size / 2);
            try (FileOutputStream out = new FileOutputStream(file, true)) {
                out.write(bytes);
            } catch (IOException e) {
                throw new ErrnoException("write", OsConstants.EIO);
            }
            this.size = offset + bytes.length;
            return bytes.length;
        }

        @Override
        public void onFsync() {
        }

        @Override
        public void onRelease() {
        }
    }

    private void addRow(MatrixCursor cursor, File file, String id) {
        boolean directory = file.isDirectory();
        cursor.addRow(new Object[] {
            id, file.getName(), directory ? Document.MIME_TYPE_DIR : "application/json",
            directory ? Document.FLAG_DIR_SUPPORTS_CREATE : Document.FLAG_SUPPORTS_WRITE | Document.FLAG_SUPPORTS_DELETE,
            file.length(), file.lastModified()
        });
    }

    private File existing(String id) throws FileNotFoundException {
        File file = file(id);
        if (fault.equals(FOLDER_GONE) || !file.exists()) throw new FileNotFoundException(id);
        return file;
    }

    private File file(String id) {
        return new File(FlakyDocumentsControl.root(getContext()), id);
    }
}
