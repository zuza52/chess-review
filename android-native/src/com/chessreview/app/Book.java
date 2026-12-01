package com.chessreview.app;

import android.content.res.AssetManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.List;

/** Дебютная книга: то же дерево lichess, что и в веб-версии (assets/openings.json). */
public final class Book {

    public static final class Scan {
        public boolean[] flags = new boolean[0];
        public String name;
        public String eco;
    }

    private final JSONObject root;

    private Book(JSONObject root) {
        this.root = root;
    }

    public static Book load(AssetManager assets) throws Exception {
        InputStream in = assets.open("openings.json");
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream(512 * 1024);
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return new Book(new JSONObject(new String(out.toByteArray(), "UTF-8")));
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    public Scan scan(List<Pgn.Ply> plies) {
        Scan scan = new Scan();
        scan.flags = new boolean[plies.size()];
        JSONObject node = root;
        for (int i = 0; i < plies.size(); i++) {
            if (node == null) break;
            String san = plies.get(i).san;
            JSONObject next = node.optJSONObject(san);
            if (next == null && san != null && san.length() > 1) {
                char last = san.charAt(san.length() - 1);
                if (last == '+' || last == '#') next = node.optJSONObject(san.substring(0, san.length() - 1));
            }
            if (next == null) break;
            scan.flags[i] = true;
            node = next;
            if (next.has("n")) {
                scan.name = next.optString("n");
                scan.eco = next.optString("e");
            }
        }
        return scan;
    }
}
