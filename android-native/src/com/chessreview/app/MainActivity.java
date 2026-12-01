package com.chessreview.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.github.bhlangonijr.chesslib.Board;
import com.github.bhlangonijr.chesslib.Piece;
import com.github.bhlangonijr.chesslib.Side;
import com.github.bhlangonijr.chesslib.Square;
import com.github.bhlangonijr.chesslib.move.Move;
import com.github.bhlangonijr.chesslib.move.MoveGenerator;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Нативное приложение: разбор партии и свободная доска на чистом Android. */
public class MainActivity extends Activity {

    private static final int REQ_PICK_PGN = 1001;
    private static final int[] DEPTHS = {10, 12, 14, 16, 18};

    private SharedPreferences prefs;
    private int depth = 12;
    private boolean showArrows = true;
    private boolean showCoords = true;
    private boolean sound = true;
    private boolean autoAnalyze = true;

    private ExecutorService engineExec;
    private Engine engine;
    private Book book;
    private ToneGenerator tone;

    private Pgn.GameData game;
    private Review.Result review;
    private int ply;
    private volatile int gameGen;
    private volatile int freeGen;
    private volatile boolean analyzing;
    private volatile long lastProgressAt;
    private volatile long lastFreePost;

    private final Board freeBoardState = new Board();
    private final List<String> freeFens = new ArrayList<>();
    private final List<String> freeSans = new ArrayList<>();
    private final List<String> freeUcis = new ArrayList<>();
    private int freeSelected = -1;
    private int[] freeTargets = new int[0];
    private String freeLastUci;
    private String freeBestUci;

    private LinearLayout root;
    private ScrollView reviewScroll;
    private ScrollView boardScroll;
    private TextView tabReview;
    private TextView tabBoard;
    private TextView engineChip;

    private BoardView board;
    private TextView whiteName;
    private TextView blackName;
    private TextView resultText;
    private LinearLayout moveCard;
    private TextView moveTitle;
    private TextView moveSub;

    private LinearLayout importCard;
    private EditText pgnInput;
    private LinearLayout reviewCard;
    private TextView accWhiteNum;
    private TextView accBlackNum;
    private TextView openingName;
    private TextView analysisMeta;
    private EvalChart chart;
    private LinearLayout progressRow;
    private ProgressBar progressBar;
    private TextView progressText;
    private Button analyzeBtn;
    private LinearLayout moveList;
    private LinearLayout countsView;
    private final List<View> cellViews = new ArrayList<>();
    private final List<Integer> cellPlies = new ArrayList<>();
    private GradientDrawable cellActiveBg;

    private BoardView freeBoard;
    private TextView freeTurn;
    private TextView freeLines;
    private TextView freeStat;
    private TextView freeMoveList;
    private TextView fenCurrent;
    private EditText fenInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("cr.settings", MODE_PRIVATE);
        depth = prefs.getInt("depth", 12);
        showArrows = prefs.getBoolean("arrows", true);
        showCoords = prefs.getBoolean("coords", true);
        sound = prefs.getBoolean("sound", true);
        autoAnalyze = prefs.getBoolean("auto", true);

