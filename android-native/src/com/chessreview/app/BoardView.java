package com.chessreview.app;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Доска: клетки, фигуры, подсветка, стрелка лучшего хода, drag & drop. */
public class BoardView extends View {

    public interface Listener {
        void onSquareTap(int square);
        void onMove(int from, int to);
    }

    private static final int BAR = 14; // dp

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<Character, Bitmap> pieces = new HashMap<>();

    private final char[] board = new char[64];
    private final float barWidth;
    private final float slop;

    private boolean flipped;
    private int selected = -1;
    private int[] targets = new int[0];
    private int lastFrom = -1;
    private int lastTo = -1;
    private int checkSquare = -1;
    private String bestArrow;
    private int badgeSquare = -1;
    private String badgeGlyph;
    private int badgeColor = Ui.MUTED;
    private boolean showCoords = true;
    private boolean showArrow = true;
    private double evalWin = 50;

    private int downSquare = -1;
    private boolean dragging;
    private float downX, downY, dragX, dragY;

    private float sq;
    private float boardLeft;

    private Listener listener;

    public BoardView(Context context) {
        super(context);
        float d = getResources().getDisplayMetrics().density;
        barWidth = BAR * d;
        slop = 6 * d;
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextAlign(Paint.Align.CENTER);
        loadPieces(context.getAssets());
    }

    private void loadPieces(AssetManager assets) {
        String types = "KQRBNP";
        for (int i = 0; i < types.length(); i++) {
            char up = types.charAt(i);
            char low = Character.toLowerCase(up);
            pieces.put(up, decode(assets, "pieces/w" + up + ".png"));
            pieces.put(low, decode(assets, "pieces/b" + low + ".png"));
        }
    }

    private Bitmap decode(AssetManager assets, String path) {
        InputStream in = null;
        try {
            in = assets.open(path);
            return BitmapFactory.decodeStream(in);
        } catch (IOException e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) {}
        }
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setFlipped(boolean value) {
        flipped = value;
        invalidate();
    }

    public boolean isFlipped() {
        return flipped;
    }

    public void setShowCoords(boolean value) {
        showCoords = value;
        invalidate();
    }

    public void setShowArrow(boolean value) {
        showArrow = value;
        invalidate();
    }

    public void setPosition(String fen, String lastUci, String bestUci, int checkSq) {
        parseFen(fen);
        lastFrom = lastTo = -1;
        if (lastUci != null && lastUci.length() >= 4) {
            lastFrom = indexOf(lastUci.substring(0, 2));
            lastTo = indexOf(lastUci.substring(2, 4));
        }
        bestArrow = bestUci;
        checkSquare = checkSq;
        invalidate();
    }

    public void setSelection(int square, int[] targetSquares) {
        selected = square;
        targets = targetSquares == null ? new int[0] : targetSquares;
        invalidate();
    }

    public void setEval(double whiteWinPercent) {
        evalWin = Math.max(0, Math.min(100, whiteWinPercent));
        invalidate();
    }

    /** Метка класса хода в углу клетки (как на chess.com). */
    public void setBadge(int square, String glyph, int color) {
        badgeSquare = square;
        badgeGlyph = glyph;
        badgeColor = color;
        invalidate();
    }

    private void parseFen(String fen) {
        java.util.Arrays.fill(board, (char) 0);
        if (fen == null) return;
        String placement = fen.split(" ")[0];
        int i = 0;
        for (int k = 0; k < placement.length() && i < 64; k++) {
            char ch = placement.charAt(k);
            if (ch == '/') continue;
            if (ch >= '1' && ch <= '8') i += ch - '0';
            else board[i++] = ch;
        }
    }

    private static int indexOf(String square) {
        int file = square.charAt(0) - 'a';
        int rank = square.charAt(1) - '1';
        return (7 - rank) * 8 + file;
    }

