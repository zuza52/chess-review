package com.chessreview.app;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.game.Game;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveGenerator;
import com.github.bhlangonijr.chesslib.pgn.PgnHolder;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Импорт PGN через chesslib + восстановление позиций по ходам. */
public final class Pgn {

    public static final class Ply {
        public String san;
        public String uci;
        public String fenBefore;
        public String fenAfter;
        public char color;          // 'w' | 'b'
        public boolean forced;
        public char terminal;       // 0 | 'm' (мат) | 'd' (ничья)
        public char winner;         // 'w' | 'b' | 0
    }

    public static final class GameData {
        public String white = "Белые";
        public String black = "Чёрные";
        public String result = "*";
        public String event;
        public String date;
        public String startFen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
        public boolean customStart;
        public List<Ply> plies = new ArrayList<>();
    }

    private Pgn() {}

    public static List<GameData> load(File file) throws Exception {
        PgnHolder holder = new PgnHolder(file.getAbsolutePath());
        holder.loadPgn();
        List<GameData> out = new ArrayList<>();
        for (Game game : holder.getGames()) {
            game.loadMoveText();
            GameData data = new GameData();
            if (game.getWhitePlayer() != null && game.getWhitePlayer().getName() != null)
                data.white = game.getWhitePlayer().getName();
            if (game.getBlackPlayer() != null && game.getBlackPlayer().getName() != null)
                data.black = game.getBlackPlayer().getName();
            if (game.getResult() != null && game.getResult().getDescription() != null)
                data.result = game.getResult().getDescription();
            data.date = game.getDate();
            if (game.getFen() != null && game.getFen().trim().length() > 0) {
                data.startFen = game.getFen().trim();
                data.customStart = true;
            }
            data.plies = replay(game.getHalfMoves(), data.startFen);
            if (data.plies.isEmpty()) continue;
            out.add(data);
        }
        return out;
    }

    private static List<Ply> replay(List<Move> moves, String startFen) {
        List<Ply> plies = new ArrayList<>();
        Board board = new Board();
        if (startFen != null && !startFen.startsWith("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR")) {
            board.loadFromFen(startFen);
        }
        for (Move raw : moves) {
            List<Move> legal = MoveGenerator.generateLegalMoves(board);
            Move hit = null;
            for (Move m : legal) {
                if (m.getFrom() == raw.getFrom() && m.getTo() == raw.getTo()
                        && m.getPromotion() == raw.getPromotion()) {
                    hit = m;
                    break;
                }
            }
            if (hit == null) break;

            Ply ply = new Ply();
            ply.san = raw.getSan() != null ? raw.getSan() : hit.toString();
            ply.color = board.getSideToMove() == Side.WHITE ? 'w' : 'b';
            ply.fenBefore = board.getFen();
            ply.forced = legal.size() == 1;
            ply.uci = uci(hit);

            board.doMove(hit);
            ply.fenAfter = board.getFen();

            if (board.isMated()) {
                ply.terminal = 'm';
                ply.winner = ply.color;
            } else if (board.isDraw()) {
                ply.terminal = 'd';
            }
            plies.add(ply);
            if (ply.terminal != 0) break;
        }
        return plies;
    }

    public static String uci(Move m) {
        String s = m.getFrom().toString() + m.getTo().toString();
        Piece promo = m.getPromotion();
        if (promo != null && promo != Piece.NONE) {
            char c = promoLetter(promo.getPieceType());
            if (c != 0) s += c;
        }
        return s.toLowerCase();
    }

    public static char promoLetter(PieceType type) {
        if (type == PieceType.QUEEN) return 'q';
        if (type == PieceType.ROOK) return 'r';
        if (type == PieceType.BISHOP) return 'b';
        if (type == PieceType.KNIGHT) return 'n';
        return 0;
    }

    public static Piece promoPiece(Side side, char letter) {
        boolean white = side == Side.WHITE;
        switch (letter) {
            case 'q': return white ? Piece.WHITE_QUEEN : Piece.BLACK_QUEEN;
            case 'r': return white ? Piece.WHITE_ROOK : Piece.BLACK_ROOK;
            case 'b': return white ? Piece.WHITE_BISHOP : Piece.BLACK_BISHOP;
            case 'n': return white ? Piece.WHITE_KNIGHT : Piece.BLACK_KNIGHT;
            default: return Piece.NONE;
        }
    }

    public static Square square(int index) {
        // 0 = a8 ... 63 = h1
        int file = index % 8;
        int rank = 8 - index / 8;
        return Square.valueOf((char) ('a' + file) + String.valueOf(rank));
    }

    /** Индекс клетки для доски: 0 = a8 ... 63 = h1. */
    public static int index(Square square) {
        String n = square.toString().toLowerCase();
        return (8 - (n.charAt(1) - '0')) * 8 + (n.charAt(0) - 'a');
    }

    /** Найти легальный ход по UCI-строке в текущей позиции. */
    public static Move findUci(Board board, String uci) {
        if (uci == null || uci.length() < 4) return null;
        for (Move m : MoveGenerator.generateLegalMoves(board)) {
            if (uci(m).equals(uci)) return m;
        }
        return null;
    }
}