        engineExec = Executors.newSingleThreadExecutor();
        tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 45);

        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.PANEL);

        buildUi();
        renderPlayers();
        renderPosition();
        renderFree();

        setEngineChip("Stockfish 19 · запуск…", Ui.MUTED);
        engineExec.execute(new Runnable() {
            public void run() {
                try {
                    ensureEngine();
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            setEngineChip("Движок не запустился", Ui.C_BLUNDER);
                            toast("Движок не запустился: " + e.getMessage());
                        }
                    });
                }
            }
        });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        gameGen++;
        freeGen++;
        if (engineExec != null) engineExec.shutdownNow();
        if (engine != null) engine.close();
        if (tone != null) tone.release();
    }

    @Override
    public void onBackPressed() {
        if (boardScroll.getVisibility() == View.VISIBLE) {
            switchScreen(false);
            return;
        }
        if (analyzing) {
            cancelAnalysis();
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- UI

    private void buildUi() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);
        setContentView(root);

        root.addView(buildTopBar());

        FrameLayout content = new FrameLayout(this);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(content, clp);

        reviewScroll = buildReviewScreen();
        boardScroll = buildBoardScreen();
        content.addView(reviewScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        content.addView(boardScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        boardScroll.setVisibility(View.GONE);

        root.addView(buildTabBar());
    }

    private View buildTopBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.PANEL);
        int ph = Ui.dp(this, 12);
        int pv = Ui.dp(this, 8);
        bar.setPadding(ph, pv, ph, pv);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
        llp.rightMargin = Ui.dp(this, 8);
        bar.addView(logo, llp);

        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(names, nlp);

        TextView title = tv("Chess Review", 16, Ui.TEXT, true);
        names.addView(title);
        engineChip = tv("Stockfish 19 · запуск…", 10.5f, Ui.MUTED, false);
        names.addView(engineChip);

        TextView newBtn = iconButton("＋", "Новая партия");
        newBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                newGame();
            }
        });
        bar.addView(newBtn);

        TextView setBtn = iconButton("⚙", "Настройки");
        setBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openSettings();
            }
        });
        bar.addView(setBtn);

        return bar;
    }

    private TextView iconButton(String text, String desc) {
        TextView t = tv(text, 20, Ui.TEXT, false);
        t.setContentDescription(desc);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
        t.setClickable(true);
        return t;
    }

    private ScrollView buildReviewScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 10);
        col.setPadding(p, p, p, Ui.dp(this, 24));
        scroll.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout players = new LinearLayout(this);
        players.setOrientation(LinearLayout.HORIZONTAL);
        players.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(players);

        whiteName = tv("Белые", 12.5f, Ui.TEXT, true);
        whiteName.setSingleLine(true);
        whiteName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        players.addView(whiteName, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        resultText = tv("—", 12.5f, Ui.MUTED, true);
        resultText.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        players.addView(resultText);

        blackName = tv("Чёрные", 12.5f, Ui.TEXT, true);
        blackName.setSingleLine(true);
        blackName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        blackName.setGravity(Gravity.END);
        players.addView(blackName, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        board = new BoardView(this);
        board.setListener(new BoardView.Listener() {
            public void onSquareTap(int square) {
            }

            public void onMove(int from, int to) {
            }
        });
        board.setShowCoords(showCoords);
        board.setShowArrow(showArrows);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(this, 6);
        col.addView(board, blp);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams navlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navlp.topMargin = Ui.dp(this, 6);
        col.addView(nav, navlp);

        nav.addView(navButton("|<", "В начало", new View.OnClickListener() {
            public void onClick(View v) { goPly(0); }
        }), weightParams());
        nav.addView(navButton("◀", "Назад", new View.OnClickListener() {
            public void onClick(View v) { goPly(ply - 1); }
        }), weightParams());
        nav.addView(navButton("▶", "Вперёд", new View.OnClickListener() {
            public void onClick(View v) { goPly(ply + 1); }
        }), weightParams());
        nav.addView(navButton(">|", "В конец", new View.OnClickListener() {
            public void onClick(View v) { goPly(game == null ? 0 : game.plies.size()); }
        }), weightParams());
        nav.addView(navButton("⇅", "Перевернуть", new View.OnClickListener() {
            public void onClick(View v) {
                board.setFlipped(!board.isFlipped());
            }
        }), weightParams());

        moveCard = card();
        moveCard.setVisibility(View.GONE);
        moveTitle = tv("", 14.5f, Ui.TEXT, true);
        moveSub = tv("", 12, Ui.MUTED, false);
        moveSub.setPadding(0, Ui.dp(this, 4), 0, 0);
        moveCard.addView(moveTitle);
        moveCard.addView(moveSub);
        col.addView(moveCard);

        importCard = card();
        TextView importTitle = tv("Разбор партии", 16, Ui.TEXT, true);
        importCard.addView(importTitle);
        TextView importDesc = tv("Вставьте PGN, выберите файл или загрузите пример. "
                + "Анализ идёт на устройстве — без интернета.", 12, Ui.MUTED, false);
        importDesc.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 8));
        importCard.addView(importDesc);

        pgnInput = new EditText(this);
        pgnInput.setHint("[Event \"...\"]\n1. e4 e5 2. Nf3 Nc6 ...");
        pgnInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pgnInput.setTextColor(Ui.TEXT);
        pgnInput.setHintTextColor(Ui.MUTED);
        pgnInput.setBackground(makeBg(Ui.BG, 8));
        pgnInput.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        pgnInput.setMinLines(4);
        pgnInput.setMaxLines(10);
        pgnInput.setGravity(Gravity.TOP | Gravity.START);
        pgnInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pgnInput.setHorizontallyScrolling(false);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        importCard.addView(pgnInput, plp);

        LinearLayout importRow = new LinearLayout(this);
        importRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams irlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        irlp.topMargin = Ui.dp(this, 8);
        importCard.addView(importRow, irlp);

        Button loadBtn = btn("Разобрать", true);
        loadBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                importPgnText(pgnInput.getText().toString());
            }
        });
        importRow.addView(loadBtn, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));

        Button fileBtn = btn("Файл", false);
        fileBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pickFile();
            }
        });
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        flp.leftMargin = Ui.dp(this, 6);
        importRow.addView(fileBtn, flp);

        Button sampleBtn = btn("Пример", false);
        sampleBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                loadSample();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = Ui.dp(this, 6);
        importRow.addView(sampleBtn, slp);

        col.addView(importCard);

        reviewCard = card();
        reviewCard.setVisibility(View.GONE);
        col.addView(reviewCard);

        LinearLayout accRow = new LinearLayout(this);
        accRow.setOrientation(LinearLayout.HORIZONTAL);
        accRow.setGravity(Gravity.CENTER_VERTICAL);
        reviewCard.addView(accRow);

        LinearLayout whiteAcc = accuracyBadge("Белые");
        accRow.addView(whiteAcc);
        accWhiteNum = (TextView) whiteAcc.getChildAt(0);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 10), 0);
        accRow.addView(mid, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        openingName = tv("Разбор партии", 13, Ui.TEXT, true);
        openingName.setSingleLine(true);
        openingName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        mid.addView(openingName);
        analysisMeta = tv("Ещё не анализировалось", 10.5f, Ui.MUTED, false);
        mid.addView(analysisMeta);

        LinearLayout blackAcc = accuracyBadge("Чёрные");
        accRow.addView(blackAcc);
        accBlackNum = (TextView) blackAcc.getChildAt(0);

        chart = new EvalChart(this);
        chart.setListener(new EvalChart.Listener() {
            public void onSeek(int index) {
                goPly(index);
            }
        });
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 104));
        chlp.topMargin = Ui.dp(this, 10);
        reviewCard.addView(chart, chlp);

        analyzeBtn = btn("Анализировать", true);
        LinearLayout.LayoutParams alpm = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alpm.topMargin = Ui.dp(this, 8);
        analyzeBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                startAnalysis();
            }
        });
        reviewCard.addView(analyzeBtn, alpm);

        progressRow = new LinearLayout(this);
        progressRow.setOrientation(LinearLayout.HORIZONTAL);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        progressRow.setVisibility(View.GONE);
        LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prlp.topMargin = Ui.dp(this, 8);
        reviewCard.addView(progressRow, prlp);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgressTintList(ColorStateList.valueOf(Ui.GREEN));
        progressBar.setProgressBackgroundTintList(ColorStateList.valueOf(Ui.PANEL2));
        progressRow.addView(progressBar, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        progressText = tv("0%", 11, Ui.MUTED, false);
        progressText.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        progressRow.addView(progressText);

        Button cancelBtn = btn("Отмена", false, 11);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                cancelAnalysis();
            }
        });
        progressRow.addView(cancelBtn);

        moveList = new LinearLayout(this);
        moveList.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams mllp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mllp.topMargin = Ui.dp(this, 8);
        reviewCard.addView(moveList, mllp);

        countsView = new LinearLayout(this);
        countsView.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cvlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cvlp.topMargin = Ui.dp(this, 8);
        reviewCard.addView(countsView, cvlp);

        cellActiveBg = new GradientDrawable();
        cellActiveBg.setColor(0x2281B64C);
        cellActiveBg.setCornerRadius(Ui.dp(this, 6));
        cellActiveBg.setStroke(Ui.dp(this, 1), Ui.GREEN);

        return scroll;
    }

    private ScrollView buildBoardScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 10);
        col.setPadding(p, p, p, Ui.dp(this, 24));
        scroll.addView(col, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout players = new LinearLayout(this);
        players.setOrientation(LinearLayout.HORIZONTAL);
        players.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(players);

        TextView w = tv("Белые", 12.5f, Ui.TEXT, true);
        players.addView(w, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        freeTurn = tv("Ход белых", 12.5f, Ui.MUTED, true);
        players.addView(freeTurn);
        TextView b = tv("Чёрные", 12.5f, Ui.TEXT, true);
        b.setGravity(Gravity.END);
        players.addView(b, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        freeBoard = new BoardView(this);
        freeBoard.setShowCoords(showCoords);
        freeBoard.setShowArrow(showArrows);
        freeBoard.setListener(new BoardView.Listener() {
            public void onSquareTap(int square) {
                onFreeTap(square);
            }

            public void onMove(int from, int to) {
                tryFreeMove(from, to);
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(this, 6);
        col.addView(freeBoard, blp);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams navlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        navlp.topMargin = Ui.dp(this, 6);
        col.addView(nav, navlp);

        nav.addView(navButton("↶", "Отменить ход", new View.OnClickListener() {
            public void onClick(View v) { undoFreeMove(); }
        }), weightParams());
        nav.addView(navButton("⟲", "Начать заново", new View.OnClickListener() {
            public void onClick(View v) { resetFreeBoard(); }
        }), weightParams());
        nav.addView(navButton("FEN", "Скопировать FEN", new View.OnClickListener() {
            public void onClick(View v) { copyFen(); }
        }), weightParams());
        nav.addView(navButton("⇅", "Перевернуть", new View.OnClickListener() {
            public void onClick(View v) {
                freeBoard.setFlipped(!freeBoard.isFlipped());
            }
        }), weightParams());

        LinearLayout analysisCard = card();
        analysisCard.addView(tv("Анализ позиции", 15, Ui.TEXT, true));
        freeLines = tv("Движок думает…", 13, Ui.TEXT, false);
        freeLines.setTypeface(Typeface.MONOSPACE);
        freeLines.setPadding(0, Ui.dp(this, 6), 0, 0);
        freeLines.setMinHeight(Ui.dp(this, 36));
        analysisCard.addView(freeLines);
        freeStat = tv("", 10.5f, Ui.MUTED, false);
        freeStat.setPadding(0, Ui.dp(this, 4), 0, 0);
        analysisCard.addView(freeStat);
        col.addView(analysisCard);

        LinearLayout fenCard = card();
        fenCard.addView(tv("Позиция", 15, Ui.TEXT, true));
        LinearLayout fenRow = new LinearLayout(this);
        fenRow.setOrientation(LinearLayout.HORIZONTAL);
        fenRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams frlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frlp.topMargin = Ui.dp(this, 6);
        fenCard.addView(fenRow, frlp);

        fenInput = new EditText(this);
        fenInput.setHint("Вставьте FEN");
        fenInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        fenInput.setTextColor(Ui.TEXT);
        fenInput.setHintTextColor(Ui.MUTED);
        fenInput.setBackground(makeBg(Ui.BG, 8));
        fenInput.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        fenInput.setSingleLine(true);
        fenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        fenRow.addView(fenInput, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button fenOk = btn("OK", false, 12);
        LinearLayout.LayoutParams foklp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        foklp.leftMargin = Ui.dp(this, 6);
        fenOk.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                loadFen(fenInput.getText().toString().trim());
            }
        });
        fenRow.addView(fenOk, foklp);

        fenCurrent = tv("", 9.5f, Ui.MUTED, false);
        fenCurrent.setPadding(0, Ui.dp(this, 6), 0, 0);
        fenCard.addView(fenCurrent);
        col.addView(fenCard);

        LinearLayout movesCard = card();
        movesCard.addView(tv("Ходы", 15, Ui.TEXT, true));
        freeMoveList = tv("Пока нет ходов.", 13, Ui.TEXT, false);
        freeMoveList.setPadding(0, Ui.dp(this, 6), 0, 0);
        movesCard.addView(freeMoveList);
        col.addView(movesCard);

        return scroll;
    }

    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(Ui.PANEL);

        tabReview = tabButton("Разбор");
        tabReview.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { switchScreen(false); }
        });
        bar.addView(tabReview, new LinearLayout.LayoutParams(0,
                Ui.dp(this, 52), 1f));

        tabBoard = tabButton("Доска");
        tabBoard.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { switchScreen(true); }
        });
        bar.addView(tabBoard, new LinearLayout.LayoutParams(0,
                Ui.dp(this, 52), 1f));

        updateTabs();
        return bar;
    }

    private TextView tabButton(String text) {
        TextView t = tv(text, 13, Ui.MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        return t;
    }

    private void updateTabs() {
        boolean boardTab = boardScroll != null && boardScroll.getVisibility() == View.VISIBLE;
        tabReview.setTextColor(boardTab ? Ui.MUTED : Ui.GREEN_HI);
        tabBoard.setTextColor(boardTab ? Ui.GREEN_HI : Ui.MUTED);
    }

    private void switchScreen(boolean toBoard) {
        if (toBoard) {
            if (analyzing) {
                cancelAnalysis();
                toast("Анализ партии остановлен");
            }
            reviewScroll.setVisibility(View.GONE);
            boardScroll.setVisibility(View.VISIBLE);
            renderFree();
            runFreeAnalysis();
        } else {
            freeGen++;
            boardScroll.setVisibility(View.GONE);
            reviewScroll.setVisibility(View.VISIBLE);
        }
        updateTabs();
    }

    private TextView tv(String text, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button btn(String text, boolean primary) {
        return btn(text, primary, 13);
    }

    private Button btn(String text, boolean primary, float sizeSp) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        b.setTextColor(primary ? 0xFF16210E : Ui.TEXT);
        b.setBackground(makeBg(primary ? Ui.GREEN : Ui.PANEL2, 8));
        b.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        return b;
    }

    private Button navButton(String text, String desc, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        b.setTextColor(Ui.TEXT);
        b.setBackground(makeBg(Ui.PANEL2, 8));
        b.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setStateListAnimator(null);
        b.setContentDescription(desc);
        b.setOnClickListener(listener);
        return b;
    }

    private LinearLayout.LayoutParams weightParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(this, 3);
        lp.rightMargin = Ui.dp(this, 3);
        return lp;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(makeBg(Ui.PANEL, 12));
        int p = Ui.dp(this, 12);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 10);
        c.setLayoutParams(lp);
        return c;
    }

    private LinearLayout accuracyBadge(String label) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackground(makeBg(Ui.PANEL2, 8));
        int ph = Ui.dp(this, 10);
        int pv = Ui.dp(this, 6);
        box.setPadding(ph, pv, ph, pv);
        TextView num = tv("—", 18, Ui.TEXT, true);
        num.setGravity(Gravity.CENTER);
        box.addView(num);
        TextView lbl = tv(label, 9.5f, Ui.MUTED, false);
        lbl.setGravity(Gravity.CENTER);
        box.addView(lbl);
        return box;
    }

    private GradientDrawable makeBg(int color, int radiusDp) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(Ui.dp(this, radiusDp));
        return bg;
    }

    private void setEngineChip(String text, int color) {
        if (engineChip == null) return;
        engineChip.setText(text);
        engineChip.setTextColor(color);
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- game

    private void newGame() {
        gameGen++;
        analyzing = false;
        setAnalyzingUi(false);
        game = null;
        review = null;
        ply = 0;
        importCard.setVisibility(View.VISIBLE);
        moveCard.setVisibility(View.GONE);
        reviewCard.setVisibility(View.GONE);
        pgnInput.setText("");
        board.setPosition(START_FEN, null, null, -1);
        board.setEval(50);
        chart.clear();
        renderPlayers();
        renderMoveList();
        renderPosition();
        reviewScroll.smoothScrollTo(0, 0);
    }

    private static final String START_FEN =
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    private void renderPlayers() {
        String w = game != null && game.white != null ? game.white : "Белые";
        String b = game != null && game.black != null ? game.black : "Чёрные";
        whiteName.setText(w);
        blackName.setText(b);
        resultText.setText(game != null && game.result != null ? game.result : "—");
    }

    private void importPgnText(String text) {
        if (text == null || text.trim().length() == 0) {
            toast("Вставьте текст PGN");
            return;
        }
        final String pgn = text;
        toast("Читаю PGN…");
        new Thread(new Runnable() {
            public void run() {
                File f = null;
                try {
                    f = File.createTempFile("import", ".pgn", getCacheDir());
                    Writer w = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
                    w.write(pgn);
                    w.close();
                    final List<Pgn.GameData> games = Pgn.load(f);
                    if (games.isEmpty()) throw new Exception("в PGN не найдено партий");
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (games.size() == 1) {
                                loadGame(games.get(0));
                            } else {
                                showGamePicker(games);
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            toast("Не удалось прочитать PGN: " + e.getMessage());
                        }
                    });
                } finally {
                    if (f != null) f.delete();
                }
            }
        }).start();
    }

    private void showGamePicker(final List<Pgn.GameData> games) {
        String[] labels = new String[games.size()];
        for (int i = 0; i < games.size(); i++) {
            Pgn.GameData g = games.get(i);
            labels[i] = g.white + " — " + g.black + "  (" + g.result + ", " + g.plies.size() + " полуходов)";
        }
        new AlertDialog.Builder(this)
                .setTitle("Найдено партий: " + games.size())
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        loadGame(games.get(which));
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void loadGame(Pgn.GameData g) {
        gameGen++;
        analyzing = false;
        setAnalyzingUi(false);
        game = g;
        review = null;
        ply = 0;
        importCard.setVisibility(View.GONE);
        moveCard.setVisibility(View.VISIBLE);
        reviewCard.setVisibility(View.VISIBLE);
        renderPlayers();
        renderMoveList();
        renderAccuracy();
        renderCounts();
        chart.clear();
        openingName.setText("Разбор партии");
        analysisMeta.setText("Ещё не анализировалось");
        analyzeBtn.setText("Анализировать");
        renderPosition();
        reviewScroll.smoothScrollTo(0, 0);
        if (autoAnalyze) startAnalysis();
    }

    private void renderPosition() {
        if (game == null) {
            board.setPosition(START_FEN, null, null, -1);
            board.setEval(50);
            board.setBadge(-1, null, Ui.MUTED);
            moveCard.setVisibility(View.GONE);
            return;
        }
        String fen = ply == 0 ? game.startFen : game.plies.get(ply - 1).fenAfter;
        String last = ply > 0 ? game.plies.get(ply - 1).uci : null;
        String best = null;
        if (showArrows && review != null && ply < review.evals.size()) {
            Review.Ev ev = review.evals.get(ply);
            if (ev != null && isUci(ev.bestmove)) best = ev.bestmove;
        }
        board.setPosition(fen, last, best, checkSquare(fen));
        Review.Ev ev = review != null && ply < review.evals.size() ? review.evals.get(ply) : null;
        board.setEval(Review.winPercentOf(ev));
        if (review != null && ply > 0) {
            Review.Analyzed a = review.moves.get(ply - 1);
            board.setBadge(squareIndex(a.ply.uci.substring(2, 4)),
                    Ui.classGlyph(a.cls), Ui.classColor(a.cls));
        } else {
            board.setBadge(-1, null, Ui.MUTED);
        }
        chart.setCurrent(ply);
        renderMoveCard();
        highlightMoveList();
    }

    private void renderMoveCard() {
        if (game == null) {
            moveCard.setVisibility(View.GONE);
            return;
        }
        moveCard.setVisibility(View.VISIBLE);
        if (ply == 0) {
            moveTitle.setText("Начальная позиция");
            String sub = game.customStart ? "Позиция из FEN." : "Начало партии.";
            if (review != null && !review.evals.isEmpty()) {
                sub += "  Оценка: " + Review.formatEval(review.evals.get(0));
            }
            moveSub.setText(sub);
            return;
        }

        Pgn.Ply mv = game.plies.get(ply - 1);
        int num = moveNumber(mv.fenBefore);
        String dots = mv.color == 'w' ? "." : "...";
        String title = num + dots + " " + mv.san;
        Review.Analyzed a = review != null ? review.moves.get(ply - 1) : null;
        if (a != null) title += "   " + Ui.classGlyph(a.cls) + " " + Ui.classLabel(a.cls);
        moveTitle.setText(title);

        StringBuilder sub = new StringBuilder();
        if (review != null && ply < review.evals.size()) {
            sub.append("Оценка: ").append(Review.formatEval(review.evals.get(ply)));
        }
        if (a != null && isUci(a.before.bestmove) && !a.before.bestmove.equals(mv.uci)) {
            String san = uciToSan(mv.fenBefore, a.before.bestmove);
            if (san != null) {
                if (sub.length() > 0) sub.append("   ");
                sub.append("Лучше: ").append(san)
                        .append(" (").append(Review.formatEval(a.before)).append(")");
            }
        } else if (a != null && "best".equals(a.cls)) {
            if (sub.length() > 0) sub.append("   ");
            sub.append("Лучший ход по мнению движка.");
        } else if (a != null && "book".equals(a.cls)) {
            if (sub.length() > 0) sub.append("   ");
            sub.append("Дебютная теория.");
        }
        if (a == null) sub.append("Ход не анализировался.");
        moveSub.setText(sub.toString());
    }

    private void renderMoveList() {
        if (moveList == null) return;
        moveList.removeAllViews();
        cellViews.clear();
        cellPlies.clear();
        if (game == null) return;

        int n = game.plies.size();
        for (int i = 0; i < n; i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            moveList.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            Pgn.Ply white = game.plies.get(i);
            TextView num = tv(String.valueOf(moveNumber(white.fenBefore)), 11, Ui.MUTED, false);
            num.setGravity(Gravity.CENTER);
            row.addView(num, new LinearLayout.LayoutParams(Ui.dp(this, 30),
                    ViewGroup.LayoutParams.WRAP_CONTENT));

            row.addView(buildCell(i), new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (i + 1 < n) {
                row.addView(buildCell(i + 1), new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                row.addView(new View(this), new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
        }
    }

    private View buildCell(final int index) {
        Pgn.Ply mv = game.plies.get(index);
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 4);
        cell.setPadding(p, p, p, p);

        Review.Analyzed a = review != null && index < review.moves.size() ? review.moves.get(index) : null;
        TextView badge = tv(a != null ? Ui.classGlyph(a.cls) : "", 9, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(a != null ? Ui.classColor(a.cls) : 0xFF4A4741);
        bg.setCornerRadius(Ui.dp(this, 8));
        badge.setBackground(bg);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                Ui.dp(this, 17), Ui.dp(this, 17));
        blp.rightMargin = Ui.dp(this, 6);
        cell.addView(badge, blp);

        TextView san = tv(mv.san, 13, Ui.TEXT, false);
        san.setSingleLine(true);
        cell.addView(san);

        cell.setClickable(true);
        cell.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                goPly(index + 1);
            }
        });
        cellViews.add(cell);
        cellPlies.add(index + 1);
        return cell;
    }

    private void highlightMoveList() {
        for (int i = 0; i < cellViews.size(); i++) {
            boolean active = cellPlies.get(i) == ply;
            cellViews.get(i).setBackground(active ? cellActiveBg : null);
        }
    }

    private void renderAccuracy() {
        if (review == null) {
            accWhiteNum.setText("—");
            accBlackNum.setText("—");
            return;
        }
        accWhiteNum.setText(review.accW > 0 ? String.format(Locale.US, "%.1f", review.accW) : "—");
        accBlackNum.setText(review.accB > 0 ? String.format(Locale.US, "%.1f", review.accB) : "—");
    }

    private void renderCounts() {
        countsView.removeAllViews();
        if (review == null) return;
        addCountsRow("Белые", review.countsW);
        addCountsRow("Чёрные", review.countsB);
    }

    private void addCountsRow(String label, java.util.Map<String, Integer> counts) {
        String[] order = {"brilliant", "best", "inaccuracy", "mistake", "blunder"};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = Ui.dp(this, 4);
        countsView.addView(row, rlp);

        TextView lbl = tv(label, 11, Ui.MUTED, false);
        lbl.setPadding(0, 0, Ui.dp(this, 8), 0);
        row.addView(lbl);

        for (String cls : order) {
            Integer count = counts.get(cls);
            if (count == null || count == 0) continue;
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setBackground(makeBg(Ui.PANEL2, 9));
            pill.setPadding(Ui.dp(this, 5), Ui.dp(this, 3), Ui.dp(this, 7), Ui.dp(this, 3));

            TextView badge = tv(Ui.classGlyph(cls), 9, 0xFFFFFFFF, true);
            badge.setGravity(Gravity.CENTER);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Ui.classColor(cls));
            bg.setCornerRadius(Ui.dp(this, 7));
            badge.setBackground(bg);
            pill.addView(badge, new LinearLayout.LayoutParams(
                    Ui.dp(this, 15), Ui.dp(this, 15)));

            TextView num = tv(String.valueOf(count), 11, Ui.TEXT, true);
            num.setPadding(Ui.dp(this, 4), 0, 0, 0);
            pill.addView(num);

            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.rightMargin = Ui.dp(this, 5);
            row.addView(pill, plp);
        }
    }

    private void goPly(int target) {
        if (game == null) return;
        int n = game.plies.size();
        ply = Math.max(0, Math.min(n, target));
        renderPosition();
    }

    private void setAnalyzingUi(boolean on) {
        analyzeBtn.setVisibility(on ? View.GONE : View.VISIBLE);
        progressRow.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            progressBar.setProgress(0);
            progressText.setText("0%");
        }
    }

    // ---------------------------------------------------------------- analysis

    private synchronized Engine ensureEngine() throws Exception {
        if (engine != null && engine.isRunning()) return engine;
        if (engine != null) {
            engine.close();
            engine = null;
        }
        File bin = findEngineBinary();
        if (bin == null) {
            throw new Exception("нет бинарника Stockfish для этой архитектуры (нужен arm64)");
        }
        Engine e = new Engine();
        e.start(bin);
        engine = e;
        runOnUiThread(new Runnable() {
            public void run() {
                setEngineChip("Stockfish 19 · готов", Ui.GREEN_HI);
            }
        });
        return e;
    }

    private File findEngineBinary() {
        File dir = new File(getApplicationInfo().nativeLibraryDir);
        File f = new File(dir, "libstockfish.so");
        if (f.exists()) return f;
        File[] subs = dir.listFiles();
        if (subs != null) {
            for (File s : subs) {
                File g = new File(s, "libstockfish.so");
                if (g.exists()) return g;
            }
        }
        return null;
    }

    private void startAnalysis() {
        if (game == null) return;
        if (analyzing) {
            toast("Анализ уже идёт");
            return;
        }
        analyzing = true;
        final int gen = ++gameGen;
        final Pgn.GameData g = game;
        final int d = depth;
        setAnalyzingUi(true);
        analysisMeta.setText("Анализ…");
        engineExec.execute(new Runnable() {
            public void run() {
                analyzeGame(g, d, gen);
            }
        });
    }

    private void cancelAnalysis() {
        if (!analyzing) return;
        gameGen++;
        analyzing = false;
        setAnalyzingUi(false);
        toast("Анализ остановлен");
    }

    private void analyzeGame(Pgn.GameData g, int d, int gen) {
        long started = System.currentTimeMillis();
        try {
            Engine eng = ensureEngine();
            Book.Scan scan = null;
            if (!g.customStart) {
                try {
                    if (book == null) book = Book.load(getAssets());
                    scan = book.scan(g.plies);
                } catch (Exception ignored) {
                }
            }
            final int total = g.plies.size() + 1;
            final Review.Ev[] evs = new Review.Ev[total];

            for (int i = 0; i < total; i++) {
                if (gen != gameGen) return;
                if (i > 0 && g.plies.get(i - 1).terminal != 0) {
                    evs[i] = terminalEval(g.plies.get(i - 1));
                } else {
                    String fen = i == 0 ? g.startFen : g.plies.get(i - 1).fenAfter;
                    final int index = i;
                    Engine.Result r = eng.analyze(fen, d, 1, new Engine.InfoListener() {
                        public void onInfo(Engine.Line line) {
                            postProgress(gen, index, total, line.depth);
                        }
                    }, new Engine.Canceller() {
                        public boolean isCancelled() {
                            return gen != gameGen;
                        }
                    });
                    if (gen != gameGen) return;
                    evs[i] = normalize(r, fen);
                }
                postProgress(gen, i + 1, total, d);
            }

            Review.Result res = Review.analyze(g.plies, evs,
                    scan == null ? null : scan.flags,
                    scan == null ? null : scan.name, d);
            res.openingEco = scan == null ? null : scan.eco;
            res.duration = (System.currentTimeMillis() - started) / 1000.0;

            final Review.Result fres = res;
            runOnUiThread(new Runnable() {
                public void run() {
                    if (gen != gameGen) return;
                    analyzing = false;
                    setAnalyzingUi(false);
                    applyReview(fres);
                    toast("Готово: глубина " + fres.depth + ", "
                            + String.format(Locale.US, "%.1f", fres.duration) + " с");
                }
            });
        } catch (final Exception e) {
            runOnUiThread(new Runnable() {
                public void run() {
                    if (gen != gameGen) return;
                    analyzing = false;
                    setAnalyzingUi(false);
                    analysisMeta.setText("Ошибка анализа");
                    toast("Ошибка анализа: " + e.getMessage());
                }
            });
        }
    }

    private void postProgress(final int gen, final int done, final int total, final int dnow) {
        long now = System.currentTimeMillis();
        if (done < total && now - lastProgressAt < 220) return;
        lastProgressAt = now;
        runOnUiThread(new Runnable() {
            public void run() {
                if (gen != gameGen) return;
                int pct = Math.round(done * 100f / total);
                progressBar.setMax(100);
                progressBar.setProgress(pct);
                progressText.setText(pct + "% · " + done + "/" + total + " · глубина " + dnow);
                analysisMeta.setText("Анализ: ход " + done + " из " + total);
            }
        });
    }

    private void applyReview(Review.Result res) {
        review = res;
        renderAccuracy();
        renderCounts();
        renderMoveList();
        chart.setData(res.evals, res.moves);
        openingName.setText(res.opening != null ? res.opening : "Дебют не определён");
        String meta = "Глубина " + res.depth + " · "
                + String.format(Locale.US, "%.1f", res.duration) + " с";
        if (res.openingEco != null && res.openingEco.length() > 0) meta = res.openingEco + " · " + meta;
        analysisMeta.setText(meta);
        analyzeBtn.setText("Переанализировать");
        renderPosition();
    }

    private static Review.Ev terminalEval(Pgn.Ply p) {
        Review.Ev e = new Review.Ev();
        e.depth = 0;
        e.terminal = true;
        if (p.terminal == 'm') {
            int sign = p.winner == 'w' ? 1 : -1;
            e.cp = sign * Review.MATE_CP;
            e.mate = sign;
            e.mate0 = true;
        } else {
            e.cp = 0;
        }
        return e;
    }

    private static Review.Ev normalize(Engine.Result r, String fen) {
        Review.Ev e = new Review.Ev();
        String[] parts = fen.split(" ");
        int turn = parts.length > 1 && "b".equals(parts[1]) ? -1 : 1;
        if (r != null && r.line != null) {
            Engine.Line l = r.line;
            e.depth = l.depth;
            if ("cp".equals(l.type)) {
                e.cp = l.value * turn;
                if (Math.abs(e.cp) > 2000) e.cp = (e.cp > 0 ? 1 : -1) * 2000;
            } else if ("mate".equals(l.type)) {
                int m = l.value == 0 ? -1 : l.value;
                e.mate = m * turn;
                e.mate0 = l.value == 0;
                e.cp = (e.mate > 0 ? 1 : -1) * (Review.MATE_CP - Math.abs(e.mate) * 10);
            }
            e.bestmove = l.best;
        }
        if (!isUci(e.bestmove) && r != null && isUci(r.bestmove)) e.bestmove = r.bestmove;
        if (!isUci(e.bestmove)) e.bestmove = null;
        return e;
    }

    private static boolean isUci(String s) {
        if (s == null || s.length() < 4 || s.length() > 5) return false;
        if (s.charAt(0) < 'a' || s.charAt(0) > 'h') return false;
        if (s.charAt(1) < '1' || s.charAt(1) > '8') return false;
        if (s.charAt(2) < 'a' || s.charAt(2) > 'h') return false;
        if (s.charAt(3) < '1' || s.charAt(3) > '8') return false;
        return true;
    }

    private String uciToSan(String fen, String uci) {
        try {
            Board b = new Board();
            b.loadFromFen(fen);
            Move m = Pgn.findUci(b, uci);
            if (m == null) return null;
            return San.of(b, m);
        } catch (Exception e) {
            return null;
        }
    }

    private static int moveNumber(String fen) {
        try {
            String[] p = fen.split(" ");
            return Integer.parseInt(p[5]);
        } catch (Exception e) {
            return 1;
        }
    }

    private int checkSquare(String fen) {
        try {
            Board b = new Board();
            b.loadFromFen(fen);
            if (!b.isKingAttacked()) return -1;
            Square k = b.getKingSquare(b.getSideToMove());
            return Pgn.index(k);
        } catch (Exception e) {
            return -1;
        }
    }

    private static int squareIndex(String square) {
        int file = square.charAt(0) - 'a';
        int rank = square.charAt(1) - '1';
        return (7 - rank) * 8 + file;
    }

    // ---------------------------------------------------------------- free board

    private void onFreeTap(int sq) {
        Piece p = freeBoardState.getPiece(Pgn.square(sq));
        boolean own = p != Piece.NONE && p.getPieceSide() == freeBoardState.getSideToMove();
        if (freeSelected >= 0) {
            if (own) {
                selectFree(sq);
                return;
            }
            for (int t : freeTargets) {
                if (t == sq) {
                    tryFreeMove(freeSelected, sq);
                    return;
                }
            }
            clearFreeSelection();
            return;
        }
        if (own) selectFree(sq);
    }

    private void selectFree(int sq) {
        Square from = Pgn.square(sq);
        List<Move> legal = MoveGenerator.generateLegalMoves(freeBoardState);
        List<Integer> targets = new ArrayList<>();
        for (Move m : legal) {
            if (m.getFrom() != from) continue;
            int idx = Pgn.index(m.getTo());
            if (!targets.contains(idx)) targets.add(idx);
        }
        int[] arr = new int[targets.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = targets.get(i);
        freeSelected = sq;
        freeTargets = arr;
        freeBoard.setSelection(sq, arr);
    }

    private void clearFreeSelection() {
        freeSelected = -1;
        freeTargets = new int[0];
        freeBoard.setSelection(-1, null);
    }

    private void tryFreeMove(int from, int to) {
        Square f = Pgn.square(from);
        Square t = Pgn.square(to);
        List<Move> hits = new ArrayList<>();
        for (Move m : MoveGenerator.generateLegalMoves(freeBoardState)) {
            if (m.getFrom() == f && m.getTo() == t) hits.add(m);
        }
        if (hits.isEmpty()) {
            clearFreeSelection();
            return;
        }
        if (hits.size() > 1) {
            showPromotion(hits);
            return;
        }
        applyFreeMove(hits.get(0));
    }

    private void showPromotion(final List<Move> hits) {
        final String[] labels = {"Ферзь", "Ладья", "Слон", "Конь"};
        final char[] letters = {'q', 'r', 'b', 'n'};
        new AlertDialog.Builder(this)
                .setTitle("Превращение пешки")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface dialog, int which) {
                        char want = letters[which];
                        for (Move m : hits) {
                            if (m.getPromotion() != Piece.NONE
                                    && Pgn.promoLetter(m.getPromotion().getPieceType()) == want) {
                                applyFreeMove(m);
                                return;
                            }
                        }
                    }
                })
                .show();
    }

    private void applyFreeMove(Move m) {
        freeFens.add(freeBoardState.getFen());
        freeSans.add(San.of(freeBoardState, m));
        freeUcis.add(Pgn.uci(m));
        freeBoardState.doMove(m);
        freeLastUci = Pgn.uci(m);
        freeBestUci = null;
        clearFreeSelection();
        playSound();
        renderFree();
        runFreeAnalysis();
    }

    private void undoFreeMove() {
        if (freeFens.isEmpty()) return;
        String fen = freeFens.remove(freeFens.size() - 1);
        freeSans.remove(freeSans.size() - 1);
        freeUcis.remove(freeUcis.size() - 1);
        freeBoardState.loadFromFen(fen);
        freeLastUci = freeUcis.isEmpty() ? null : freeUcis.get(freeUcis.size() - 1);
        freeBestUci = null;
        clearFreeSelection();
        renderFree();
        runFreeAnalysis();
    }

    private void resetFreeBoard() {
        freeFens.clear();
        freeSans.clear();
        freeUcis.clear();
        freeBoardState.clear();
        freeBoardState.loadFromFen(START_FEN);
        freeLastUci = null;
        freeBestUci = null;
        clearFreeSelection();
        renderFree();
        runFreeAnalysis();
    }

    private void loadFen(String fen) {
        if (fen.length() == 0) return;
        try {
            Board probe = new Board();
            probe.loadFromFen(fen);
            freeBoardState.loadFromFen(fen);
            freeFens.clear();
            freeSans.clear();
            freeUcis.clear();
            freeLastUci = null;
            freeBestUci = null;
            clearFreeSelection();
            hideKeyboard();
            renderFree();
            runFreeAnalysis();
        } catch (Exception e) {
            toast("Некорректный FEN");
        }
    }

    private void copyFen() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("FEN", freeBoardState.getFen()));
        toast("FEN скопирован");
    }

    private void renderFree() {
        String fen = freeBoardState.getFen();
        freeBoard.setPosition(fen, freeLastUci, freeBestUci, checkSquare(fen));
        freeBoard.setEval(50);
        freeTurn.setText(freeBoardState.getSideToMove() == Side.WHITE ? "Ход белых" : "Ход чёрных");
        fenCurrent.setText(fen);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < freeSans.size(); i += 2) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(i / 2 + 1).append(". ").append(freeSans.get(i));
            if (i + 1 < freeSans.size()) sb.append(' ').append(freeSans.get(i + 1));
        }
        freeMoveList.setText(sb.length() == 0 ? "Пока нет ходов." : sb.toString());
    }

    private void runFreeAnalysis() {
        final int gen = ++freeGen;
        final String fen = freeBoardState.getFen();
        freeLines.setText("Движок думает…");
        freeStat.setText("");
        engineExec.execute(new Runnable() {
            public void run() {
                try {
                    Engine eng = ensureEngine();
                    Engine.Result r = eng.analyze(fen, 20, 1, new Engine.InfoListener() {
                        public void onInfo(Engine.Line line) {
                            if (gen != freeGen) return;
                            long now = System.currentTimeMillis();
                            if (now - lastFreePost < 200) return;
                            lastFreePost = now;
                            final Review.Ev ev = lineEv(line, fen);
                            final String text = Review.formatEval(ev);
                            final String san = San.pvToSan(fen, firstTokens(line.pv, 10));
                            final String best = line.best;
                            final int dnow = line.depth;
                            runOnUiThread(new Runnable() {
                                public void run() {
                                    if (gen != freeGen) return;
                                    freeLines.setText(text + (san.length() > 0 ? "  " + san : ""));
                                    freeStat.setText("Глубина " + dnow);
                                    freeBoard.setEval(Review.winPercentOf(ev));
                                    if (showArrows && isUci(best)) {
                                        freeBestUci = best;
                                        freeBoard.setPosition(fen, freeLastUci, best, checkSquare(fen));
                                    }
                                }
                            });
                        }
                    }, new Engine.Canceller() {
                        public boolean isCancelled() {
                            return gen != freeGen;
                        }
                    });
                    if (gen != freeGen || r == null || r.line == null) return;
                    final Review.Ev ev = lineEv(r.line, fen);
                    final String text = Review.formatEval(ev);
                    final String san = San.pvToSan(fen, firstTokens(r.line.pv, 10));
                    final String best = isUci(r.line.best) ? r.line.best : (isUci(r.bestmove) ? r.bestmove : null);
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (gen != freeGen) return;
                            freeLines.setText(text + (san.length() > 0 ? "  " + san : ""));
                            freeStat.setText("Глубина " + r.line.depth);
                            freeBoard.setEval(Review.winPercentOf(ev));
                            if (showArrows && best != null) {
                                freeBestUci = best;
                                freeBoard.setPosition(fen, freeLastUci, best, checkSquare(fen));
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        public void run() {
                            if (gen != freeGen) return;
                            freeLines.setText("Движок недоступен");
                            freeStat.setText(e.getMessage());
                        }
                    });
                }
            }
        });
    }

    private static Review.Ev lineEv(Engine.Line line, String fen) {
        String[] parts = fen.split(" ");
        int turn = parts.length > 1 && "b".equals(parts[1]) ? -1 : 1;
        Review.Ev e = new Review.Ev();
        e.depth = line.depth;
        if ("cp".equals(line.type)) {
            e.cp = line.value * turn;
            if (Math.abs(e.cp) > 2000) e.cp = (e.cp > 0 ? 1 : -1) * 2000;
        } else if ("mate".equals(line.type)) {
            int m = line.value == 0 ? -1 : line.value;
            e.mate = m * turn;
            e.mate0 = line.value == 0;
            e.cp = (e.mate > 0 ? 1 : -1) * (Review.MATE_CP - Math.abs(e.mate) * 10);
        }
        return e;
    }

    private static String firstTokens(String pv, int n) {
        if (pv == null || pv.length() == 0) return "";
        String[] t = pv.split(" ");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.length && i < n; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(t[i]);
        }
        return sb.toString();
    }

    private void playSound() {
        if (!sound || tone == null) return;
        try {
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 55);
        } catch (Exception ignored) {
        }
    }

    private void hideKeyboard() {
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View v = getCurrentFocus();
            if (imm != null && v != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- misc

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_PICK_PGN);
        } catch (Exception e) {
            toast("Не найден файловый менеджер");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_PGN || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            String text = new String(bos.toByteArray(), "UTF-8");
            if (text.length() > 0 && text.charAt(0) == '\uFEFF') text = text.substring(1);
            importPgnText(text);
        } catch (Exception e) {
            toast("Не удалось открыть файл: " + e.getMessage());
        }
    }

    private void loadSample() {
        try {
            InputStream in = getAssets().open("sample.pgn");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            String text = new String(bos.toByteArray(), "UTF-8");
            pgnInput.setText(text);
            importPgnText(text);
        } catch (Exception e) {
            toast("Не удалось загрузить пример: " + e.getMessage());
        }
    }

    private void openSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        box.setPadding(p, Ui.dp(this, 6), p, p);

        TextView depthLabel = tv("Глубина анализа", 13, Ui.TEXT, true);
        box.addView(depthLabel);

        LinearLayout depthRow = new LinearLayout(this);
        depthRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams drlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drlp.topMargin = Ui.dp(this, 6);
        drlp.bottomMargin = Ui.dp(this, 10);
        box.addView(depthRow, drlp);

        final Button[] depthButtons = new Button[DEPTHS.length];
        for (int i = 0; i < DEPTHS.length; i++) {
            final int d = DEPTHS[i];
            final Button b = btn(String.valueOf(d), d == depth, 12);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    depth = d;
                    prefs.edit().putInt("depth", d).apply();
                    for (int j = 0; j < DEPTHS.length; j++) {
                        styleDepthButton(depthButtons[j], DEPTHS[j] == depth);
                    }
                    if (game != null) toast("Глубина изменена — запустите анализ заново");
                }
            });
            depthButtons[i] = b;
            depthRow.addView(b, weightParams());
        }

        CheckBox arrows = checkBox("Показывать стрелку лучшего хода", showArrows);
        arrows.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton v, boolean checked) {
                showArrows = checked;
                prefs.edit().putBoolean("arrows", checked).apply();
                board.setShowArrow(checked);
                freeBoard.setShowArrow(checked);
                renderPosition();
                if (!checked) freeBoard.setPosition(freeBoardState.getFen(), freeLastUci, null,
                        checkSquare(freeBoardState.getFen()));
            }
        });
        box.addView(arrows);

        CheckBox coords = checkBox("Координаты на доске", showCoords);
        coords.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton v, boolean checked) {
                showCoords = checked;
                prefs.edit().putBoolean("coords", checked).apply();
                board.setShowCoords(checked);
                freeBoard.setShowCoords(checked);
            }
        });
        box.addView(coords);

        CheckBox auto = checkBox("Автоматически разбирать новую партию", autoAnalyze);
        auto.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton v, boolean checked) {
                autoAnalyze = checked;
                prefs.edit().putBoolean("auto", checked).apply();
            }
        });
        box.addView(auto);

        CheckBox snd = checkBox("Звук ходов", sound);
        snd.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(android.widget.CompoundButton v, boolean checked) {
                sound = checked;
                prefs.edit().putBoolean("sound", checked).apply();
            }
        });
        box.addView(snd);

        new AlertDialog.Builder(this)
                .setTitle("Настройки")
                .setView(box)
                .setPositiveButton("Готово", null)
                .show();
    }

    private void styleDepthButton(Button b, boolean active) {
        b.setTextColor(active ? 0xFF16210E : Ui.TEXT);
        b.setBackground(makeBg(active ? Ui.GREEN : Ui.PANEL2, 8));
    }

    private CheckBox checkBox(String text, boolean checked) {
        CheckBox c = new CheckBox(this);
        c.setText(text);
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        c.setTextColor(Ui.TEXT);
        c.setChecked(checked);
        c.setButtonTintList(ColorStateList.valueOf(Ui.GREEN));
        c.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        return c;
    }
}
