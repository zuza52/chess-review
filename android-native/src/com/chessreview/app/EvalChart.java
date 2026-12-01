package com.chessreview.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** График оценки партии: вероятность победы белых по ходам + метки ошибок. */
public class EvalChart extends View {

    public interface Listener {
        void onSeek(int ply);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path line = new Path();
    private final Path area = new Path();
    private final List<Review.Ev> evals = new ArrayList<>();
    private final List<Review.Analyzed> moves = new ArrayList<>();
    private final float pad;
    private int current;
    private Listener listener;

    public EvalChart(Context context) {
        super(context);
        pad = Ui.dp(context, 6);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public void setData(List<Review.Ev> evs, List<Review.Analyzed> analyzed) {
        evals.clear();
        moves.clear();
        if (evs != null) evals.addAll(evs);
        if (analyzed != null) moves.addAll(analyzed);
        invalidate();
    }

    public void clear() {
        evals.clear();
        moves.clear();
        current = 0;
        invalidate();
    }

    public void setCurrent(int ply) {
        current = ply;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 2 || h <= 2) return;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 1));
        paint.setPathEffect(new DashPathEffect(new float[]{Ui.dp(getContext(), 3), Ui.dp(getContext(), 4)}, 0));
        paint.setColor(0x55FFFFFF);
        canvas.drawLine(pad, h / 2f, w - pad, h / 2f, paint);
        paint.setPathEffect(null);

        int n = evals.size();
        if (n < 2) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.MUTED);
            paint.setTextSize(Ui.sp(getContext(), 11));
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("График появится после анализа", w / 2f, h / 2f - pad, paint);
            return;
        }

        float innerW = w - pad * 2;
        float innerH = h - pad * 2;
        line.reset();
        area.reset();
        float[] xs = new float[n];
        for (int i = 0; i < n; i++) {
            float x = pad + innerW * i / (n - 1f);
            float pct = (float) (Review.winPercentOf(evals.get(i)) / 100.0);
            float y = pad + innerH * (1f - pct);
            xs[i] = x;
            if (i == 0) {
                line.moveTo(x, y);
                area.moveTo(x, h - pad);
                area.lineTo(x, y);
            } else {
                line.lineTo(x, y);
                area.lineTo(x, y);
            }
        }
        area.lineTo(xs[n - 1], h - pad);
        area.close();

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x3381B64C);
        canvas.drawPath(area, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Ui.dp(getContext(), 2));
        paint.setColor(Ui.GREEN);
        canvas.drawPath(line, paint);

        for (int i = 0; i < moves.size(); i++) {
            Review.Analyzed a = moves.get(i);
            if (a.cls == null) continue;
            if (!("inaccuracy".equals(a.cls) || "mistake".equals(a.cls) || "blunder".equals(a.cls))) continue;
            int idx = i + 1;
            if (idx >= n) break;
            float pct = (float) (Review.winPercentOf(evals.get(idx)) / 100.0);
            float x = pad + innerW * idx / (n - 1f);
            float y = pad + innerH * (1f - pct);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Ui.classColor(a.cls));
            canvas.drawCircle(x, y, Ui.dp(getContext(), 2.5f), paint);
        }

        if (current >= 0 && current < n) {
            float x = pad + innerW * current / (n - 1f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dp(getContext(), 1.5f));
            paint.setColor(0xCCFFFFFF);
            canvas.drawLine(x, pad, x, h - pad, paint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;
        int n = evals.size();
        if (n < 2 || listener == null) return true;
        float innerW = getWidth() - pad * 2;
        if (innerW <= 0) return true;
        float rel = (e.getX() - pad) / innerW;
        int idx = Math.round(rel * (n - 1));
        if (idx < 0) idx = 0;
        if (idx > n - 1) idx = n - 1;
        listener.onSeek(idx);
        return true;
    }
}
