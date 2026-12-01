package com.chessreview.app;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.PieceType;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveGenerator;

import java.util.List;

/** SAN-нотация для вариантов движка (chesslib её не генерирует). */
public final class San {

    private San() {}

    public static String of(Board board, Move move) {
        Piece piece = board.getPiece(move.getFrom());
        if (piece == null || piece == Piece.NONE) return move.toString();

        PieceType type = piece.getPieceType();
        int fromFile = file(move.getFrom());
        int toFile = file(move.getTo());
        boolean capture = board.getPiece(move.getTo()) != Piece.NONE
                || (type == PieceType.PAWN && fromFile != toFile && board.getEnPassantTarget() == move.getTo());

        String san;
        if (type == PieceType.KING && Math.abs(toFile - fromFile) == 2) {
            san = toFile > fromFile ? "O-O" : "O-O-O";
        } else {
            StringBuilder sb = new StringBuilder();
            if (type != PieceType.PAWN) {
                sb.append(type.getSanSymbol());
                sb.append(disambiguation(board, move, type));
            } else if (capture) {
                sb.append((char) ('a' + fromFile));
            }
            if (capture) sb.append('x');
            sb.append(name(move.getTo()));
            Piece promo = move.getPromotion();
            if (promo != null && promo != Piece.NONE) {
                sb.append('=').append(promo.getPieceType().getSanSymbol());
            }
            san = sb.toString();
        }

        Board copy = new Board();
        copy.loadFromFen(board.getFen());
        copy.doMove(move);
        if (copy.isMated()) san += "#";
        else if (copy.isKingAttacked()) san += "+";
        return san;
    }

    private static String disambiguation(Board board, Move move, PieceType type) {
        List<Move> legal = MoveGenerator.generateLegalMoves(board);
        boolean ambiguous = false;
        boolean sameFile = false;
        boolean sameRank = false;
        for (Move m : legal) {
            if (m.getTo() != move.getTo() || m.getFrom() == move.getFrom()) continue;
            Piece p = board.getPiece(m.getFrom());
            if (p == Piece.NONE || p.getPieceType() != type) continue;
            ambiguous = true;
            if (file(m.getFrom()) == file(move.getFrom())) sameFile = true;
            if (rank(m.getFrom()) == rank(move.getFrom())) sameRank = true;
        }
        if (!ambiguous) return "";
        if (!sameFile) return String.valueOf((char) ('a' + file(move.getFrom())));
        if (!sameRank) return String.valueOf((char) ('1' + rank(move.getFrom())));
        return name(move.getFrom());
    }

    public static String pvToSan(String fen, String pvUci) {
        if (pvUci == null || pvUci.length() == 0) return "";
        Board board = new Board();
        board.loadFromFen(fen);
        StringBuilder out = new StringBuilder();
        int number = board.getMoveCounter() == null ? 1 : board.getMoveCounter();
        String[] tokens = pvUci.split(" ");
        for (String token : tokens) {
            Move move = Pgn.findUci(board, token);
            if (move == null) break;
            boolean white = board.getSideToMove() == com.github.bhlangonijr.chesslib.Side.WHITE;
            if (white) {
                out.append(number).append(". ");
            } else if (out.length() == 0) {
                out.append(number).append("... ");
            }
            out.append(of(board, move)).append(' ');
            board.doMove(move);
            if (!white) number++;
            if (board.isMated() || board.isDraw()) break;
        }
        return out.toString().trim();
    }

    static int file(Square s) {
        return Character.toLowerCase(s.toString().charAt(0)) - 'a';
    }

    static int rank(Square s) {
        return s.toString().charAt(1) - '1';
    }

    static String name(Square s) {
        return s.toString().toLowerCase();
    }
}
