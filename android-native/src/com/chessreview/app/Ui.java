package com.chessreview.app;

import android.content.Context;
import android.util.TypedValue;

/** Палитра и мелкие хелперы — чтобы не тащить ресурсы и темы. */
public final class Ui {
    public static final int BG = 0xFF262421;
    public static final int PANEL = 0xFF302E2B;
    public static final int PANEL2 = 0xFF3B3936;
    public static final int LINE = 0xFF47443F;
    public static final int TEXT = 0xFFE9E7E3;
    public static final int MUTED = 0xFF9C9892;
    public static final int GREEN = 0xFF81B64C;
    public static final int GREEN_HI = 0xFF96C95C;
    public static final int GREEN_DARK = 0xFF6A9A3C;
    public static final int SQ_LIGHT = 0xFFEEEED2;
    public static final int SQ_DARK = 0xFF769656;

    public static final int C_BRILLIANT = 0xFF26C2A3;
    public static final int C_BEST = 0xFF81B64C;
    public static final int C_EXCELLENT = 0xFF96BC4B;
    public static final int C_GOOD = 0xFF8FAE7A;
    public static final int C_BOOK = 0xFFA88865;
    public static final int C_INACCURACY = 0xFFF7C045;
    public static final int C_MISTAKE = 0xFFE58F2A;
    public static final int C_BLUNDER = 0xFFCA3431;

    private Ui() {}

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static int sp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v,
                c.getResources().getDisplayMetrics()));
    }

    public static int classColor(String cls) {
        if ("brilliant".equals(cls)) return C_BRILLIANT;
        if ("best".equals(cls)) return C_BEST;
        if ("excellent".equals(cls)) return C_EXCELLENT;
        if ("good".equals(cls)) return C_GOOD;
        if ("book".equals(cls)) return C_BOOK;
        if ("inaccuracy".equals(cls)) return C_INACCURACY;
        if ("mistake".equals(cls)) return C_MISTAKE;
        if ("blunder".equals(cls)) return C_BLUNDER;
        return MUTED;
    }

    public static String classLabel(String cls) {
        if ("brilliant".equals(cls)) return "Блестящий";
        if ("best".equals(cls)) return "Лучший";
        if ("excellent".equals(cls)) return "Отличный";
        if ("good".equals(cls)) return "Хороший";
        if ("book".equals(cls)) return "Теория";
        if ("inaccuracy".equals(cls)) return "Неточность";
        if ("mistake".equals(cls)) return "Ошибка";
        if ("blunder".equals(cls)) return "Зевок";
        return "";
    }

    public static String classGlyph(String cls) {
        if ("brilliant".equals(cls)) return "!!";
        if ("best".equals(cls)) return "★";
        if ("excellent".equals(cls)) return "✓";
        if ("good".equals(cls)) return "✓";
        if ("book".equals(cls)) return "≡";
        if ("inaccuracy".equals(cls)) return "?!";
        if ("mistake".equals(cls)) return "?";
        if ("blunder".equals(cls)) return "??";
        return "";
    }
}
