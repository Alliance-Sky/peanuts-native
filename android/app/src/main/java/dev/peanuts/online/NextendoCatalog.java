package dev.peanuts.online;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Nextendo's signed game catalog (wiki.nextendo.network/integration, "Signed game catalog"): which games play online there and the exact versions it
 * accepts, so no version is written into Peanuts. The launcher fetches it at most every 12 hours and before it expires (Nextendo.prepare), checks its
 * Ed25519 signature with Nextendo's published key and keeps the checked payload; any process reads that. A catalog that is missing, does not check, or is
 * out of date is no catalog: a start then stays offline (OnlineStatus.Reason.CATALOG_UNKNOWN), never on a guessed version.
 */
final class NextendoCatalog {
    private NextendoCatalog() {}

    static final String TAG = "peanuts-online";
    static final String PATH = "/service-catalog/v1/game-catalog", KEY_ID = "catalog-key-1";
    /** Nextendo's catalog key (raw Ed25519 public key, as the integration guide publishes it) */
    private static final byte[] PUBLIC_KEY = Base64.decode("xI+atR6VesrCH89ZDZD4t3WQLcYOFEhk5F0HLMzgWk4=", Base64.NO_WRAP);
    private static final String FILE = "catalog.json";
    private static final long REFRESH_MS = 12 * 3600_000L;

    /** A checked catalog: its games by title ID, when it expires and when it was fetched */
    static final class Catalog {
        final JSONObject games;   // title ID (16 hex, upper case) -> {enabled, accepted[], recommended}
        final long expires, fetched;
        Catalog(JSONObject games, long expires, long fetched) { this.games = games; this.expires = expires; this.fetched = fetched; }
        boolean fresh(long now) { return expires > now; }
        boolean due(long now) { return expires - now < 3600_000L || now - fetched > REFRESH_MS; }
    }

    /** The kept catalog, or null (none, damaged, or out of date) */
    static Catalog read(Context c) {
        File f = NextendoStore.plain(c, FILE);
        if (!f.isFile()) return null;
        try {
            JSONObject j = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
            Catalog cat = new Catalog(j.getJSONObject("games"), j.getLong("expires"), j.getLong("fetched"));
            return cat.fresh(System.currentTimeMillis()) ? cat : null;
        } catch (Exception e) {
            Log.w(TAG, "the kept game catalog does not read: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /** A title's entry in a catalog, or null when it is not listed */
    static OnlineStatus.Game game(Catalog cat, String titleId) {
        if (cat == null || titleId == null) return null;
        JSONObject g = cat.games.optJSONObject(titleId.toUpperCase(Locale.ROOT));
        if (g == null) return null;
        List<String> accepted = new ArrayList<>();
        JSONArray a = g.optJSONArray("accepted");
        for (int i = 0; a != null && i < a.length(); i++) accepted.add(a.optString(i));
        return new OnlineStatus.Game(g.optBoolean("enabled", false), accepted, g.optString("recommended", null));
    }

    /**
     * Checks a fetched envelope ({key_id, payload, signature}) and keeps its games; false with nothing changed when it does not check (the old catalog stays
     * until it expires). Throws only for a file that cannot be written
     */
    static boolean take(Context c, JSONObject envelope, long now) throws IOException {
        if (!KEY_ID.equals(envelope.optString("key_id"))) { Log.w(TAG, "game catalog: an unknown key " + envelope.optString("key_id")); return false; }
        byte[] payload, sig;
        try {
            payload = Base64.decode(envelope.optString("payload"), Base64.DEFAULT);
            sig = Base64.decode(envelope.optString("signature"), Base64.DEFAULT);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "game catalog: not base64");
            return false;
        }
        if (!Ed25519.verify(PUBLIC_KEY, payload, sig)) { Log.w(TAG, "[RED] game catalog: the signature does not check: not taken"); return false; }
        JSONObject doc;
        try { doc = new JSONObject(new String(payload, StandardCharsets.UTF_8)); } catch (Exception e) { Log.w(TAG, "game catalog: the payload is not JSON"); return false; }
        long expires = time(doc.opt("expires_at"));
        if (!"game_catalog".equals(doc.optString("document_type")) || doc.optLong("revision", 0) < 1 || expires <= now) {
            Log.w(TAG, "game catalog: not a catalog, or out of date (" + doc.optString("document_type") + ", revision " + doc.optLong("revision", 0) + ")");
            return false;
        }
        JSONObject games = new JSONObject();
        try {
            for (JSONObject g : entries(doc.opt("games"))) {
                JSONObject v = g.optJSONObject("versions");
                JSONArray acc = v == null ? null : v.optJSONArray("accepted");
                JSONObject e = new JSONObject().put("enabled", g.optBoolean("enabled", false)).put("accepted", acc == null ? new JSONArray() : acc)
                        .put("recommended", v == null ? "" : v.optString("recommended", ""));
                JSONArray ids = g.optJSONArray("title_ids");
                for (int i = 0; ids != null && i < ids.length(); i++) games.put(ids.optString(i).toUpperCase(Locale.ROOT), e);
            }
            JSONObject kept = new JSONObject().put("games", games).put("expires", expires).put("fetched", now).put("revision", doc.optLong("revision"));
            File f = NextendoStore.plain(c, FILE), tmp = new File(f.getPath() + ".tmp");
            if (!f.getParentFile().isDirectory() && !f.getParentFile().mkdirs()) throw new IOException("cannot make the accounts folder");
            try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(kept.toString().getBytes(StandardCharsets.UTF_8)); o.getFD().sync(); }
            if (!tmp.renameTo(f)) { tmp.delete(); throw new IOException("cannot replace the game catalog"); }
        } catch (org.json.JSONException e) {
            Log.w(TAG, "game catalog: " + e.getMessage());
            return false;
        }
        Log.i(TAG, "game catalog revision " + doc.optLong("revision") + ": " + games.length() + " title IDs");
        return true;
    }

    /** The games of a payload: an array of entries, or an object whose values are entries */
    private static List<JSONObject> entries(Object games) {
        List<JSONObject> out = new ArrayList<>();
        if (games instanceof JSONArray) for (int i = 0; i < ((JSONArray) games).length(); i++) { JSONObject g = ((JSONArray) games).optJSONObject(i); if (g != null) out.add(g); }
        else if (games instanceof JSONObject) for (java.util.Iterator<String> k = ((JSONObject) games).keys(); k.hasNext(); ) { JSONObject g = ((JSONObject) games).optJSONObject(k.next()); if (g != null) out.add(g); }
        return out;
    }

    /** expires_at as ms since the epoch: an ISO-8601 time, or a number in seconds (below 10^12) or ms; 0 when it does not read */
    static long time(Object v) {
        if (v instanceof Number) { long n = ((Number) v).longValue(); return n < 1_000_000_000_000L ? n * 1000 : n; }
        if (v instanceof String) {
            try { return java.time.Instant.parse((String) v).toEpochMilli(); } catch (RuntimeException e) { /* below */ }
            try { long n = Long.parseLong(((String) v).trim()); return n < 1_000_000_000_000L ? n * 1000 : n; } catch (NumberFormatException e) { return 0; }
        }
        return 0;
    }
}
