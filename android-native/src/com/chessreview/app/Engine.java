package com.chessreview.app;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;

/**
 * Обёртка над нативным Stockfish: запускаем бинарник из nativeLibraryDir
 * и общаемся по UCI через stdin/stdout.
 */
public final class Engine {

    public interface InfoListener {
        void onInfo(Line line);
    }

    public interface Canceller {
        boolean isCancelled();
    }

    public static final class Line {
        public int depth;
        public int multipv = 1;
        public String type;     // "cp" | "mate"
        public int value;
        public String pv = "";
        public String best = "";
    }

    public static final class Result {
        public Line line;
        public String bestmove;
    }

    private Process process;
    private BufferedWriter stdin;
    private BufferedReader stdout;
    private final Object writeLock = new Object();
    private volatile boolean dead;

    /** Запуск и инициализация UCI. Бросает исключение, если бинарник не стартовал. */
    public void start(File binary) throws IOException {
        start(binary, 0);
    }

    /** threads <= 0 — выбрать автоматически (1-2 потока для телефона). */
    public void start(File binary, int threads) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(binary.getAbsolutePath());
        pb.directory(binary.getParentFile());
        pb.redirectErrorStream(true);
        process = pb.start();
        stdin = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), "UTF-8"));
        stdout = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"));

        send("uci");
        String line;
        boolean ok = false;
        while ((line = stdout.readLine()) != null) {
            if ("uciok".equals(line)) { ok = true; break; }
        }
        if (!ok) throw new IOException("движок не ответил на uci");

        int cores = Runtime.getRuntime().availableProcessors();
        int nThreads = threads > 0 ? threads : (cores >= 4 ? 2 : 1);
        send("setoption name Threads value " + nThreads);
        send("setoption name Hash value 32");
        send("setoption name UCI_ShowWDL value false");
        send("isready");
        while ((line = stdout.readLine()) != null) {
            if ("readyok".equals(line)) break;
        }
        dead = false;
    }

    public boolean isRunning() {
        return process != null && process.isAlive() && !dead;
    }

    /** Один поиск. Вызывать только из рабочего потока. */
    public Result analyze(String fen, int depth, int multipv, InfoListener listener, Canceller canceller)
            throws IOException {
        send("position fen " + fen);
        send("go depth " + depth);
        Result result = new Result();

        final boolean[] done = new boolean[]{false};
        Thread watchdog = null;
        if (canceller != null) {
            watchdog = new Thread(new Runnable() {
                public void run() {
                    while (!done[0]) {
                        if (canceller.isCancelled()) {
                            try { send("stop"); } catch (Exception ignored) {}
                            return;
                        }
                        try { Thread.sleep(80); } catch (InterruptedException e) { return; }
                    }
                }
            });
            watchdog.setDaemon(true);
            watchdog.start();
        }

        try {
            String line;
            while ((line = stdout.readLine()) != null) {
                if (line.startsWith("info ")) {
                    Line l = parseInfo(line);
                    if (l != null && l.pv.length() > 0) {
                        if (result.line == null || l.depth >= result.line.depth) result.line = l;
                        if (listener != null) listener.onInfo(l);
                    }
                } else if (line.startsWith("bestmove")) {
                    String[] parts = line.split("\\s+");
                    if (parts.length > 1) result.bestmove = parts[1];
                    return result;
                }
            }
            dead = true;
            throw new IOException("движок завершился");
        } finally {
            done[0] = true;
            if (watchdog != null) watchdog.interrupt();
        }
    }

    private static Line parseInfo(String line) {
        String[] t = line.split("\\s+");
        Line l = new Line();
        boolean hasScore = false;
        for (int i = 0; i < t.length; i++) {
            if ("depth".equals(t[i]) && i + 1 < t.length) {
                l.depth = parseInt(t[i + 1], 0);
            } else if ("multipv".equals(t[i]) && i + 1 < t.length) {
                l.multipv = parseInt(t[i + 1], 1);
            } else if ("score".equals(t[i]) && i + 2 < t.length) {
                l.type = t[i + 1];
                l.value = parseInt(t[i + 2], 0);
                hasScore = true;
            } else if ("pv".equals(t[i])) {
                StringBuilder sb = new StringBuilder();
                for (int j = i + 1; j < t.length; j++) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(t[j]);
                }
                l.pv = sb.toString();
                break;
            }
        }
        if (!hasScore) return null;
        l.best = l.pv.isEmpty() ? "" : l.pv.split(" ")[0];
        return l;
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }

    private void send(String cmd) throws IOException {
        synchronized (writeLock) {
            if (stdin == null) throw new IOException("движок не запущен");
            stdin.write(cmd);
            stdin.write("\n");
            stdin.flush();
        }
    }

    /** Прервать текущий поиск (можно звать из UI-потока). */
    public void stop() {
        try {
            send("stop");
        } catch (Exception ignored) {
        }
    }

    public void close() {
        try { send("quit"); } catch (Exception ignored) {
        }
        if (process != null) {
            process.destroy();
            process = null;
        }
        dead = true;
    }
}
