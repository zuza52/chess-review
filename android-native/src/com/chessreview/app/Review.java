package com.chessreview.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Математика разбора: те же формулы, что и в веб-версии (lichess/chess.com). */
public final class Review {

    public static final int MATE_CP = 10000;

    public static final class Ev {
        public int cp;
        public Integer mate;
        public boolean mate0;
        public String bestmove;
        public int depth;
        public boolean terminal;

        public static Ev ofCp(int cp, String bestmove, int depth) {
            Ev e = new Ev();
            e.cp = cp;
            e.bestmove = bestmove;
            e.depth = depth;
            return e;
        }

        public static Ev ofMate(int mate, boolean mate0, String bestmove, int depth) {
            Ev e = new Ev();
            e.mate = mate;
            e.mate0 = mate0;
            e.bestmove = bestmove;
            e.depth = depth;
            e.cp = (mate > 0 ? 1 : -1) * (MATE_CP - Math.abs(mate) * 10);
            return e;
        }
    }

    public static final class Analyzed {
        public Pgn.Ply ply;
        public String cls;
        public double loss;
        public double accuracy;
        public Ev before;
        public Ev after;
        public boolean inBook;
    }

    public static final class Result {
        public List<Analyzed> moves = new ArrayList<>();
        public List<Ev> evals = new ArrayList<>();
        public double accW;
        public double accB;
        public Map<String, Integer> countsW = new LinkedHashMap<>();
        public Map<String, Integer> countsB = new LinkedHashMap<>();
        public String opening;
        public String openingEco;
        public int depth;
        public double duration;
    }

    private Review() {}

    public static double winPercent(int cp) {
        int c = Math.max(-1000, Math.min(1000, cp));
        return 50 + 50 * (2 / (1 + Math.exp(-0.00368208 * c)) - 1);
    }

    public static double winPercentOf(Ev ev) {
        if (ev == null) return 50;
        if (ev.mate != null) return ev.mate > 0 ? 100 : 0;
        return winPercent(ev.cp);
    }

    public static double accuracyFromLoss(double loss) {
        double a = 103.1668 * Math.exp(-0.04354 * Math.max(0, loss)) - 3.1669;
        return Math.max(0, Math.min(100, a));
    }

    public static String formatEval(Ev ev) {
        if (ev == null) return "0.0";
        if (ev.mate != null) {
            if (ev.mate0) return "#";
            return (ev.mate > 0 ? "+" : "-") + "M" + Math.abs(ev.mate);
        }
        double p = ev.cp / 100.0;
        if (Math.abs(p) < 0.05) return "0.0";
        return (p > 0 ? "+" : "-") + String.format(java.util.Locale.US, "%.1f", Math.abs(p));
    }

    public static int materialWhite(String fen) {
        String placement = fen.split(" ")[0];
        int sum = 0;
        for (int i = 0; i < placement.length(); i++) {
            char ch = placement.charAt(i);
            int v = pieceValue(Character.toLowerCase(ch));
            if (v == 0) continue;
            sum += Character.isUpperCase(ch) ? v : -v;
        }
        return sum;
    }

    private static int pieceValue(char c) {
        switch (c) {
            case 'p': return 100;
            case 'n': return 320;
            case 'b': return 330;
            case 'r': return 500;
            case 'q': return 900;
            default: return 0;
        }
    }

    public static Result analyze(List<Pgn.Ply> plies, Ev[] evals, boolean[] bookFlags,
                                 String opening, int depth) {
        Result res = new Result();
        res.opening = opening;
        res.depth = depth;
        if (evals != null) {
            for (int i = 0; i < evals.length; i++) res.evals.add(evals[i]);
        }
        List<Double> accW = new ArrayList<>();
        List<Double> accB = new ArrayList<>();

        for (int i = 0; i < plies.size(); i++) {
            Pgn.Ply mv = plies.get(i);
            int sign = mv.color == 'w' ? 1 : -1;
            Ev before = evals[i];
            Ev after = evals[i + 1];
            if (before == null) before = Ev.ofCp(0, null, 0);
            if (after == null) after = Ev.ofCp(0, null, 0);

            Ev beforeMover = new Ev();
            beforeMover.cp = before.cp * sign;
            beforeMover.mate = before.mate == null ? null : before.mate * sign;
            Ev afterMover = new Ev();
            afterMover.cp = after.cp * sign;
            afterMover.mate = after.mate == null ? null : after.mate * sign;

            double wpBefore = winPercentOf(beforeMover);
            double wpAfter = winPercentOf(afterMover);
            double loss = Math.max(0, wpBefore - wpAfter);
            double accuracy = accuracyFromLoss(loss);

            boolean isBest = before.bestmove != null && mv.uci.equals(before.bestmove);
            boolean inBook = bookFlags != null && i < bookFlags.length && bookFlags[i];

            int matBefore = materialWhite(mv.fenBefore);
            int matAfter = materialWhite(mv.fenAfter);
            int materialDelta = (matAfter - matBefore) * sign;
            boolean sacrifice = materialDelta <= -200;
            boolean isBrilliant = isBest && sacrifice && afterMover.cp >= 50 && !mv.forced && depth >= 10;

            String cls;
            if (inBook) cls = "book";
            else if (isBrilliant) cls = "brilliant";
            else if (isBest) cls = "best";
            else if (loss < 2) cls = "excellent";
            else if (loss < 5) cls = "good";
            else if (loss < 10) cls = "inaccuracy";
            else if (loss < 20) cls = "mistake";
            else cls = "blunder";

            if (mv.forced && !inBook) cls = "best";

            Map<String, Integer> counts = mv.color == 'w' ? res.countsW : res.countsB;
            Integer prev = counts.get(cls);
            counts.put(cls, prev == null ? 1 : prev + 1);
            if (mv.color == 'w') accW.add(accuracy); else accB.add(accuracy);

            Analyzed a = new Analyzed();
            a.ply = mv;
            a.cls = cls;
            a.loss = loss;
            a.accuracy = accuracy;
            a.before = before;
            a.after = after;
            a.inBook = inBook;
            res.moves.add(a);
        }

        res.accW = mean(accW);
        res.accB = mean(accB);
        return res;
    }

    private static double mean(List<Double> list) {
        if (list.isEmpty()) return 0;
        double s = 0;
        for (double d : list) s += d;
        return s / list.size();
    }
}
