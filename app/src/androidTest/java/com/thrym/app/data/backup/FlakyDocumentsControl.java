package com.thrym.app.data.backup;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Remote control of {@link FlakyDocumentsProvider} for the test, which runs in the app's process. */
public final class FlakyDocumentsControl extends ContentProvider {
    static final String AUTHORITY = "com.thrym.app.test.documents.control";
    private static final String APP = "com.thrym.app";

    static File root(Context context) {
        return new File(context.getFilesDir(), "documents");
    }

    static Uri tree(String folder) {
        return DocumentsContract.buildTreeDocumentUri("com.thrym.app.test.documents", folder);
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        switch (method) {
            case "reset":
                FlakyDocumentsProvider.fault = FlakyDocumentsProvider.NONE;
                delete(root(getContext()));
                break;
            case "fault":
                FlakyDocumentsProvider.fault = arg;
                break;
            case "pick":
                // What the folder picker of the system does after the user chose a folder.
                new File(root(getContext()), arg).mkdirs();
                getContext().grantUriPermission(APP, tree(arg), Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                break;
            case "revoke":
                getContext().revokeUriPermission(tree(arg), Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                break;
            case "add":
                try (FileOutputStream out = new FileOutputStream(new File(root(getContext()), arg))) {
                    out.write(1);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                break;
            case "files":
                result.putStringArray("files", new File(root(getContext()), arg).list());
                break;
            default:
                throw new IllegalArgumentException(method);
        }
        return result;
    }

    private static void delete(File file) {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) delete(child);
        file.delete();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] arguments, String order) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] arguments) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] arguments) {
        return 0;
    }
}
