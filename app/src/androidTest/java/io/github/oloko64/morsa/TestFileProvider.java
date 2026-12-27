package io.github.oloko64.morsa;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Plays the role of another app that shares files. Paths are /file/name or /pipe/name, where pipes are not seekable;
 * /zeros/name, which is 3 GiB long; /flaky/name, which can only be opened once until it is queried again; and
 * /changing/name, which has other content each time. /random/name is 300 kB that do not compress, and /named/asset/name
 * is an asset with another name.
 * Written in Java because it runs in the test package's own process, which has no Kotlin library.
 */
public class TestFileProvider extends ContentProvider {
    private static final AtomicInteger opened = new AtomicInteger();

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        boolean isNamed = uri.getPathSegments().get(0).equals("named");
        String name = isNamed ? uri.getPathSegments().get(1) : uri.getLastPathSegment();
        try {
            if (uri.getPathSegments().get(0).equals("pipe")) {
                return openPipeHelper(uri, "application/octet-stream", null, name, (output, u, type, options, asset) -> {
                    try (InputStream input = getContext().getAssets().open(asset);
                         OutputStream stream = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                        byte[] buffer = new byte[8192];
                        int count;
                        while ((count = input.read(buffer)) >= 0) stream.write(buffer, 0, count);
                    } catch (IOException ignored) {
                    }
                });
            }
            File file = new File(getContext().getCacheDir(), name);
            switch (uri.getPathSegments().get(0)) {
                case "zeros":
                    try (RandomAccessFile zeros = new RandomAccessFile(file, "rw")) {
                        zeros.setLength(3L << 30);
                    }
                    return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                case "flaky":
                    if (opened.getAndIncrement() > 0) throw new FileNotFoundException(name);
                    break;
                case "random":
                    byte[] random = new byte[300_000];
                    new Random(name.hashCode()).nextBytes(random);
                    Files.write(file.toPath(), random);
                    return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                case "changing":
                    byte[] content = new byte[100_000];
                    Arrays.fill(content, (byte) opened.getAndIncrement());
                    Files.write(file.toPath(), content);
                    return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            }
            try (InputStream input = getContext().getAssets().open(name)) {
                Files.copy(input, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        opened.set(0);
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME});
        cursor.addRow(new Object[] {uri.getLastPathSegment()});
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