    private static String squareName(int index) {
        int file = index % 8;
        int rank = 8 - index / 8;
        return "" + (char) ('a' + file) + rank;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        if (MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) w = 320;
        setMeasuredDimension(w, Math.max(1, w - Math.round(barWidth)));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        boardLeft = barWidth;
        sq = Math.min(w - barWidth, h) / 8f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (sq <= 0) return;

        drawEvalBar(canvas);
        drawSquares(canvas);
        drawHighlights(canvas);
        drawTargets(canvas);
        drawPieces(canvas);
        drawBadge(canvas);
        if (showArrow && bestArrow != null && bestArrow.length() >= 4) drawArrow(canvas);
        if (dragging && downSquare >= 0) drawDragged(canvas);
        if (showCoords) drawCoords(canvas);
    }

    private void drawEvalBar(Canvas canvas) {
        float h = sq * 8;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1B1A18);
        canvas.drawRect(0, 0, barWidth, h, paint);
        paint.setColor(0xFFF0EFE7);
        float whiteH = h * (float) (evalWin / 100.0);
        canvas.drawRect(1, h - whiteH, barWidth - 1, h, paint);
    }

    private void drawSquares(Canvas canvas) {
        for (int d = 0; d < 64; d++) {
            int file = d % 8;
            int rank = d / 8;
            float x = boardLeft + file * sq;
            float y = rank * sq;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor((file + rank) % 2 == 0 ? Ui.SQ_LIGHT : Ui.SQ_DARK);
            canvas.drawRect(x, y, x + sq, y + sq, paint);
        }
    }

    private void drawHighlights(Canvas canvas) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x66F6F669);
        if (lastFrom >= 0) fillSquare(canvas, lastFrom);
        if (lastTo >= 0) fillSquare(canvas, lastTo);

        if (selected >= 0) {
            paint.setColor(0x6681B64C);
            fillSquare(canvas, selected);
        }

        if (checkSquare >= 0) {
            float cx = centerX(checkSquare);
            float cy = centerY(checkSquare);
            paint.setColor(0x66CA3431);
            canvas.drawCircle(cx, cy, sq * 0.44f, paint);
        }
    }

    private void drawTargets(Canvas canvas) {
        for (int target : targets) {
            float cx = centerX(target);
            float cy = centerY(target);
            boolean capture = board[target] != 0;
            if (capture) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sq * 0.07f);
                paint.setColor(0x66000000);
                canvas.drawCircle(cx, cy, sq * 0.42f, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x55000000);
                canvas.drawCircle(cx, cy, sq * 0.15f, paint);
            }
        }
    }

    private void drawPieces(Canvas canvas) {
        for (int d = 0; d < 64; d++) {
            int b = flipped ? 63 - d : d;
            char ch = board[b];
            if (ch == 0) continue;
            if (dragging && b == downSquare) continue;
            Bitmap bmp = pieces.get(ch);
            if (bmp == null) continue;
            float x = boardLeft + (d % 8) * sq;
            float y = (d / 8) * sq;
            Rect dst = new Rect(
                    Math.round(x + sq * 0.04f), Math.round(y + sq * 0.04f),
                    Math.round(x + sq * 0.96f), Math.round(y + sq * 0.96f));
            canvas.drawBitmap(bmp, null, dst, paint);
        }
    }

    private void drawBadge(Canvas canvas) {
        if (badgeSquare < 0 || badgeGlyph == null || badgeGlyph.length() == 0) return;
        float cx = centerX(badgeSquare) + sq * 0.29f;
        float cy = centerY(badgeSquare) - sq * 0.29f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF1B1A18);
        canvas.drawCircle(cx, cy, sq * 0.19f, paint);
        paint.setColor(badgeColor);
        canvas.drawCircle(cx, cy, sq * 0.17f, paint);
        textPaint.setTextSize(sq * 0.19f);
        textPaint.setColor(0xFFFFFFFF);
        canvas.drawText(badgeGlyph, cx, cy + sq * 0.068f, textPaint);
    }

    private void drawDragged(Canvas canvas) {
        char ch = board[downSquare];
        Bitmap bmp = pieces.get(ch);
        if (bmp == null) return;
        float half = sq * 0.52f;
        RectF dst = new RectF(dragX - half, dragY - half, dragX + half, dragY + half);
        paint.setAlpha(220);
        canvas.drawBitmap(bmp, null, dst, paint);
        paint.setAlpha(255);
    }

    private void drawArrow(Canvas canvas) {
        int from = indexOf(bestArrow.substring(0, 2));
        int to = indexOf(bestArrow.substring(2, 4));
        if (from < 0 || to < 0) return;

        float x1 = centerX(from), y1 = centerY(from);
        float x2 = centerX(to), y2 = centerY(to);
        float dx = x2 - x1, dy = y2 - y1;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1) return;
        float ux = dx / len, uy = dy / len;
        float head = sq * 0.30f;
        float startX = x1 + ux * sq * 0.22f;
        float startY = y1 + uy * sq * 0.22f;
        float endX = x2 - ux * sq * 0.20f;
        float endY = y2 - uy * sq * 0.20f;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(sq * 0.13f);
        paint.setColor(0xCC7DBE4B);
        canvas.drawLine(startX, startY, endX - ux * head * 0.7f, endY - uy * head * 0.7f, paint);

        Path path = new Path();
        path.moveTo(endX, endY);
        path.lineTo(endX - ux * head - uy * head * 0.55f, endY - uy * head + ux * head * 0.55f);
        path.lineTo(endX - ux * head + uy * head * 0.55f, endY - uy * head - ux * head * 0.55f);
        path.close();
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPath(path, paint);
    }

    private void drawCoords(Canvas canvas) {
        textPaint.setTextSize(sq * 0.16f);
        for (int i = 0; i < 8; i++) {
            int file = flipped ? 7 - i : i;
            String letter = String.valueOf((char) ('a' + file));
            float x = boardLeft + i * sq + sq * 0.82f;
            float y = 8 * sq - sq * 0.08f;
            textPaint.setColor((file + 7) % 2 == 0 ? 0xAA3B4A2E : 0xAAEEEED2);
            canvas.drawText(letter, x, y, textPaint);

            int rank = flipped ? i + 1 : 8 - i;
            float ry = i * sq + sq * 0.17f;
            textPaint.setColor((rank + 8) % 2 == 0 ? 0xAA3B4A2E : 0xAAEEEED2);
            canvas.drawText(String.valueOf(rank), boardLeft + sq * 0.13f, ry, textPaint);
        }
    }

    private void fillSquare(Canvas canvas, int index) {
        int d = flipped ? 63 - index : index;
        float x = boardLeft + (d % 8) * sq;
        float y = (d / 8) * sq;
        canvas.drawRect(x, y, x + sq, y + sq, paint);
    }

    private float centerX(int index) {
        int d = flipped ? 63 - index : index;
        return boardLeft + (d % 8) * sq + sq / 2f;
    }

    private float centerY(int index) {
        int d = flipped ? 63 - index : index;
        return (d / 8) * sq + sq / 2f;
    }

    private boolean isTarget(int square) {
        for (int t : targets) if (t == square) return true;
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (sq <= 0) return false;
        float x = e.getX() - boardLeft;
        float y = e.getY();
        int file = (int) Math.floor(x / sq);
        int rank = (int) Math.floor(y / sq);
        boolean inside = x >= 0 && y >= 0 && file >= 0 && file < 8 && rank >= 0 && rank < 8;
        int d = inside ? rank * 8 + file : -1;
        int b = d < 0 ? -1 : (flipped ? 63 - d : d);

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (b < 0) return false;
                downSquare = b;
                dragging = false;
                downX = e.getX();
                downY = e.getY();
                dragX = e.getX();
                dragY = e.getY();
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                if (listener != null) listener.onSquareTap(b);
                return true;

            case MotionEvent.ACTION_MOVE:
                dragX = e.getX();
                dragY = e.getY();
                if (!dragging && (Math.abs(e.getX() - downX) > slop || Math.abs(e.getY() - downY) > slop)) {
                    dragging = true;
                }
                if (dragging) invalidate();
                return true;

            case MotionEvent.ACTION_UP:
                if (dragging) {
                    dragging = false;
                    if (b >= 0 && b != downSquare && isTarget(b) && listener != null) {
                        listener.onMove(downSquare, b);
                    }
                    downSquare = -1;
                    invalidate();
                } else {
                    downSquare = -1;
                }
                return true;

            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                downSquare = -1;
                invalidate();
                return true;
        }
        return true;
    }
}
