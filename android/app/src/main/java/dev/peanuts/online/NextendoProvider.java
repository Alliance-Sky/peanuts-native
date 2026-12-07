package dev.peanuts.online;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

/**
 * The launcher's process answers the game's process here (not exported: only this app's own processes reach it): a running online game's beats
 * (OnlineBeat) are made where the account lives, so every refresh of a sign-in stays in one process and two processes never spend the same refresh token.
 * call("beat", title ID, {uid}) and call("end", title ID, {uid}); the answer's "outcome" is NextendoAccount.Outcome's name.
 */
public final class NextendoProvider extends ContentProvider {
    static final String BEAT = "beat", END = "end", UID = "uid", OUTCOME = "outcome";

    /** Its address for this app */
    static Uri uri(android.content.Context c) { return Uri.parse("content://" + c.getPackageName() + ".nextendo"); }

    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        if (Binder.getCallingUid() != Process.myUid()) return null;   // this app's own processes only
        String uid = extras == null ? null : extras.getString(UID);
        if (!Nextendo.user(uid) || getContext() == null) return null;
        NextendoAccount a = Nextendo.core(getContext());
        NextendoAccount.Outcome o;
        if (BEAT.equals(method)) o = NextendoSession.beat(a, uid, arg);
        else if (END.equals(method)) o = NextendoSession.end(a, uid);
        else return null;
        Bundle b = new Bundle();
        b.putString(OUTCOME, o.name());
        return b;
    }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
}
