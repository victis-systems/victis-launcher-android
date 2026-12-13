package systems.victis.link;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import java.io.File;
import java.io.FileNotFoundException;

/**
 * Victis link, the giving side (the Victis kit, _kits/link, kept identical in every app).
 *
 * Derek, 2026-12-13: "build the link". Victis apps on the same phone read each other's entries, with no
 * server, so the person doesn't have to save a backup in one app and open it in another.
 *
 * This hands one file, the copy this app keeps for other Victis apps (files/victis-link/link.json, written
 * by VictisLinkPlugin when the person has sharing on), to an app that asks for
 *
 *     content://<this app's id>.victislink/link
 *
 * and only to an app signed with the same key as this one. Android checks that key itself and it can't be
 * faked, so no other app on the phone can read the file. It is read only: nothing can be written, changed
 * or deleted through here. With sharing off there is no file, and nothing to hand over.
 *
 * Manifest (inside <application>):
 *
 *     <provider
 *         android:name="systems.victis.link.VictisLinkProvider"
 *         android:authorities="${applicationId}.victislink"
 *         android:exported="true" />
 */
public class VictisLinkProvider extends ContentProvider {

    static final String DIR = "victis-link";
    static final String FILE = "link.json";

    static File linkFile(Context context) {
        return new File(new File(context.getFilesDir(), DIR), FILE);
    }

    /** Stops every caller that isn't this app or an app signed with this app's key. */
    private void onlyVictis() {
        Context context = getContext();
        if (context == null) {
            throw new SecurityException("Not ready.");
        }
        int caller = Binder.getCallingUid();
        if (caller == Process.myUid()) {
            return;
        }
        if (context.getPackageManager().checkSignatures(caller, Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
            throw new SecurityException("Only Victis apps on this phone can read this.");
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        onlyVictis();
        if (!"r".equals(mode)) {
            throw new SecurityException("Read only.");
        }
        if (!"/link".equals(uri.getPath())) {
            throw new FileNotFoundException("Nothing here.");
        }
        File file = linkFile(getContext());
        if (!file.isFile()) {
            throw new FileNotFoundException("Nothing is shared.");
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        return "application/json";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        onlyVictis();
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("Read only.");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read only.");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("Read only.");
    }
}
