package app.smartprinter;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * SmartPrinter v2 — l'imprimante de la maison, en local, sans cloud.
 *
 * Refonte complète de l'interface (navigation flottante, mode sombre,
 * anneaux d'encre, aperçu de scan page par page, PDF multi-pages, contrôle
 * avant impression), mais exactement les mêmes appels réseau que la v1 qui
 * marche sur la vraie imprimante : PrinterApi.fetch, Escl.scan, Ipp, mêmes
 * clés de préférences, même dossier Téléchargements / SmartPrinter Scans.
 *
 * Tous les textes visibles viennent d'I18n (fr / en / es, langue de
 * l'appareil), tous les états bruts passent par StatusText. Les codes bruts
 * ne s'affichent que dans le Diagnostic.
 */
public class MainActivity extends Activity {

    private static final int REQ_FILE = 42;
    private static final long CHECK_FRESH_MS = 120000L; // un contrôle vaut 2 minutes

    private static final int TAB_HOME = 0, TAB_SCAN = 1, TAB_PRINT = 2, TAB_MORE = 3;
    private static final int MORE_MENU = 0, MORE_SETTINGS = 1, MORE_DIAG = 2, MORE_ABOUT = 3;
    private static final int BTN_PRIMARY = 0, BTN_SECONDARY = 1, BTN_GHOST = 2, BTN_DANGER = 3;

    // Pages scannées : statiques pour survivre aux changements d'onglet et à
    // une recréation d'activité (bascule clair/sombre), pas à la mort du
    // processus. On garde les octets JPEG d'origine, jamais des Bitmap pleins.
    private static final List<byte[]> scanPages = new ArrayList<byte[]>();
    private static boolean scanning = false;
    private static String scanPhase = "scan_sending";

    private SharedPreferences prefs;
    private FrameLayout root;
    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout navBar;
    private View overlay;

    private int tab = TAB_HOME;
    private int morePage = MORE_MENU;
    private boolean dark;

    private PrinterApi.Info lastInfo;
    private String lastInfoIp = "";
    private boolean homeLoading = false;
    private boolean deviceExpanded = false;
    private int homeGen = 0;

    private int scanSource = 0;      // 0 vitre, 1 chargeur
    private int scanDpiIdx = 1;      // 200 / 300 / 600
    private int scanColorIdx = 0;    // 0 couleur, 1 gris
    private String scanError = "";
    private String savedMessage = "";
    private final ArrayList<Uri> savedUris = new ArrayList<Uri>();
    private String savedMime = "";
    private String savedName = "";
    private TextView scanStatusView;
    private final IdentityHashMap<byte[], Bitmap> thumbCache = new IdentityHashMap<byte[], Bitmap>();

    private Uri chosenFile;
    private String chosenName = "";
    private String chosenType = "";
    private Bitmap chosenThumb;

    // Contrôle avant impression et suivi du travail.
    private Preflight.Result preflight;
    private long preflightAt = 0;
    private String preflightIp = "";
    private boolean checkRunning = false;
    private final List<String> checkLog = new ArrayList<String>();
    private LinearLayout checkLogBox;
    private boolean printing = false;
    private String printLive = "";
    private TextView printLiveView;
    private String printOutcome = "";
    private int printOutcomeKind = -1; // outcome Preflight, -1 = rien à montrer
    private boolean printOutcomeNote = false;

    private String diagnosticReport = "";
    private boolean diagRunning = false;
    private String lastRawDetail = ""; // dernier détail brut, Diagnostic uniquement
    private String scanFallbackDetail = ""; // repli PDF du scan en cours, Diagnostic uniquement

    // --------------------------------------------------------------- palette
    // Bleu nuit et turquoise du logo, déclinés en clair et en sombre.

    private int cBg, cSurface, cSurface2, cTrack, cBorder, cText, cMuted;
    private int cNavy, cNavy2, cAccent, cAccentBright, cAccentSoft, cOnPrimary;
    private int cPrimaryFrom, cPrimaryTo, cDanger, cDangerSoft, cWarn, cWarnSoft;
    private int cOk, cOkSoft, cRipple;

    private void applyPalette() {
        if (dark) {
            cBg = 0xFF071726; cSurface = 0xFF0F263C; cSurface2 = 0xFF17344E;
            cTrack = 0xFF1D3D58; cBorder = 0xFF1E3E5A; cText = 0xFFF0F6FA;
            cMuted = 0xFFA9BFD0; cNavy = 0xFF0E3354; cNavy2 = 0xFF0B4A56;
            cAccent = 0xFF55E0C2; cAccentBright = 0xFF55E0C2; cAccentSoft = 0xFF11413F;
            cPrimaryFrom = 0xFF18B7A5; cPrimaryTo = 0xFF20B7E6; cOnPrimary = 0xFF04222E;
            cDanger = 0xFFFF9D92; cDangerSoft = 0xFF3E1E24;
            cWarn = 0xFFFFC53D; cWarnSoft = 0xFF3A2E14;
            cOk = 0xFF55E0C2; cOkSoft = 0xFF11413F; cRipple = 0x33FFFFFF;
        } else {
            cBg = 0xFFEDF2F6; cSurface = 0xFFFFFFFF; cSurface2 = 0xFFE3ECF3;
            cTrack = 0xFFDCE7EF; cBorder = 0xFFD8E3EC; cText = 0xFF0B2237;
            cMuted = 0xFF4E6779; cNavy = 0xFF0C2B4A; cNavy2 = 0xFF0E5A6E;
            cAccent = 0xFF0A6E60; cAccentBright = 0xFF18B7A5; cAccentSoft = 0xFFD6F0E9;
            cPrimaryFrom = 0xFF0C3A5E; cPrimaryTo = 0xFF0B7F6F; cOnPrimary = 0xFFFFFFFF;
            cDanger = 0xFFB3261E; cDangerSoft = 0xFFFBE7E4;
            cWarn = 0xFF8A5500; cWarnSoft = 0xFFFFF1D6;
            cOk = 0xFF0A6E60; cOkSoft = 0xFFD6F0E9; cRipple = 0x220C2B4A;
        }
    }

    private int levelColor(int level) { // 1 vert, 2 orange, 3 rouge
        if (level == Preflight.GREEN) return cOk;
        if (level == Preflight.ORANGE) return cWarn;
        if (level == Preflight.RED) return cDanger;
        return cMuted;
    }

    private int levelDot(int level) {
        if (level == Preflight.GREEN) return 0xFF18B7A5;
        if (level == Preflight.ORANGE) return 0xFFF0A020;
        if (level == Preflight.RED) return 0xFFE5483C;
        return 0xFF8CA2B5;
    }

    private int statusDot(int kind) { // StatusText : 0 inconnu 1 ok 2 occupé 3 avert. 4 erreur
        if (kind == 1) return 0xFF55E0C2;
        if (kind == 2) return 0xFF20B7E6;
        if (kind == 3) return 0xFFFFC53D;
        if (kind == 4) return 0xFFFF7A6B;
        return 0xFF8CA2B5;
    }

    // ---------------------------------------------------------- petits outils

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String t(String key) { return I18n.t(key); }

    private String t(String key, Object... args) { return I18n.t(key, args); }

    private Locale locale() {
        String l = I18n.language();
        return (l == null || l.isEmpty()) ? Locale.ENGLISH : new Locale(l);
    }

    private String fmt(long n) {
        return NumberFormat.getIntegerInstance(locale()).format(n);
    }

    private String ip() {
        return prefs.getString("ip", "").trim();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void runAsync(Runnable work) {
        Executors.newSingleThreadExecutor().execute(work);
    }

    private void ui(Runnable r) { runOnUiThread(r); }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private View spacer(int h) {
        View v = new View(this);
        v.setLayoutParams(lp(1, dp(h)));
        return v;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    // ------------------------------------------------------------- typographie

    /** weight : 0 normal, 1 moyen, 2 gras. */
    private TextView text(String s, int sp, int color, int weight) {
        TextView v = new TextView(this);
        v.setText(s == null ? "" : s);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setLineSpacing(0f, 1.14f);
        if (weight == 2) v.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        else if (weight == 1) v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }

    private TextView eyebrow(String s, int color) {
        TextView v = text(s == null ? "" : s.toUpperCase(locale()), 12, color, 2);
        v.setLetterSpacing(0.09f);
        return v;
    }

    private TextView body(String s) { return text(s, 15, cMuted, 0); }

    private void titleBlock(String title, String subtitle) {
        TextView h = text(title, 32, cText, 2);
        h.setLetterSpacing(-0.015f);
        content.addView(h);
        if (subtitle != null && !subtitle.isEmpty()) {
            content.addView(spacer(6));
            content.addView(text(subtitle, 15, cMuted, 0));
        }
        content.addView(spacer(20));
    }

    // ------------------------------------------------------- formes et cartes

    private GradientDrawable rounded(int color, int radiusDp, int border) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        if (border != 0) g.setStroke(Math.max(1, dp(1)), border);
        return g;
    }

    private GradientDrawable gradient(int from, int to, int radiusDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR, new int[]{from, to});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private Drawable rippled(Drawable bg) {
        return new RippleDrawable(ColorStateList.valueOf(cRipple), bg, null);
    }

    private LinearLayout card() {
        LinearLayout c = column();
        c.setBackground(rounded(cSurface, 24, dark ? cBorder : 0));
        c.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams p = matchWrap();
        p.setMargins(0, 0, 0, dp(14));
        c.setLayoutParams(p);
        if (!dark) c.setElevation(dp(2));
        return c;
    }

    private LinearLayout softCard(int bg) {
        LinearLayout c = card();
        c.setBackground(rounded(bg, 24, 0));
        c.setElevation(0);
        return c;
    }

    private LinearLayout heroCard() {
        LinearLayout c = column();
        c.setBackground(gradient(cNavy, cNavy2, 28));
        c.setPadding(dp(22), dp(20), dp(22), dp(22));
        LinearLayout.LayoutParams p = matchWrap();
        p.setMargins(0, 0, 0, dp(14));
        c.setLayoutParams(p);
        if (!dark) c.setElevation(dp(4));
        return c;
    }

    private View dot(int color, int sizeDp) {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        v.setBackground(g);
        v.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        return v;
    }

    private ImageView iconView(int kind, int color, int sizeDp) {
        ImageView v = new ImageView(this);
        v.setImageDrawable(new Ui.Icon(kind, color));
        v.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** Pastille icône : fond doux arrondi, icône au centre. */
    private FrameLayout iconBadge(int kind, int fg, int bg, int sizeDp, int iconDp) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(rounded(bg, sizeDp / 3, 0));
        f.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        ImageView i = new ImageView(this);
        i.setImageDrawable(new Ui.Icon(kind, fg));
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp));
        p.gravity = Gravity.CENTER;
        f.addView(i, p);
        return f;
    }

    /** Le logo : carré bleu nuit, imprimante turquoise, comme l'icône de l'app. */
    private FrameLayout logoMark(int sizeDp) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(gradient(0xFF0C2B4A, 0xFF155E7A, sizeDp * 3 / 10));
        f.setLayoutParams(lp(dp(sizeDp), dp(sizeDp)));
        ImageView i = new ImageView(this);
        i.setImageDrawable(new Ui.Icon(Ui.PRINTER, 0xFF55E0C2));
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int inner = dp(sizeDp * 3 / 5);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(inner, inner);
        p.gravity = Gravity.CENTER;
        f.addView(i, p);
        return f;
    }

    private LinearLayout sectionHead(int icon, String title) {
        LinearLayout r = row();
        r.addView(iconBadge(icon, cAccent, cAccentSoft, 36, 20));
        TextView h = text(title, 18, cText, 2);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(12), 0, 0, 0);
        r.addView(h, p);
        return r;
    }

    // ---------------------------------------------------------------- boutons

    private Button button(String label, int icon, int style, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(56));
        b.setPadding(dp(20), dp(8), dp(20), dp(8));
        b.setStateListAnimator(null);
        int fg;
        if (style == BTN_PRIMARY) {
            b.setBackground(rippled(gradient(cPrimaryFrom, cPrimaryTo, 28)));
            fg = cOnPrimary;
            if (!dark) b.setElevation(dp(3));
        } else if (style == BTN_SECONDARY) {
            b.setBackground(rippled(rounded(cSurface2, 28, 0)));
            fg = cText;
        } else if (style == BTN_DANGER) {
            b.setBackground(rippled(rounded(cDangerSoft, 28, 0)));
            fg = cDanger;
        } else {
            b.setBackground(rippled(new ColorDrawable(Color.TRANSPARENT)));
            fg = cAccent;
        }
        b.setTextColor(fg);
        if (icon != 0) {
            Ui.Icon i = new Ui.Icon(icon, fg);
            i.setBounds(0, 0, dp(21), dp(21));
            b.setCompoundDrawables(i, null, null, null);
            b.setCompoundDrawablePadding(dp(10));
        }
        LinearLayout.LayoutParams p = lp(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(5), 0, dp(5));
        b.setLayoutParams(p);
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    /** Bouton icône rond, cible tactile de 48 dp minimum. */
    private FrameLayout iconButton(int kind, String desc, int bg, int fg,
                                   View.OnClickListener l) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bg);
        f.setBackground(rippled(g));
        f.setLayoutParams(lp(dp(48), dp(48)));
        f.setClickable(true);
        f.setFocusable(true);
        f.setContentDescription(desc);
        ImageView i = new ImageView(this);
        i.setImageDrawable(new Ui.Icon(kind, fg));
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(23), dp(23));
        p.gravity = Gravity.CENTER;
        f.addView(i, p);
        if (l != null) f.setOnClickListener(l);
        return f;
    }

    private interface OnPick { void pick(int index); }

    /** Contrôle segmenté moderne à la place des listes déroulantes. */
    private LinearLayout segmented(final String[] labels, int selected, final OnPick onPick) {
        LinearLayout box = row();
        box.setBackground(rounded(cSurface2, 20, 0));
        box.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams bp = matchWrap();
        bp.setMargins(0, dp(6), 0, dp(4));
        box.setLayoutParams(bp);
        final TextView[] items = new TextView[labels.length];
        final int[] current = new int[]{selected};
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView v = text(labels[i], 14, cMuted, 1);
            v.setGravity(Gravity.CENTER);
            v.setPadding(dp(8), dp(4), dp(8), dp(4));
            v.setClickable(true);
            v.setFocusable(true);
            v.setContentDescription(labels[i]);
            // Hauteur fixe : « Chargeur automatique » tient en deux lignes sans
            // décaler les autres segments.
            LinearLayout.LayoutParams p = lp(0, dp(54));
            p.weight = 1f;
            v.setLayoutParams(p);
            items[i] = v;
            v.setOnClickListener(new View.OnClickListener() {
                public void onClick(View view) {
                    current[0] = index;
                    paintSegments(items, current[0]);
                    onPick.pick(index);
                }
            });
            box.addView(v);
        }
        paintSegments(items, selected);
        return box;
    }

    private void paintSegments(TextView[] items, int selected) {
        for (int i = 0; i < items.length; i++) {
            boolean on = i == selected;
            items[i].setBackground(on
                    ? gradient(cPrimaryFrom, cPrimaryTo, 16)
                    : rippled(new ColorDrawable(Color.TRANSPARENT)));
            items[i].setTextColor(on ? cOnPrimary : cMuted);
            items[i].setTypeface(on
                    ? Typeface.create("sans-serif", Typeface.BOLD)
                    : Typeface.create("sans-serif-medium", Typeface.NORMAL));
            items[i].setSelected(on);
        }
    }

    private EditText field(String label, String value, boolean numeric, LinearLayout parent) {
        parent.addView(eyebrow(label, cMuted));
        parent.addView(spacer(7));
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(17);
        e.setTextColor(cText);
        e.setHintTextColor(cMuted);
        e.setSingleLine(true);
        e.setBackground(rounded(cSurface2, 16, 0));
        e.setPadding(dp(16), dp(8), dp(16), dp(8));
        e.setMinHeight(dp(58));
        e.setContentDescription(label);
        if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        else e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams p = matchWrap();
        p.setMargins(0, 0, 0, dp(16));
        e.setLayoutParams(p);
        parent.addView(e);
        return e;
    }

    private ProgressBar spinner(int color) {
        ProgressBar p = new ProgressBar(this);
        p.setIndeterminate(true);
        p.setIndeterminateTintList(ColorStateList.valueOf(color));
        p.setLayoutParams(lp(dp(28), dp(28)));
        return p;
    }

    /** Ligne « pastille + texte » pour alertes, contrôles et progression. */
    private LinearLayout noteRow(int dotColor, String s, int color, int weight) {
        LinearLayout r = row();
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(6), 0, dp(6));
        r.addView(dot(dotColor, 10));
        TextView v = text(s, 15, color, weight);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(12), 0, 0, 0);
        r.addView(v, p);
        return r;
    }

    // ------------------------------------------------------------------ cadre

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("smartprinter", MODE_PRIVATE);
        dark = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        applyPalette();
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar
                : android.R.style.Theme_Material_Light_NoActionBar);
        getWindow().setStatusBarColor(cBg);
        getWindow().setNavigationBarColor(cBg);
        if (!dark) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(cBg);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = column();
        // Place pour la barre flottante, pour que rien ne finisse dessous.
        content.setPadding(dp(20), dp(18), dp(20), dp(124));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        navBar = row();
        navBar.setBackground(rounded(cSurface, 30, dark ? cBorder : 0));
        navBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        navBar.setElevation(dp(10));
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.gravity = Gravity.BOTTOM;
        np.setMargins(dp(16), 0, dp(16), dp(16));
        root.addView(navBar, np);

        setContentView(root);
        render(true);
    }

    private void buildNav() {
        navBar.removeAllViews();
        navBar.setVisibility(ip().isEmpty() ? View.GONE : View.VISIBLE);
        int[] icons = {Ui.HOME, Ui.SCAN, Ui.PRINT, Ui.MORE};
        String[] labels = {t("nav_home"), t("nav_scan"), t("nav_print"), t("nav_more")};
        for (int i = 0; i < 4; i++) {
            final int index = i;
            boolean on = tab == i;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(7), dp(4), dp(7));
            item.setClickable(true);
            item.setFocusable(true);
            item.setContentDescription(labels[i]);
            item.setSelected(on);
            item.setBackground(on ? rounded(cAccentSoft, 22, 0)
                    : rippled(new ColorDrawable(Color.TRANSPARENT)));
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(2), 0, dp(2), 0);
            item.setLayoutParams(p);

            ImageView icon = new ImageView(this);
            icon.setImageDrawable(new Ui.Icon(icons[i], on ? cAccent : cMuted));
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            icon.setLayoutParams(lp(dp(25), dp(25)));
            item.addView(icon);
            TextView label = text(labels[i], 12, on ? cAccent : cMuted, on ? 2 : 1);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            item.addView(label);
            if (on) {
                item.setScaleX(0.94f);
                item.setScaleY(0.94f);
                item.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
            }
            item.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (tab == index && morePage == MORE_MENU) {
                        scroll.smoothScrollTo(0, 0);
                        return;
                    }
                    tab = index;
                    if (index != TAB_MORE) morePage = MORE_MENU;
                    render(true);
                    // Arriver sur Imprimer avec un fichier déjà choisi et un
                    // contrôle périmé relance le contrôle tout seul. Sans
                    // fichier, on ne réveille pas l'imprimante pour rien.
                    if (index == TAB_PRINT) maybeAutoCheck();
                }
            });
            navBar.addView(item);
        }
    }

    /** Redessine l'écran courant. animate = arrivée sur un écran, pas une mise à jour. */
    private void render(boolean animate) {
        final int y = animate ? 0 : scroll.getScrollY();
        scanStatusView = null;
        printLiveView = null;
        checkLogBox = null;
        content.removeAllViews();
        buildNav();
        if (ip().isEmpty()) {
            welcomeScreen();
        } else if (tab == TAB_HOME) {
            homeScreen();
        } else if (tab == TAB_SCAN) {
            scanScreen();
        } else if (tab == TAB_PRINT) {
            printScreen();
        } else if (morePage == MORE_SETTINGS) {
            settingsScreen();
        } else if (morePage == MORE_DIAG) {
            diagnosticScreen();
        } else if (morePage == MORE_ABOUT) {
            aboutScreen();
        } else {
            moreScreen();
        }
        scroll.post(new Runnable() {
            public void run() { scroll.scrollTo(0, y); }
        });
        if (animate) {
            for (int i = 0; i < content.getChildCount(); i++) {
                View v = content.getChildAt(i);
                v.setAlpha(0f);
                v.setTranslationY(dp(16));
                v.animate().alpha(1f).translationY(0f)
                        .setStartDelay(Math.min(i, 7) * 45L).setDuration(280).start();
            }
        }
    }

    private void go(int newTab, int newMorePage) {
        tab = newTab;
        morePage = newMorePage;
        render(true);
    }

    @Override
    public void onBackPressed() {
        if (overlay != null) { closeOverlay(); return; }
        if (tab == TAB_MORE && morePage != MORE_MENU && !ip().isEmpty()) {
            go(TAB_MORE, MORE_MENU);
            return;
        }
        if (tab != TAB_HOME && !ip().isEmpty()) { go(TAB_HOME, MORE_MENU); return; }
        super.onBackPressed();
    }

    private void closeOverlay() {
        if (overlay != null) root.removeView(overlay);
        overlay = null;
    }

    /** Bouton retour + titre, pour les écrans de l'onglet Plus. */
    private void subHeader(String title, String subtitle) {
        LinearLayout r = row();
        r.addView(iconButton(Ui.ARROW_L, t("common_back"), cSurface, cText,
                new View.OnClickListener() {
                    public void onClick(View v) { go(TAB_MORE, MORE_MENU); }
                }));
        content.addView(r);
        content.addView(spacer(16));
        titleBlock(title, subtitle);
    }

    private boolean validAddress(String s) {
        if (s == null) return false;
        String v = s.trim();
        if (v.isEmpty() || v.contains(" ") || v.contains("/") || v.contains(":")) return false;
        if (!v.matches("[A-Za-z0-9._-]+")) return false;
        if (v.matches("[0-9.]+")) {
            String[] parts = v.split("\\.");
            if (parts.length != 4) return false;
            for (String p : parts) {
                if (p.isEmpty() || p.length() > 3) return false;
                try {
                    if (Integer.parseInt(p) > 255) return false;
                } catch (Exception e) {
                    return false;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------- premier lancement

    private void welcomeScreen() {
        content.addView(spacer(28));
        LinearLayout top = column();
        top.setGravity(Gravity.CENTER_HORIZONTAL);
        top.addView(logoMark(88));
        top.addView(spacer(22));
        TextView h = text(t("welcome_title"), 30, cText, 2);
        h.setGravity(Gravity.CENTER);
        top.addView(h);
        top.addView(spacer(10));
        TextView b = text(t("welcome_body"), 16, cMuted, 0);
        b.setGravity(Gravity.CENTER);
        top.addView(b);
        content.addView(top);
        content.addView(spacer(26));

        LinearLayout c = card();
        final EditText ipField = field(t("ip_label"), "", false, c);
        ipField.setHint(t("ip_example"));
        c.addView(body(t("welcome_ip_help")));
        c.addView(spacer(10));
        c.addView(button(t("welcome_start"), Ui.ARROW_R, BTN_PRIMARY,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        String value = ipField.getText().toString().trim();
                        if (!validAddress(value)) { toast(t("invalid_ip")); return; }
                        prefs.edit().putString("ip", value).apply();
                        lastInfo = null;
                        lastInfoIp = "";
                        go(TAB_HOME, MORE_MENU);
                    }
                }));
        content.addView(c);
        LinearLayout safe = row();
        safe.setGravity(Gravity.CENTER);
        safe.addView(iconView(Ui.SHIELD, cAccent, 18));
        TextView s = text("  " + t("safety_title"), 13, cMuted, 1);
        safe.addView(s);
        content.addView(safe);
    }

    // ---------------------------------------------------------------- accueil

    private void homeScreen() {
        LinearLayout head = row();
        head.addView(logoMark(44));
        TextView brand = text("SmartPrinter", 19, cText, 2);
        LinearLayout.LayoutParams bp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.weight = 1f;
        bp.setMargins(dp(12), 0, 0, 0);
        head.addView(brand, bp);
        if (homeLoading) {
            FrameLayout f = new FrameLayout(this);
            f.setBackground(rounded(cSurface, 24, 0));
            f.setLayoutParams(lp(dp(48), dp(48)));
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(dp(26), dp(26));
            sp.gravity = Gravity.CENTER;
            f.addView(spinner(cAccent), sp);
            head.addView(f);
        } else {
            head.addView(iconButton(Ui.REFRESH, t("refresh"), cSurface, cText,
                    new View.OnClickListener() {
                        public void onClick(View v) { loadHome(true); }
                    }));
        }
        content.addView(head);
        content.addView(spacer(22));
        titleBlock(t("home_title"), t("home_subtitle"));

        PrinterApi.Info info = (lastInfo != null && ip().equals(lastInfoIp)) ? lastInfo : null;
        if (info == null) {
            LinearLayout hero = heroCard();
            LinearLayout r = row();
            r.addView(spinner(0xFF55E0C2));
            TextView v = text(t("checking"), 18, Color.WHITE, 1);
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(14), 0, 0, 0);
            r.addView(v, p);
            hero.addView(r);
            hero.addView(spacer(10));
            hero.addView(text(ip(), 14, 0xFFB9D2E4, 0));
            content.addView(hero);
            // Cartes fantômes : l'écran a déjà sa forme pendant l'attente.
            for (int i = 0; i < 2; i++) {
                LinearLayout ghost = card();
                ghost.setAlpha(0.55f);
                View a = new View(this);
                a.setBackground(rounded(cSurface2, 8, 0));
                a.setLayoutParams(lp(dp(130), dp(16)));
                ghost.addView(a);
                ghost.addView(spacer(14));
                View b = new View(this);
                b.setBackground(rounded(cSurface2, 10, 0));
                b.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)));
                ghost.addView(b);
                content.addView(ghost);
            }
            if (!homeLoading) loadHome(false);
            return;
        }

        if (!info.reachable) {
            LinearLayout c = softCard(cDangerSoft);
            c.addView(iconBadge(Ui.WIFI_OFF, cDanger, cSurface, 56, 30));
            c.addView(spacer(14));
            c.addView(text(t("unreachable_title"), 22, cText, 2));
            c.addView(spacer(8));
            c.addView(text(t("unreachable_body"), 15, cMuted, 0));
            c.addView(spacer(6));
            c.addView(text(ip(), 14, cText, 1));
            c.addView(spacer(12));
            c.addView(button(t("common_retry"), Ui.REFRESH, BTN_PRIMARY,
                    new View.OnClickListener() {
                        public void onClick(View v) { loadHome(true); }
                    }));
            c.addView(button(t("change_address"), Ui.SETTINGS, BTN_SECONDARY,
                    new View.OnClickListener() {
                        public void onClick(View v) { go(TAB_MORE, MORE_SETTINGS); }
                    }));
            content.addView(c);
            return;
        }

        content.addView(statusHero(info));
        if (!info.alerts.isEmpty()) {
            LinearLayout c = softCard(cWarnSoft);
            c.addView(sectionHeadPlain(Ui.ALERT, cWarn, t("alerts_title")));
            c.addView(spacer(6));
            for (String a : info.alerts) {
                c.addView(noteRow(0xFFF0A020, StatusText.alert(a), cText, 1));
            }
            content.addView(c);
        } else {
            LinearLayout c = softCard(cOkSoft);
            LinearLayout r = row();
            r.addView(iconBadge(Ui.CHECK, cOk, cSurface, 40, 22));
            TextView v = text(t("no_alerts"), 16, cText, 1);
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(12), 0, 0, 0);
            r.addView(v, p);
            c.addView(r);
            content.addView(c);
        }
        content.addView(inkCard(info));
        content.addView(planCard(info));
        content.addView(countersCard(info));
        content.addView(deviceCard(info));
        content.addView(button(t("refresh"), Ui.REFRESH, BTN_SECONDARY,
                new View.OnClickListener() {
                    public void onClick(View v) { loadHome(true); }
                }));
    }

    private LinearLayout sectionHeadPlain(int icon, int color, String title) {
        LinearLayout r = row();
        r.addView(iconView(icon, color, 22));
        TextView h = text(title, 18, cText, 2);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(10), 0, 0, 0);
        r.addView(h, p);
        return r;
    }

    /** Le modèle lu sur l'appareil, sans la marque en préfixe. */
    private String displayModel(String model) {
        if (model == null) return "";
        String m = model.trim();
        String low = m.toLowerCase(Locale.ROOT);
        if (low.startsWith("hp ")) m = m.substring(3).trim();
        else if (low.startsWith("hewlett-packard ")) m = m.substring(16).trim();
        else if (low.startsWith("hewlett packard ")) m = m.substring(16).trim();
        return m;
    }

    private LinearLayout statusHero(PrinterApi.Info info) {
        LinearLayout hero = heroCard();
        LinearLayout top = row();
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(rounded(0x26FFFFFF, 16, 0));
        badge.setLayoutParams(lp(dp(48), dp(48)));
        ImageView icon = new ImageView(this);
        icon.setImageDrawable(new Ui.Icon(Ui.PRINTER, 0xFF55E0C2));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams ip2 = new FrameLayout.LayoutParams(dp(27), dp(27));
        ip2.gravity = Gravity.CENTER;
        badge.addView(icon, ip2);
        top.addView(badge);
        LinearLayout names = column();
        String model = displayModel(info.model);
        names.addView(text(model.isEmpty() ? "SmartPrinter" : model, 17, Color.WHITE, 2));
        names.addView(text(ip(), 13, 0xFFB9D2E4, 0));
        LinearLayout.LayoutParams np = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.weight = 1f;
        np.setMargins(dp(14), 0, 0, 0);
        top.addView(names, np);
        hero.addView(top);
        hero.addView(spacer(20));

        int kind = StatusText.statusKind(info.status);
        String status = (info.status == null || info.status.trim().isEmpty())
                ? t("connected") : StatusText.status(info.status);
        LinearLayout pill = row();
        pill.setBackground(rounded(0x26FFFFFF, 20, 0));
        pill.setPadding(dp(14), dp(8), dp(16), dp(8));
        pill.setLayoutParams(lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        View d = dot(statusDot(kind), 11);
        pill.addView(d);
        TextView connected = text(t("connected"), 13, Color.WHITE, 2);
        LinearLayout.LayoutParams cp = lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cp.setMargins(dp(9), 0, 0, 0);
        pill.addView(connected, cp);
        hero.addView(pill);
        hero.addView(spacer(12));
        TextView big = text(status, 29, Color.WHITE, 2);
        big.setLetterSpacing(-0.01f);
        hero.addView(big);
        return hero;
    }

    private void loadHome(final boolean rerenderNow) {
        if (homeLoading) return;
        homeLoading = true;
        final String address = ip();
        final int gen = ++homeGen;
        if (rerenderNow && tab == TAB_HOME) render(false);
        runAsync(new Runnable() {
            public void run() {
                final PrinterApi.Info info = PrinterApi.fetch(address);
                ui(new Runnable() {
                    public void run() {
                        homeLoading = false;
                        if (gen != homeGen) return;
                        lastInfo = info;
                        lastInfoIp = address;
                        if (tab == TAB_HOME) render(false);
                    }
                });
            }
        });
    }

    /** Couleurs de l'anneau selon la cartouche lue (libellé interne, pas affiché). */
    private int[] inkColors(String label) {
        String c = label == null ? "" : label.trim().toLowerCase(Locale.ROOT);
        if (c.equals("k") || c.contains("noir") || c.contains("black") || c.contains("negro")) {
            return new int[]{dark ? 0xFFD7E3ED : 0xFF22303E};
        }
        if (c.contains("cyan") || c.contains("cian")) return new int[]{0xFF1493C4};
        if (c.contains("magenta")) return new int[]{0xFFD6408C};
        if (c.contains("jaune") || c.contains("yellow") || c.contains("amarillo")) {
            return new int[]{0xFFE8A90C};
        }
        if (c.contains("couleur") || c.contains("color") || c.contains("colour")
                || c.contains("cmy") || c.contains("tri")) {
            return new int[]{0xFF1493C4, 0xFFD6408C, 0xFFE8A90C};
        }
        return new int[]{cAccentBright};
    }

    private LinearLayout inkCard(PrinterApi.Info info) {
        LinearLayout c = card();
        c.addView(sectionHead(Ui.DROP, t("ink_title")));
        c.addView(spacer(14));
        if (info.inks.isEmpty()) {
            c.addView(body(t("ink_unknown")));
            return c;
        }
        // Deux anneaux par ligne : noir et couleur côte à côte dans le cas courant.
        for (int i = 0; i < info.inks.size(); i += 2) {
            LinearLayout r = row();
            r.setGravity(Gravity.TOP);
            for (int j = i; j < Math.min(i + 2, info.inks.size()); j++) {
                PrinterApi.Ink ink = info.inks.get(j);
                LinearLayout cell = column();
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                cell.setPadding(dp(6), dp(4), dp(6), dp(4));
                LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                p.weight = 1f;
                cell.setLayoutParams(p);

                Ui.Ring ring = new Ui.Ring(this, ink.percent, inkColors(ink.label), cTrack, cText);
                ring.setLayoutParams(lp(dp(118), dp(118)));
                ring.setContentDescription(StatusText.colorName(ink.label)
                        + (ink.percent >= 0 ? " " + ink.percent + " %" : ""));
                cell.addView(ring);
                cell.addView(spacer(10));
                TextView name = text(StatusText.colorName(ink.label), 16, cText, 2);
                name.setGravity(Gravity.CENTER);
                cell.addView(name);
                if (ink.percent >= 0 && ink.percent <= 15) {
                    cell.addView(spacer(6));
                    TextView low = text(t("ink_low"), 12, cWarn, 2);
                    low.setGravity(Gravity.CENTER);
                    low.setBackground(rounded(cWarnSoft, 14, 0));
                    low.setPadding(dp(12), dp(5), dp(12), dp(5));
                    cell.addView(low);
                }
                if (ink.pagesRemaining != null && !ink.pagesRemaining.trim().isEmpty()) {
                    cell.addView(spacer(5));
                    TextView v = text(t("ink_pages_left", ink.pagesRemaining.trim()),
                            13, cMuted, 0);
                    v.setGravity(Gravity.CENTER);
                    cell.addView(v);
                }
                if (ink.state != null && !ink.state.trim().isEmpty()) {
                    String st = StatusText.inkState(ink.state);
                    if (st != null && !st.trim().isEmpty()) {
                        cell.addView(spacer(3));
                        TextView v = text(st, 13, cMuted, 0);
                        v.setGravity(Gravity.CENTER);
                        cell.addView(v);
                    }
                }
                r.addView(cell);
            }
            if (info.inks.size() == i + 1) {
                View filler = new View(this);
                LinearLayout.LayoutParams p = lp(0, 1);
                p.weight = 1f;
                r.addView(filler, p);
            }
            c.addView(r);
        }
        return c;
    }

    private LinearLayout planCard(PrinterApi.Info info) {
        LinearLayout c = card();
        c.addView(sectionHead(Ui.STACK, t("plan_title")));
        c.addView(spacer(12));
        if (info.subscriptionPages < 0) {
            c.addView(body(t("plan_unavailable")));
            return c;
        }
        int plan = prefs.getInt("plan", 0);
        long cycleStart = prefs.getLong("cycleStartCounter", -1);
        int rollover = prefs.getInt("cycleRollover", 0);
        int rolloverMax = prefs.getInt("rolloverMax", 0);
        if (plan <= 0 || cycleStart < 0) {
            c.addView(text(fmt(info.subscriptionPages) + " " + t("pages_unit"), 26, cText, 2));
            c.addView(spacer(8));
            c.addView(body(t("plan_not_configured")));
            c.addView(spacer(8));
            c.addView(button(t("nav_settings"), Ui.SETTINGS, BTN_SECONDARY,
                    new View.OnClickListener() {
                        public void onClick(View v) { go(TAB_MORE, MORE_SETTINGS); }
                    }));
            return c;
        }
        // Même reconstitution locale que la v1, à partir du compteur lu.
        long used = Math.max(0, info.subscriptionPages - cycleStart);
        long carried = Math.min(rollover, rolloverMax > 0 ? rolloverMax : rollover);
        long allowance = plan + carried;
        long remaining = allowance - used;

        TextView big = text(t("plan_remaining", (int) remaining), 27,
                remaining < 0 ? cDanger : cText, 2);
        c.addView(big);
        c.addView(spacer(6));
        c.addView(text(t("plan_used", (int) used) + " " + t("plan_of", (int) allowance),
                15, cMuted, 0));
        c.addView(spacer(14));
        Ui.Bar bar = new Ui.Bar(this,
                allowance <= 0 ? 0f : (float) used / (float) allowance,
                remaining < 0 ? 0xFFE5483C : 0xFF18B7A5,
                remaining < 0 ? 0xFFB3261E : 0xFF20B7E6, cTrack);
        bar.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(14)));
        bar.setContentDescription(t("plan_used", (int) used) + " " + t("plan_of", (int) allowance));
        c.addView(bar);
        if (remaining < 0) {
            c.addView(spacer(12));
            c.addView(noteRow(0xFFE5483C, t("plan_over"), cDanger, 1));
        }
        c.addView(spacer(12));
        c.addView(text(t("plan_renewal", nextRenewal()), 14, cMuted, 0));
        c.addView(spacer(4));
        c.addView(text(t("plan_rollover_note"), 13, cMuted, 0));
        return c;
    }

    private String nextRenewal() {
        int day = prefs.getInt("renewalDay", 1);
        Calendar now = Calendar.getInstance();
        Calendar next = Calendar.getInstance();
        next.set(Calendar.DAY_OF_MONTH, Math.min(day, next.getActualMaximum(Calendar.DAY_OF_MONTH)));
        if (!next.after(now)) {
            next.add(Calendar.MONTH, 1);
            next.set(Calendar.DAY_OF_MONTH, Math.min(day, next.getActualMaximum(Calendar.DAY_OF_MONTH)));
        }
        return new SimpleDateFormat("d MMMM yyyy", locale()).format(next.getTime());
    }

    private LinearLayout tile(String label, long value, int accent) {
        LinearLayout c = column();
        c.setBackground(rounded(cSurface2, 20, 0));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        c.setLayoutParams(p);
        c.addView(dot(accent, 9));
        c.addView(spacer(8));
        c.addView(text(value >= 0 ? fmt(value) : "—", 22, cText, 2));
        c.addView(spacer(2));
        c.addView(text(label, 13, cMuted, 1));
        return c;
    }

    private LinearLayout countersCard(PrinterApi.Info info) {
        LinearLayout c = card();
        c.addView(sectionHead(Ui.FILE, t("counters_title")));
        c.addView(spacer(14));
        if (info.totalPages < 0 && info.colorPages < 0 && info.monoPages < 0
                && info.subscriptionPages < 0) {
            c.addView(body(t("not_available")));
            return c;
        }
        if (info.totalPages >= 0) {
            LinearLayout r = row();
            LinearLayout left = column();
            left.addView(text(fmt(info.totalPages), 36, cText, 2));
            left.addView(text(t("pages_total") + " · " + t("pages_unit"), 14, cMuted, 1));
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            r.addView(left, p);
            r.addView(iconBadge(Ui.STACK, cAccent, cAccentSoft, 52, 27));
            c.addView(r);
            c.addView(spacer(16));
        }
        if (info.colorPages >= 0 || info.monoPages >= 0) {
            LinearLayout r = row();
            r.setGravity(Gravity.TOP);
            LinearLayout a = tile(t("pages_color"), info.colorPages, 0xFFD6408C);
            LinearLayout b = tile(t("pages_mono"), info.monoPages,
                    dark ? 0xFFD7E3ED : 0xFF22303E);
            LinearLayout.LayoutParams pa = (LinearLayout.LayoutParams) a.getLayoutParams();
            pa.setMargins(0, 0, dp(6), 0);
            LinearLayout.LayoutParams pb = (LinearLayout.LayoutParams) b.getLayoutParams();
            pb.setMargins(dp(6), 0, 0, 0);
            r.addView(a);
            r.addView(b);
            c.addView(r);
        }
        return c;
    }

    private void infoRow(LinearLayout parent, String label, String value) {
        LinearLayout r = row();
        r.setPadding(0, dp(9), 0, dp(9));
        TextView l = text(label, 14, cMuted, 1);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        r.addView(l, p);
        TextView v = text(value == null || value.trim().isEmpty() ? t("not_available") : value,
                14, cText, 1);
        v.setGravity(Gravity.END);
        LinearLayout.LayoutParams vp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        vp.weight = 1.3f;
        r.addView(v, vp);
        parent.addView(r);
    }

    private LinearLayout deviceCard(final PrinterApi.Info info) {
        LinearLayout c = card();
        LinearLayout head = row();
        head.setClickable(true);
        head.setFocusable(true);
        head.setContentDescription(t("device_title"));
        head.setMinimumHeight(dp(48));
        LinearLayout title = sectionHead(Ui.PRINTER, t("device_title"));
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        head.addView(title, p);
        ImageView chev = iconView(Ui.CHEV_D, cMuted, 22);
        chev.setRotation(deviceExpanded ? 180f : 0f);
        head.addView(chev);
        head.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                deviceExpanded = !deviceExpanded;
                render(false);
            }
        });
        c.addView(head);
        if (deviceExpanded) {
            c.addView(spacer(8));
            infoRow(c, t("model"), displayModel(info.model));
            infoRow(c, t("serial"), info.serial);
            infoRow(c, t("firmware"), info.firmware);
            infoRow(c, t("address"), ip());
            String proto = "";
            if (info.ledmOk) proto += "LEDM";
            if (info.cdmOk) proto += (proto.isEmpty() ? "" : " · ") + "CDM";
            infoRow(c, t("protocol"), proto);
        }
        return c;
    }

    // ------------------------------------------------------------------- scan

    private void scanScreen() {
        titleBlock(t("scan_title"), t("scan_subtitle"));

        LinearLayout settings = card();
        settings.addView(eyebrow(t("scan_source"), cMuted));
        settings.addView(segmented(new String[]{t("platen"), t("feeder")}, scanSource,
                new OnPick() {
                    public void pick(int i) { scanSource = i; }
                }));
        settings.addView(spacer(12));
        settings.addView(eyebrow(t("resolution"), cMuted));
        settings.addView(segmented(new String[]{"200 dpi", "300 dpi", "600 dpi"}, scanDpiIdx,
                new OnPick() {
                    public void pick(int i) { scanDpiIdx = i; }
                }));
        settings.addView(spacer(12));
        settings.addView(segmented(new String[]{t("color"), t("grayscale")}, scanColorIdx,
                new OnPick() {
                    public void pick(int i) { scanColorIdx = i; }
                }));
        content.addView(settings);

        if (scanning) {
            LinearLayout hero = heroCard();
            LinearLayout r = row();
            r.addView(spinner(0xFF55E0C2));
            scanStatusView = text(t(scanPhase), 19, Color.WHITE, 2);
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(14), 0, 0, 0);
            r.addView(scanStatusView, p);
            hero.addView(r);
            hero.addView(spacer(10));
            hero.addView(text(t("scan_waiting"), 14, 0xFFB9D2E4, 0));
            content.addView(hero);
        } else {
            boolean hasPages = !scanPages.isEmpty();
            Button start = button(hasPages ? t("scan_add_page") : t("scan_start"),
                    hasPages ? Ui.PLUS : Ui.SCAN, BTN_PRIMARY, new View.OnClickListener() {
                        public void onClick(View v) { startScan(); }
                    });
            start.setMinHeight(dp(64));
            start.setTextSize(17);
            content.addView(start);
            content.addView(spacer(10));
        }

        if (!scanError.isEmpty()) {
            LinearLayout c = softCard(cDangerSoft);
            c.addView(sectionHeadPlain(Ui.ALERT, cDanger, t("scan_error_title")));
            c.addView(spacer(8));
            c.addView(text(scanError, 15, cText, 0));
            content.addView(c);
        }

        if (!savedMessage.isEmpty()) {
            LinearLayout c = softCard(cOkSoft);
            LinearLayout r = row();
            r.addView(iconBadge(Ui.CHECK, cOk, cSurface, 44, 24));
            TextView v = text(savedMessage, 16, cText, 1);
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(12), 0, 0, 0);
            r.addView(v, p);
            c.addView(r);
            if (!savedUris.isEmpty()) {
                c.addView(spacer(10));
                c.addView(button(t("common_share"), Ui.SHARE, BTN_SECONDARY,
                        new View.OnClickListener() {
                            public void onClick(View view) { shareSaved(); }
                        }));
            }
            content.addView(c);
        }

        if (scanPages.isEmpty()) {
            if (!scanning) {
                LinearLayout c = card();
                c.setGravity(Gravity.CENTER_HORIZONTAL);
                c.setPadding(dp(24), dp(30), dp(24), dp(30));
                c.addView(iconBadge(Ui.SCAN, cAccent, cAccentSoft, 72, 38));
                c.addView(spacer(16));
                TextView h = text(t("scan_empty_title"), 19, cText, 2);
                h.setGravity(Gravity.CENTER);
                c.addView(h);
                c.addView(spacer(8));
                TextView b = text(t("scan_empty_body"), 15, cMuted, 0);
                b.setGravity(Gravity.CENTER);
                c.addView(b);
                content.addView(c);
            }
            return;
        }

        LinearLayout head = row();
        TextView count = text(t("scan_pages_count", scanPages.size()), 19, cText, 2);
        LinearLayout.LayoutParams hp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.weight = 1f;
        head.addView(count, hp);
        content.addView(head);
        content.addView(spacer(4));
        content.addView(text(t("scan_tap_zoom"), 13, cMuted, 0));
        content.addView(spacer(14));

        for (int i = 0; i < scanPages.size(); i += 2) {
            LinearLayout r = row();
            r.setGravity(Gravity.TOP);
            for (int j = i; j < Math.min(i + 2, scanPages.size()); j++) {
                LinearLayout cell = pageCard(j);
                LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) cell.getLayoutParams();
                p.setMargins(j == i ? 0 : dp(6), 0, j == i ? dp(6) : 0, dp(12));
                r.addView(cell);
            }
            if (scanPages.size() == i + 1) {
                View filler = new View(this);
                LinearLayout.LayoutParams p = lp(0, 1);
                p.weight = 1f;
                p.setMargins(dp(6), 0, 0, 0);
                r.addView(filler, p);
            }
            content.addView(r);
        }

        LinearLayout save = card();
        save.addView(button(t("scan_save_pdf"), Ui.FILE, BTN_PRIMARY,
                new View.OnClickListener() {
                    public void onClick(View v) { saveScanPdf(); }
                }));
        save.addView(button(t("scan_save_images"), Ui.IMAGE, BTN_SECONDARY,
                new View.OnClickListener() {
                    public void onClick(View v) { saveScanImages(); }
                }));
        save.addView(button(t("scan_clear_all"), Ui.TRASH, BTN_GHOST,
                new View.OnClickListener() {
                    public void onClick(View v) { confirmClearScans(); }
                }));
        content.addView(save);
    }

    private FrameLayout actionIcon(int kind, String desc, int fg, boolean enabled,
                                   View.OnClickListener l) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(enabled ? rippled(rounded(cSurface2, 14, 0)) : rounded(cSurface2, 14, 0));
        LinearLayout.LayoutParams p = lp(0, dp(48));
        p.weight = 1f;
        p.setMargins(dp(3), 0, dp(3), 0);
        f.setLayoutParams(p);
        f.setContentDescription(desc);
        f.setClickable(enabled);
        f.setFocusable(enabled);
        f.setAlpha(enabled ? 1f : 0.32f);
        ImageView i = new ImageView(this);
        i.setImageDrawable(new Ui.Icon(kind, fg));
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(dp(21), dp(21));
        ip.gravity = Gravity.CENTER;
        f.addView(i, ip);
        if (enabled && l != null) f.setOnClickListener(l);
        return f;
    }

    private LinearLayout pageCard(final int index) {
        LinearLayout c = column();
        c.setBackground(rounded(cSurface, 22, dark ? cBorder : 0));
        c.setPadding(dp(9), dp(9), dp(9), dp(11));
        if (!dark) c.setElevation(dp(2));
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        c.setLayoutParams(p);

        FrameLayout frame = new FrameLayout(this);
        frame.setBackground(rounded(0xFFFFFFFF, 14, dark ? 0 : cBorder));
        frame.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(196)));
        frame.setClickable(true);
        frame.setFocusable(true);
        frame.setContentDescription(t("page_n", index + 1) + ". " + t("scan_tap_zoom"));
        Bitmap thumb = thumbnail(scanPages.get(index));
        if (thumb != null) {
            ImageView img = new ImageView(this);
            img.setImageBitmap(thumb);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            img.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            frame.addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        TextView badge = text(String.valueOf(index + 1), 13, Color.WHITE, 2);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(rounded(0xFF0C2B4A, 15, 0));
        badge.setPadding(dp(11), dp(4), dp(11), dp(4));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.gravity = Gravity.TOP | Gravity.START;
        bp.setMargins(dp(8), dp(8), 0, 0);
        frame.addView(badge, bp);
        frame.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { showPreview(index); }
        });
        c.addView(frame);
        c.addView(spacer(9));
        TextView name = text(t("page_n", index + 1), 14, cText, 1);
        name.setGravity(Gravity.CENTER);
        c.addView(name);
        c.addView(spacer(8));

        LinearLayout actions = row();
        actions.addView(actionIcon(Ui.ARROW_L, t("scan_move_before"), cText, index > 0,
                new View.OnClickListener() {
                    public void onClick(View v) {
                        Collections.swap(scanPages, index, index - 1);
                        savedMessage = "";
                        render(false);
                    }
                }));
        actions.addView(actionIcon(Ui.ARROW_R, t("scan_move_after"), cText,
                index < scanPages.size() - 1, new View.OnClickListener() {
                    public void onClick(View v) {
                        Collections.swap(scanPages, index, index + 1);
                        savedMessage = "";
                        render(false);
                    }
                }));
        actions.addView(actionIcon(Ui.TRASH, t("scan_delete_page"), cDanger, true,
                new View.OnClickListener() {
                    public void onClick(View v) { confirmDeletePage(index); }
                }));
        c.addView(actions);
        return c;
    }

    private void confirmDeletePage(final int index) {
        new AlertDialog.Builder(this)
                .setTitle(t("scan_delete_page"))
                .setMessage(t("page_n", index + 1))
                .setPositiveButton(t("common_delete"), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        if (index >= 0 && index < scanPages.size()) {
                            thumbCache.remove(scanPages.get(index));
                            scanPages.remove(index);
                        }
                        savedMessage = "";
                        closeOverlay();
                        render(false);
                    }
                })
                .setNegativeButton(t("common_cancel"), null)
                .show();
    }

    private void confirmClearScans() {
        new AlertDialog.Builder(this)
                .setTitle(t("scan_clear_all"))
                .setMessage(t("scan_clear_confirm"))
                .setPositiveButton(t("common_delete"), new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        scanPages.clear();
                        thumbCache.clear();
                        savedMessage = "";
                        savedUris.clear();
                        scanError = "";
                        render(false);
                    }
                })
                .setNegativeButton(t("common_cancel"), null)
                .show();
    }

    /** Décodage réduit : les octets JPEG restent la seule copie pleine taille. */
    private Bitmap decodeSampled(byte[] data, int maxWidth) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0) return null;
        int sample = 1;
        while (bounds.outWidth / (sample * 2) >= maxWidth) sample *= 2;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        return BitmapFactory.decodeByteArray(data, 0, data.length, o);
    }

    private Bitmap thumbnail(byte[] data) {
        Bitmap b = thumbCache.get(data);
        if (b == null) {
            b = decodeSampled(data, 420);
            if (b != null) thumbCache.put(data, b);
        }
        return b;
    }

    /** Aperçu plein écran : pincement, glisser, double-tap, page précédente/suivante. */
    private void showPreview(final int index) {
        if (index < 0 || index >= scanPages.size()) return;
        closeOverlay();
        LinearLayout box = column();
        box.setBackgroundColor(0xFF05121F);
        box.setPadding(dp(14), dp(14), dp(14), dp(18));

        LinearLayout top = row();
        top.addView(iconButton(Ui.CLOSE, t("close"), 0xFF17344E, Color.WHITE,
                new View.OnClickListener() {
                    public void onClick(View v) { closeOverlay(); }
                }));
        LinearLayout titles = column();
        titles.addView(text(t("page_n", index + 1), 18, Color.WHITE, 2));
        titles.addView(text(t("scan_pages_count", scanPages.size()), 13, 0xFFA9BFD0, 0));
        LinearLayout.LayoutParams tp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.weight = 1f;
        tp.setMargins(dp(14), 0, 0, 0);
        top.addView(titles, tp);
        top.addView(iconButton(Ui.TRASH, t("scan_delete_page"), 0xFF17344E, 0xFFFF9D92,
                new View.OnClickListener() {
                    public void onClick(View v) { confirmDeletePage(index); }
                }));
        box.addView(top);
        box.addView(spacer(12));

        Ui.ZoomView zoom = new Ui.ZoomView(this);
        Bitmap big = decodeSampled(scanPages.get(index), 1600);
        if (big != null) zoom.setImageBitmap(big);
        zoom.setContentDescription(t("page_n", index + 1));
        LinearLayout.LayoutParams zp = lp(ViewGroup.LayoutParams.MATCH_PARENT, 0);
        zp.weight = 1f;
        box.addView(zoom, zp);
        box.addView(spacer(12));

        LinearLayout bottom = row();
        FrameLayout prev = iconButton(Ui.ARROW_L, t("page_n", Math.max(1, index)), 0xFF17344E,
                Color.WHITE, new View.OnClickListener() {
                    public void onClick(View v) { showPreview(index - 1); }
                });
        prev.setAlpha(index > 0 ? 1f : 0.3f);
        prev.setClickable(index > 0);
        bottom.addView(prev);
        TextView hint = text(t("scan_tap_zoom"), 13, 0xFFA9BFD0, 0);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        hp.weight = 1f;
        bottom.addView(hint, hp);
        FrameLayout next = iconButton(Ui.ARROW_R,
                t("page_n", Math.min(scanPages.size(), index + 2)), 0xFF17344E,
                Color.WHITE, new View.OnClickListener() {
                    public void onClick(View v) { showPreview(index + 1); }
                });
        next.setAlpha(index < scanPages.size() - 1 ? 1f : 0.3f);
        next.setClickable(index < scanPages.size() - 1);
        bottom.addView(next);
        box.addView(bottom);

        overlay = box;
        root.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        box.setAlpha(0f);
        box.animate().alpha(1f).setDuration(200).start();
    }

    private void startScan() {
        if (scanning) return;
        scanning = true;
        scanPhase = "scan_sending";
        scanError = "";
        savedMessage = "";
        final String source = scanSource == 0 ? "Platen" : "Feeder";
        final int dpi = new int[]{200, 300, 600}[scanDpiIdx];
        final boolean color = scanColorIdx == 0;
        final String address = ip();
        render(false);
        runAsync(new Runnable() {
            public void run() {
                try {
                    // Toujours du JPEG en interne : c'est ce qui permet
                    // l'aperçu immédiat, puis le PDF multi-pages local. Si
                    // l'imprimante refuse le JPEG, repli PDF silencieux
                    // (voir scanWithPdfFallback) : mêmes phases visibles,
                    // aucun texte en plus.
                    Escl.Progress progress = new Escl.Progress() {
                        public void on(String message) {
                            // Les messages d'Escl sont en français codé en dur :
                            // on ne les affiche jamais, on s'en sert juste pour
                            // savoir dans quelle phase on est.
                            final String phase = (message != null
                                    && message.startsWith("Numérisation"))
                                    ? "scan_scanning" : "scan_sending";
                            if (phase.equals(scanPhase)) return;
                            scanPhase = phase;
                            ui(new Runnable() {
                                public void run() {
                                    if (scanStatusView != null) {
                                        scanStatusView.setText(t(phase));
                                    }
                                }
                            });
                        }
                    };
                    List<byte[]> pages = scanWithPdfFallback(address, source, dpi,
                            color, progress);
                    scanPages.addAll(pages);
                    if (!scanFallbackDetail.isEmpty()) {
                        lastRawDetail = scanFallbackDetail + "\nPages obtenues : "
                                + pages.size();
                    }
                    scanning = false;
                    ui(new Runnable() {
                        public void run() {
                            if (tab == TAB_SCAN) render(false);
                            else toast(t("scan_pages_count", scanPages.size()));
                        }
                    });
                } catch (final Exception e) {
                    scanning = false;
                    lastRawDetail = "Scan eSCL : " + PrinterApi.shortError(e)
                            + (scanFallbackDetail.isEmpty() ? ""
                                    : "\n" + scanFallbackDetail);
                    ui(new Runnable() {
                        public void run() {
                            String clear = StatusText.error(e);
                            scanError = (clear == null || clear.trim().isEmpty())
                                    ? t("scan_failed") : clear;
                            if (tab == TAB_SCAN) render(false);
                            else toast(t("scan_error_title"));
                        }
                    });
                }
            }
        });
    }

    /**
     * Un scan, rendu en pages JPEG, avec repli PDF automatique et silencieux.
     *
     * Pourquoi : le scan v1 prouvé sur la vraie imprimante était en PDF par
     * défaut ; le JPEG eSCL n'y a jamais été prouvé, or l'aperçu v2 veut du
     * JPEG interne. On demande donc du JPEG, et on ne réessaie en
     * application/pdf (même source, même dpi, même couleur) qu'UNE fois,
     * dans deux cas seulement :
     *  - refus HTTP explicite de la demande JPEG (aucun travail créé, donc
     *    aucun scan physique n'a eu lieu : réessayer ne rescane rien) ;
     *  - octets reçus qui ne sont pas un JPEG lisible (Pdf.jpegSize null).
     * Jamais après acceptation du travail (délai des 3 minutes, 410, URL de
     * travail absente) ni sur erreur réseau ambiguë : le scanner a peut-être
     * déjà pris la feuille, un second scan physique serait faux — surtout au
     * chargeur. Ces erreurs-là remontent telles quelles.
     *
     * Cas fréquent et gratuit : l'imprimante ignore le format demandé et
     * renvoie quand même un PDF. On rend alors ces octets-là localement, sans
     * aucun re-scan.
     *
     * La préférence scanPdfFallbackIp ne retient l'adresse qu'après un repli
     * PDF réellement réussi (pas sur un refus « occupée » passager) : les
     * pages suivantes de cette imprimante partent directement en PDF. Si
     * l'adresse change, on retente le JPEG.
     */
    private List<byte[]> scanWithPdfFallback(String address, String source, int dpi,
                                             boolean color, Escl.Progress progress)
            throws Exception {
        scanFallbackDetail = "";
        if (!address.isEmpty()
                && address.equals(prefs.getString("scanPdfFallbackIp", ""))) {
            scanFallbackDetail = "Repli PDF mémorisé pour " + address
                    + " : scan PDF direct, rendu JPEG local";
            try {
                return scanPdfPages(address, source, dpi, color, progress);
            } catch (Exception e) {
                if (isExplicitScanRefusal(e)) {
                    // Cette adresse ne veut plus (ou pas) du PDF : on oublie,
                    // le prochain scan manuel retentera le JPEG. Pas de
                    // second scan ici.
                    forgetPdfFallback(address);
                    scanFallbackDetail += "\nRefus PDF explicite : mémoire effacée";
                }
                throw e;
            }
        }

        byte[] doc;
        try {
            doc = Escl.scan(address, source, dpi, color, "image/jpeg", progress);
        } catch (Exception e) {
            if (!isExplicitScanRefusal(e)) throw e;
            scanFallbackDetail = "JPEG refusé par l'imprimante ("
                    + PrinterApi.shortError(e) + ")\nRepli PDF unique";
            return scanPdfPages(address, source, dpi, color, progress);
        }
        if (doc != null && Pdf.jpegSize(doc) != null) {
            return Collections.singletonList(doc);
        }
        if (looksLikePdf(doc)) {
            try {
                List<byte[]> pages = renderPdfToJpegs(doc, dpi);
                rememberPdfFallback(address);
                scanFallbackDetail = "JPEG demandé, PDF reçu (" + doc.length
                        + " octets) : rendu local sans re-scan, repli mémorisé";
                return pages;
            } catch (Exception e) {
                scanFallbackDetail = "JPEG demandé, PDF reçu mais illisible ("
                        + PrinterApi.shortError(e) + ")\nRepli PDF unique";
                return scanPdfPages(address, source, dpi, color, progress);
            }
        }
        scanFallbackDetail = "Réponse non JPEG (" + (doc == null ? 0 : doc.length)
                + " octets)\nRepli PDF unique";
        return scanPdfPages(address, source, dpi, color, progress);
    }

    /**
     * Refus explicite de création du travail, et rien d'autre.
     *
     * FRAGILE, assumé : Escl.scan jette des Exception génériques, sans type
     * dédié ni code HTTP exposé. Le seul marqueur du refus est le préfixe
     * exact de son message, levé uniquement quand les deux champs de format
     * ont reçu une réponse HTTP autre que 200/201 — donc aucun travail
     * accepté. Si ce message change dans Escl.java, ce test doit changer
     * avec lui, sinon le repli ne se déclenchera plus (échec sans danger :
     * l'erreur d'origine s'affichera, comme avant ce correctif).
     *
     * Tout le reste est volontairement exclu : les IOException de Net
     * (timeout, connexion refusée, reset — ambigu, le POST a peut-être été
     * pris), « Scan accepté mais aucune URL… », le 410 « travail expiré » et
     * « Délai dépassé… 3 minutes », tous postérieurs à l'acceptation.
     * Un refus « occupée » (409/503) passe aussi ce test : l'essai PDF
     * unique sera en général refusé de même, sans scan physique, et rien
     * n'est mémorisé tant qu'un repli n'a pas réussi.
     */
    private static boolean isExplicitScanRefusal(Exception e) {
        return e.getClass() == Exception.class
                && e.getMessage() != null
                && e.getMessage().startsWith("L'imprimante a refusé le scan (");
    }

    /** L'essai PDF : rendu en pages JPEG normales, mémorisé si ça marche. */
    private List<byte[]> scanPdfPages(String address, String source, int dpi,
                                      boolean color, Escl.Progress progress)
            throws Exception {
        byte[] doc = Escl.scan(address, source, dpi, color, "application/pdf", progress);
        if (doc != null && Pdf.jpegSize(doc) != null) {
            // PDF demandé, JPEG quand même : la page est bonne, on la prend
            // telle quelle et on ne retient pas cette imprimante comme PDF.
            forgetPdfFallback(address);
            scanFallbackDetail += "\nPDF demandé, JPEG reçu : page prise telle quelle";
            return Collections.singletonList(doc);
        }
        if (!looksLikePdf(doc)) {
            throw new Exception("eSCL: reponse ni JPEG ni PDF ("
                    + (doc == null ? 0 : doc.length) + " octets)");
        }
        List<byte[]> pages = renderPdfToJpegs(doc, dpi);
        rememberPdfFallback(address);
        return pages;
    }

    private void rememberPdfFallback(String address) {
        if (!address.isEmpty()) {
            prefs.edit().putString("scanPdfFallbackIp", address).apply();
        }
    }

    private void forgetPdfFallback(String address) {
        if (address.equals(prefs.getString("scanPdfFallbackIp", ""))) {
            prefs.edit().remove("scanPdfFallbackIp").apply();
        }
    }

    /** En-tête %PDF- dans les 1024 premiers octets (tolérance du format). */
    private static boolean looksLikePdf(byte[] doc) {
        if (doc == null) return false;
        int limit = Math.min(doc.length - 5, 1024);
        for (int i = 0; i <= limit; i++) {
            if (doc[i] == '%' && doc[i + 1] == 'P' && doc[i + 2] == 'D'
                    && doc[i + 3] == 'F' && doc[i + 4] == '-') {
                return true;
            }
        }
        return false;
    }

    /**
     * Les pages d'un PDF de scan en JPEG, via le moteur PDF d'Android.
     *
     * Normalement une seule page par travail eSCL, mais si le chargeur a mis
     * plusieurs feuilles dans un seul PDF, on les rend toutes plutôt que de
     * perdre silencieusement les suivantes : chacune devient une page
     * normale (aperçu, multi-pages, export PDF ou images). Rien n'est rendu
     * à l'appelant si une page échoue en cours de route.
     *
     * Résolution fidèle au dpi demandé (la page PDF est en points, 72 par
     * pouce), bornée à 3500 px de large et 5000 de haut : un A4 portrait
     * sort donc entier à 200 et 300 dpi, et vers 423 dpi effectifs quand on
     * demande 600 — au-delà, le Bitmap ARGB pèserait plus de 70 Mo pour un
     * gain que le JPEG qualité 92 ne garderait de toute façon pas. Fond
     * blanc d'abord, car un PDF ne peint pas son papier.
     */
    private List<byte[]> renderPdfToJpegs(byte[] pdf, int dpi) throws Exception {
        File temp = null;
        ParcelFileDescriptor fd = null;
        PdfRenderer renderer = null;
        try {
            // PdfRenderer exige un descripteur cherchable : fichier cache,
            // effacé dans tous les cas.
            temp = File.createTempFile("scan-", ".pdf", getCacheDir());
            FileOutputStream out = new FileOutputStream(temp);
            try {
                out.write(pdf);
            } finally {
                out.close();
            }
            fd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(fd);
            if (renderer.getPageCount() <= 0) throw new Exception("PDF sans page");
            List<byte[]> pages = new ArrayList<byte[]>();
            for (int i = 0; i < renderer.getPageCount(); i++) {
                PdfRenderer.Page page = renderer.openPage(i);
                Bitmap bitmap = null;
                try {
                    if (page.getWidth() <= 0 || page.getHeight() <= 0) {
                        throw new Exception("page PDF sans taille");
                    }
                    double scale = dpi / 72.0;
                    scale = Math.min(scale, 3500.0 / page.getWidth());
                    scale = Math.min(scale, 5000.0 / page.getHeight());
                    int width = Math.max(1, (int) Math.round(page.getWidth() * scale));
                    int height = Math.max(1, (int) Math.round(page.getHeight() * scale));
                    bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    bitmap.eraseColor(Color.WHITE);
                    Matrix matrix = new Matrix();
                    matrix.setScale((float) scale, (float) scale);
                    page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
                    ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, jpeg)) {
                        throw new Exception("encodage JPEG impossible");
                    }
                    byte[] bytes = jpeg.toByteArray();
                    if (Pdf.jpegSize(bytes) == null) {
                        throw new Exception("JPEG rendu illisible");
                    }
                    pages.add(bytes);
                } finally {
                    if (bitmap != null) bitmap.recycle();
                    page.close();
                }
            }
            return pages;
        } catch (Exception e) {
            // Exception simple, pas l'IOException de PdfRenderer : sinon
            // StatusText raconterait un problème de réseau. Détail brut
            // gardé pour le Diagnostic.
            throw new Exception("eSCL: PDF recu illisible ("
                    + PrinterApi.shortError(e) + ")");
        } catch (OutOfMemoryError e) {
            // Le Bitmap de la page a déjà été recyclé par le finally interne.
            // Sans ça, l'erreur échapperait au catch du scan et le bouton
            // resterait bloqué sur « en cours » jusqu'à la mort du processus.
            throw new Exception("eSCL: memoire insuffisante pour rendre le PDF");
        } finally {
            if (renderer != null) renderer.close();
            if (fd != null) {
                try { fd.close(); } catch (Exception ignored) { }
            }
            if (temp != null) temp.delete();
        }
    }

    private String scanStamp() {
        return new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
    }

    private void saveScanPdf() {
        if (scanPages.isEmpty()) { toast(t("scan_no_pages")); return; }
        final List<byte[]> pages = new ArrayList<byte[]>(scanPages);
        runAsync(new Runnable() {
            public void run() {
                try {
                    byte[] pdf = Pdf.fromJpegs(pages);
                    final String name = "scan-" + scanStamp() + ".pdf";
                    final Uri uri = saveToDownloads(name, "application/pdf", pdf);
                    ui(new Runnable() {
                        public void run() {
                            savedUris.clear();
                            savedUris.add(uri);
                            savedMime = "application/pdf";
                            savedName = name;
                            savedMessage = t("scan_saved_pdf") + "\n" + name;
                            scanError = "";
                            if (tab == TAB_SCAN) render(false);
                        }
                    });
                } catch (final Exception e) {
                    lastRawDetail = "PDF : " + PrinterApi.shortError(e);
                    ui(new Runnable() {
                        public void run() {
                            String clear = StatusText.error(e);
                            scanError = (clear == null || clear.trim().isEmpty())
                                    ? t("common_error") : clear;
                            if (tab == TAB_SCAN) render(false);
                        }
                    });
                }
            }
        });
    }

    private void saveScanImages() {
        if (scanPages.isEmpty()) { toast(t("scan_no_pages")); return; }
        final List<byte[]> pages = new ArrayList<byte[]>(scanPages);
        runAsync(new Runnable() {
            public void run() {
                try {
                    String stamp = scanStamp();
                    final ArrayList<Uri> uris = new ArrayList<Uri>();
                    for (int i = 0; i < pages.size(); i++) {
                        String name = "scan-" + stamp + "-" + (i + 1) + ".jpg";
                        uris.add(saveToDownloads(name, "image/jpeg", pages.get(i)));
                    }
                    ui(new Runnable() {
                        public void run() {
                            savedUris.clear();
                            savedUris.addAll(uris);
                            savedMime = "image/jpeg";
                            savedName = "scan";
                            savedMessage = t("scan_saved_images", uris.size());
                            scanError = "";
                            if (tab == TAB_SCAN) render(false);
                        }
                    });
                } catch (final Exception e) {
                    lastRawDetail = "Images : " + PrinterApi.shortError(e);
                    ui(new Runnable() {
                        public void run() {
                            String clear = StatusText.error(e);
                            scanError = (clear == null || clear.trim().isEmpty())
                                    ? t("common_error") : clear;
                            if (tab == TAB_SCAN) render(false);
                        }
                    });
                }
            }
        });
    }

    private Uri saveToDownloads(String name, String mime, byte[] data) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE, mime);
        v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/SmartPrinter Scans");
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("MediaStore: creation impossible");
        OutputStream os = getContentResolver().openOutputStream(uri);
        if (os == null) throw new Exception("MediaStore: ecriture impossible");
        os.write(data);
        os.close();
        return uri;
    }

    private void shareSaved() {
        if (savedUris.isEmpty()) return;
        Intent i;
        if (savedUris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, savedUris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, savedUris);
        }
        i.setType(savedMime);
        i.putExtra(Intent.EXTRA_SUBJECT, savedName);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, t("common_share")));
    }

    // --------------------------------------------------------------- imprimer
    // Règle de la maison, née des pages gâchées par l'app officielle :
    // aucun envoi direct sans contrôle récent, un seul envoi par travail,
    // jamais de renvoi automatique, et tout nouvel envoi repasse par un
    // contrôle. Le framework Android reste libre : c'est Android qui gère.

    private boolean freshCheck() {
        return preflight != null && ip().equals(preflightIp)
                && System.currentTimeMillis() - preflightAt <= CHECK_FRESH_MS;
    }

    private void maybeAutoCheck() {
        if (chosenFile != null && !freshCheck() && !checkRunning && !printing) runCheck();
    }

    private void printScreen() {
        titleBlock(t("print_title"), t("print_subtitle"));

        LinearLayout file = card();
        if (chosenFile == null) {
            file.setGravity(Gravity.CENTER_HORIZONTAL);
            file.setPadding(dp(24), dp(26), dp(24), dp(22));
            file.addView(iconBadge(Ui.FILE, cAccent, cAccentSoft, 68, 36));
            file.addView(spacer(14));
            TextView none = text(t("print_no_file"), 17, cText, 1);
            none.setGravity(Gravity.CENTER);
            file.addView(none);
            file.addView(spacer(6));
            TextView types = text(t("print_file_types"), 14, cMuted, 0);
            types.setGravity(Gravity.CENTER);
            file.addView(types);
            file.addView(spacer(14));
        } else {
            if (chosenThumb != null) {
                ImageView img = new ImageView(this);
                img.setImageBitmap(chosenThumb);
                img.setScaleType(ImageView.ScaleType.FIT_CENTER);
                img.setBackground(rounded(0xFFFFFFFF, 16, dark ? 0 : cBorder));
                img.setLayoutParams(lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)));
                img.setContentDescription(chosenName);
                file.addView(img);
                file.addView(spacer(14));
            }
            LinearLayout r = row();
            r.addView(iconBadge(isPdf() ? Ui.FILE : Ui.IMAGE, cAccent, cAccentSoft, 46, 25));
            LinearLayout names = column();
            TextView name = text(chosenName, 16, cText, 2);
            name.setMaxLines(2);
            name.setEllipsize(TextUtils.TruncateAt.END);
            names.addView(name);
            names.addView(text(t("print_file_types"), 13, cMuted, 0));
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(12), 0, 0, 0);
            r.addView(names, p);
            file.addView(r);
            file.addView(spacer(12));
        }
        file.addView(button(t("print_choose"), Ui.FILE,
                chosenFile == null ? BTN_PRIMARY : BTN_SECONDARY, new View.OnClickListener() {
                    public void onClick(View v) {
                        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        i.addCategory(Intent.CATEGORY_OPENABLE);
                        i.setType("*/*");
                        i.putExtra(Intent.EXTRA_MIME_TYPES,
                                new String[]{"application/pdf", "image/*"});
                        startActivityForResult(i, REQ_FILE);
                    }
                }));
        content.addView(file);

        if (printing) {
            LinearLayout hero = heroCard();
            LinearLayout r = row();
            r.addView(spinner(0xFF55E0C2));
            printLiveView = text(printLive, 19, Color.WHITE, 2);
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(14), 0, 0, 0);
            r.addView(printLiveView, p);
            hero.addView(r);
            hero.addView(spacer(12));
            hero.addView(text(t("print_no_resend_note"), 14, 0xFFB9D2E4, 0));
            content.addView(hero);
        } else {
            if (!printOutcome.isEmpty()) content.addView(outcomeCard());
            content.addView(checkCard());
        }

        LinearLayout android = card();
        android.addView(sectionHead(Ui.PRINT, t("print_android")));
        android.addView(spacer(10));
        android.addView(body(t("print_android_body")));
        android.addView(spacer(10));
        Button via = button(t("print_android"), Ui.ARROW_R, BTN_SECONDARY,
                new View.OnClickListener() {
                    public void onClick(View v) { printViaAndroid(); }
                });
        if (chosenFile == null || printing) {
            via.setEnabled(false);
            via.setAlpha(0.45f);
        }
        android.addView(via);
        content.addView(android);
    }

    private LinearLayout outcomeCard() {
        int bg = printOutcomeKind == 0 ? cOkSoft
                : (printOutcomeKind == 2 ? cDangerSoft : cWarnSoft);
        int fg = printOutcomeKind == 0 ? cOk
                : (printOutcomeKind == 2 ? cDanger : cWarn);
        LinearLayout c = softCard(bg);
        LinearLayout r = row();
        r.addView(iconBadge(printOutcomeKind == 0 ? Ui.CHECK : Ui.ALERT, fg, cSurface, 48, 26));
        TextView v = text(printOutcome, 17, cText, 1);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(12), 0, 0, 0);
        r.addView(v, p);
        c.addView(r);
        if (printOutcomeNote) {
            c.addView(spacer(12));
            c.addView(text(t("print_no_resend_note"), 14, cMuted, 0));
        }
        return c;
    }

    /** Le feu : boîtier bleu nuit, trois lampes, une seule allumée. */
    private LinearLayout trafficLight(int level) {
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(rounded(0xFF0C2B4A, 26, 0));
        box.setPadding(dp(11), dp(13), dp(11), dp(13));
        box.setLayoutParams(lp(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        int[] levels = {Preflight.RED, Preflight.ORANGE, Preflight.GREEN};
        for (int i = 0; i < levels.length; i++) {
            if (i > 0) box.addView(spacer(9));
            boolean on = levels[i] == level;
            FrameLayout lamp = new FrameLayout(this);
            GradientDrawable halo = new GradientDrawable();
            halo.setShape(GradientDrawable.OVAL);
            halo.setColor(on ? (levelDot(level) & 0x00FFFFFF) | 0x40000000 : 0x00000000);
            lamp.setBackground(halo);
            lamp.setLayoutParams(lp(dp(36), dp(36)));
            View d = dot(on ? levelDot(level) : 0xFF24425E, 24);
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(24), dp(24));
            p.gravity = Gravity.CENTER;
            lamp.addView(d, p);
            box.addView(lamp);
        }
        return box;
    }

    private LinearLayout checkCard() {
        LinearLayout c = card();
        c.addView(sectionHead(Ui.SHIELD, t("check_title")));
        c.addView(spacer(14));

        if (checkRunning) {
            LinearLayout r = row();
            r.addView(spinner(cAccent));
            TextView v = text(t("check_running"), 17, cText, 1);
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(14), 0, 0, 0);
            r.addView(v, p);
            c.addView(r);
            c.addView(spacer(10));
            checkLogBox = column();
            for (String line : checkLog) {
                checkLogBox.addView(noteRow(0xFF20B7E6, line, cMuted, 0));
            }
            c.addView(checkLogBox);
            return c;
        }

        if (!freshCheck()) {
            // Pas de contrôle, ou contrôle périmé (plus de 2 minutes, autre
            // adresse) : l'ancien résultat n'est pas montré, il pourrait mentir.
            c.addView(body(t("print_direct_body")));
            c.addView(spacer(12));
            Button b = button(preflight == null ? t("print_check_first") : t("check_again"),
                    Ui.SHIELD, BTN_PRIMARY, new View.OnClickListener() {
                        public void onClick(View v) { runCheck(); }
                    });
            b.setMinHeight(dp(62));
            c.addView(b);
            return c;
        }

        Preflight.Result res = preflight;
        LinearLayout top = row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(trafficLight(res.level));
        LinearLayout titles = column();
        String title = res.level == Preflight.GREEN ? t("check_green")
                : res.level == Preflight.ORANGE ? t("check_orange") : t("check_red");
        String bodyText = res.level == Preflight.GREEN ? t("check_green_body")
                : res.level == Preflight.ORANGE ? t("check_orange_body") : t("check_red_body");
        titles.addView(text(title, 26, levelColor(res.level), 2));
        titles.addView(spacer(6));
        titles.addView(text(bodyText, 15, cMuted, 0));
        if (res.latencyMs > 0) {
            titles.addView(spacer(8));
            titles.addView(text(t("check_latency", res.latencyMs), 14, cText, 1));
        }
        LinearLayout.LayoutParams tp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.weight = 1f;
        tp.setMargins(dp(18), 0, 0, 0);
        top.addView(titles, tp);
        top.setContentDescription(title + ". " + bodyText);
        c.addView(top);

        if (res.blocking != null && !res.blocking.isEmpty()) {
            c.addView(spacer(14));
            LinearLayout box = column();
            box.setBackground(rounded(cDangerSoft, 18, 0));
            box.setPadding(dp(16), dp(10), dp(16), dp(10));
            for (String s : res.blocking) box.addView(noteRow(0xFFE5483C, s, cText, 1));
            c.addView(box);
        }
        if (res.warnings != null && !res.warnings.isEmpty()) {
            c.addView(spacer(10));
            LinearLayout box = column();
            box.setBackground(rounded(cWarnSoft, 18, 0));
            box.setPadding(dp(16), dp(10), dp(16), dp(10));
            for (String s : res.warnings) box.addView(noteRow(0xFFF0A020, s, cText, 1));
            c.addView(box);
        }

        if (res.checks != null && !res.checks.isEmpty()) {
            c.addView(spacer(14));
            for (Preflight.Check check : res.checks) {
                LinearLayout r = row();
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, dp(7), 0, dp(7));
                r.addView(dot(levelDot(check.level), 11));
                LinearLayout texts = column();
                texts.addView(text(check.label, 15, cText, 1));
                if (check.value != null && !check.value.trim().isEmpty()
                        && !check.value.equals(check.label)) {
                    texts.addView(text(check.value, 14, cMuted, 0));
                }
                LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
                p.weight = 1f;
                p.setMargins(dp(12), 0, 0, 0);
                r.addView(texts, p);
                c.addView(r);
            }
        }

        c.addView(spacer(16));
        if (res.level == Preflight.RED || !res.canPrint()) {
            LinearLayout box = column();
            box.setBackground(rounded(cDangerSoft, 18, 0));
            box.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout r = row();
            r.addView(iconView(Ui.ALERT, cDanger, 24));
            TextView v = text(t("print_blocked"), 15, cText, 1);
            LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            p.weight = 1f;
            p.setMargins(dp(12), 0, 0, 0);
            r.addView(v, p);
            box.addView(r);
            c.addView(box);
            c.addView(spacer(12));
            c.addView(button(t("check_again"), Ui.REFRESH, BTN_PRIMARY,
                    new View.OnClickListener() {
                        public void onClick(View v) { runCheck(); }
                    }));
        } else if (chosenFile == null) {
            c.addView(body(t("print_no_file")));
            c.addView(button(t("check_again"), Ui.REFRESH, BTN_GHOST,
                    new View.OnClickListener() {
                        public void onClick(View v) { runCheck(); }
                    }));
        } else {
            boolean orange = res.level == Preflight.ORANGE;
            Button go = button(orange ? t("print_anyway") : t("print_direct"),
                    Ui.PRINT, BTN_PRIMARY, new View.OnClickListener() {
                        public void onClick(View v) { printDirect(); }
                    });
            go.setMinHeight(dp(64));
            go.setTextSize(17);
            c.addView(go);
            c.addView(spacer(4));
            c.addView(body(t("print_direct_body")));
            c.addView(button(t("check_again"), Ui.REFRESH, BTN_GHOST,
                    new View.OnClickListener() {
                        public void onClick(View v) { runCheck(); }
                    }));
        }
        return c;
    }

    private void runCheck() {
        if (checkRunning || printing || ip().isEmpty()) return;
        checkRunning = true;
        checkLog.clear();
        printOutcome = "";
        printOutcomeKind = -1;
        printOutcomeNote = false;
        final String address = ip();
        if (tab == TAB_PRINT) render(false);
        runAsync(new Runnable() {
            public void run() {
                Preflight.Result result = null;
                try {
                    result = Preflight.run(address, new Preflight.Progress() {
                        public void on(final String message) {
                            if (message == null || message.trim().isEmpty()) return;
                            ui(new Runnable() {
                                public void run() {
                                    if (!checkLog.isEmpty()
                                            && checkLog.get(checkLog.size() - 1).equals(message)) {
                                        return;
                                    }
                                    checkLog.add(message);
                                    if (checkLogBox != null) {
                                        View line = noteRow(0xFF20B7E6, message, cMuted, 0);
                                        line.setAlpha(0f);
                                        checkLogBox.addView(line);
                                        line.animate().alpha(1f).setDuration(220).start();
                                    }
                                }
                            });
                        }
                    });
                } catch (Exception e) {
                    lastRawDetail = "Preflight : " + PrinterApi.shortError(e);
                }
                final Preflight.Result done = result;
                ui(new Runnable() {
                    public void run() {
                        checkRunning = false;
                        if (done != null) {
                            preflight = done;
                            preflightAt = System.currentTimeMillis();
                            preflightIp = address;
                        } else {
                            preflight = null;
                            printOutcome = t("common_error");
                            printOutcomeKind = 2;
                        }
                        if (tab == TAB_PRINT) render(false);
                    }
                });
            }
        });
    }

    private void setPrintLive(final String message) {
        if (message == null || message.trim().isEmpty()) return;
        printLive = message;
        ui(new Runnable() {
            public void run() {
                if (printLiveView != null) printLiveView.setText(message);
            }
        });
    }

    private String outcomeText(int outcome) {
        if (outcome == 0) return t("print_job_done");
        if (outcome == 1) return t("print_job_stuck");
        if (outcome == 2) return t("print_job_error");
        if (outcome == 4) return t("print_job_canceled");
        return t("print_job_unknown");
    }

    /** Envoi unique, puis suivi. Aucun chemin de code ne renvoie le travail. */
    private void printDirect() {
        if (chosenFile == null || printing || checkRunning) return;
        if (!freshCheck() || preflight.level == Preflight.RED || !preflight.canPrint()) {
            // Contrôle périmé entre l'affichage et le tap : on re-contrôle,
            // on n'envoie pas.
            toast(t("print_check_first"));
            runCheck();
            return;
        }
        printing = true;
        printLive = t("print_sending_once");
        printOutcome = "";
        printOutcomeKind = -1;
        printOutcomeNote = false;
        final String address = ip();
        render(false);
        runAsync(new Runnable() {
            public void run() {
                byte[] doc;
                boolean pdf;
                try {
                    byte[] raw = readChosen();
                    pdf = isPdf();
                    doc = pdf ? raw : toJpeg(raw);
                } catch (Exception e) {
                    lastRawDetail = "Fichier : " + PrinterApi.shortError(e);
                    finishPrint(2, t("print_failed"), false, false);
                    return;
                }

                Net.Resp resp;
                try {
                    setPrintLive(t("print_sending"));
                    resp = Ipp.printJob(address, doc,
                            pdf ? "application/pdf" : "image/jpeg", chosenName);
                } catch (Exception e) {
                    // Ambigu : le travail a peut-être atteint l'imprimante.
                    // On le dit, et on ne renvoie surtout pas.
                    lastRawDetail = "IPP envoi : " + PrinterApi.shortError(e);
                    finishPrint(3, t("print_job_unknown"), true, true);
                    return;
                }

                int code = Ipp.statusCode(resp.body);
                lastRawDetail = "IPP Print-Job : " + Ipp.statusText(code) + "\n"
                        + Ipp.describe(resp.body, 1200);
                if (code < 0 || code >= 0x0100) {
                    finishPrint(2, t("print_failed"), false, true);
                    return;
                }

                setPrintLive(t("print_job_accepted"));
                int jobId = 0;
                try {
                    jobId = Preflight.jobIdFrom(resp.body);
                } catch (Exception e) {
                    jobId = 0;
                }
                // Même sans job-id dans la réponse, watchJob suit l'imprimante
                // elle-même : on ne conclut pas « inconnu » avant d'avoir regardé.
                Preflight.JobResult job = null;
                try {
                    job = Preflight.watchJob(address, jobId, new Preflight.Progress() {
                        public void on(String message) { setPrintLive(message); }
                    });
                } catch (Exception e) {
                    lastRawDetail += "\nSuivi IPP : " + PrinterApi.shortError(e);
                }
                if (job == null) {
                    finishPrint(3, t("print_job_unknown"), true, true);
                    return;
                }
                String message = (job.message == null || job.message.trim().isEmpty())
                        ? outcomeText(job.outcome) : job.message;
                finishPrint(job.outcome, message,
                        job.outcome == 1 || job.outcome == 3, true);
            }
        });
    }

    private void finishPrint(final int kind, final String message, final boolean note,
                             final boolean dropCheck) {
        ui(new Runnable() {
            public void run() {
                printing = false;
                printLive = "";
                printOutcome = message;
                printOutcomeKind = kind;
                printOutcomeNote = note;
                // Après un envoi, l'état de l'imprimante a changé : le contrôle
                // qui l'autorisait ne vaut plus pour un autre envoi.
                if (dropCheck) preflight = null;
                if (tab == TAB_PRINT) render(false);
                else toast(message);
            }
        });
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQ_FILE && result == RESULT_OK && data != null && data.getData() != null) {
            chosenFile = data.getData();
            chosenType = getContentResolver().getType(chosenFile);
            if (chosenType == null) chosenType = "";
            chosenName = displayName(chosenFile);
            chosenThumb = null;
            printOutcome = "";
            printOutcomeKind = -1;
            printOutcomeNote = false;
            // Changer de fichier n'invalide pas un contrôle récent : c'est
            // l'imprimante qu'on a contrôlée, pas le document.
            if (tab == TAB_PRINT) render(false);
            loadChosenThumb(chosenFile);
            maybeAutoCheck();
        }
    }

    private void loadChosenThumb(final Uri uri) {
        if (isPdf()) return;
        runAsync(new Runnable() {
            public void run() {
                Bitmap bitmap = null;
                try {
                    BitmapFactory.Options bounds = new BitmapFactory.Options();
                    bounds.inJustDecodeBounds = true;
                    InputStream in = getContentResolver().openInputStream(uri);
                    BitmapFactory.decodeStream(in, null, bounds);
                    if (in != null) in.close();
                    int sample = 1;
                    while (bounds.outWidth / (sample * 2) >= 720) sample *= 2;
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = sample;
                    InputStream again = getContentResolver().openInputStream(uri);
                    bitmap = BitmapFactory.decodeStream(again, null, o);
                    if (again != null) again.close();
                } catch (Exception e) {
                    bitmap = null;
                }
                final Bitmap done = bitmap;
                if (done == null) return;
                ui(new Runnable() {
                    public void run() {
                        if (uri.equals(chosenFile)) {
                            chosenThumb = done;
                            if (tab == TAB_PRINT && !printing) render(false);
                        }
                    }
                });
            }
        });
    }

    private String displayName(Uri uri) {
        Cursor c = getContentResolver().query(uri, null, null, null, null);
        if (c != null) {
            try {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0 && c.moveToFirst()) return c.getString(i);
            } finally {
                c.close();
            }
        }
        return "document";
    }

    private byte[] readChosen() throws Exception {
        InputStream in = getContentResolver().openInputStream(chosenFile);
        if (in == null) throw new Exception("fichier illisible");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    private boolean isPdf() {
        return chosenType.contains("pdf")
                || chosenName.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    /** Les images partent en JPEG, le format accepté en IPP direct. */
    private byte[] toJpeg(byte[] raw) throws Exception {
        Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
        if (b == null) throw new Exception("image illisible");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 92, out);
        return out.toByteArray();
    }

    private void printViaAndroid() {
        if (chosenFile == null) { toast(t("print_no_file")); return; }
        final byte[] pdfBytes;
        try {
            byte[] raw = readChosen();
            pdfBytes = isPdf() ? raw : imageToPdf(raw);
        } catch (Exception e) {
            lastRawDetail = "Fichier : " + PrinterApi.shortError(e);
            toast(t("print_failed"));
            return;
        }
        PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
        if (pm == null) { toast(t("print_failed")); return; }
        pm.print(chosenName, new PrintDocumentAdapter() {
            @Override
            public void onLayout(PrintAttributes oldA, PrintAttributes newA,
                                 CancellationSignal signal, LayoutResultCallback cb,
                                 Bundle extras) {
                PrintDocumentInfo info = new PrintDocumentInfo.Builder(chosenName)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                        .build();
                cb.onLayoutFinished(info, true);
            }

            @Override
            public void onWrite(PageRange[] pages, ParcelFileDescriptor dest,
                                CancellationSignal signal, WriteResultCallback cb) {
                try {
                    FileOutputStream os = new FileOutputStream(dest.getFileDescriptor());
                    os.write(pdfBytes);
                    os.flush();
                    cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                } catch (Exception e) {
                    cb.onWriteFailed(e.getMessage());
                }
            }
        }, null);
    }

    private byte[] imageToPdf(byte[] raw) throws Exception {
        Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
        if (b == null) throw new Exception("image illisible");
        int w = 595, h = 842; // A4 en points
        PdfDocument doc = new PdfDocument();
        PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(w, h, 1).create());
        float scale = Math.min((float) (w - 48) / b.getWidth(), (float) (h - 48) / b.getHeight());
        int dw = (int) (b.getWidth() * scale);
        int dh = (int) (b.getHeight() * scale);
        Bitmap scaled = Bitmap.createScaledBitmap(b, dw, dh, true);
        page.getCanvas().drawBitmap(scaled, (w - dw) / 2f, (h - dh) / 2f, null);
        doc.finishPage(page);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.writeTo(out);
        doc.close();
        return out.toByteArray();
    }

    // ------------------------------------------------------------------- plus

    private void moreScreen() {
        titleBlock(t("more_title"), null);
        LinearLayout menu = card();
        menu.setPadding(dp(10), dp(8), dp(10), dp(8));
        menu.addView(menuRow(Ui.SETTINGS, t("nav_settings"), t("settings_subtitle"),
                new View.OnClickListener() {
                    public void onClick(View v) { go(TAB_MORE, MORE_SETTINGS); }
                }));
        menu.addView(menuRow(Ui.DIAGNOSTIC, t("nav_diagnostic"), t("diagnostic_subtitle"),
                new View.OnClickListener() {
                    public void onClick(View v) { go(TAB_MORE, MORE_DIAG); }
                }));
        menu.addView(menuRow(Ui.INFO, t("about_title"), t("version", "2.0"),
                new View.OnClickListener() {
                    public void onClick(View v) { go(TAB_MORE, MORE_ABOUT); }
                }));
        content.addView(menu);

        LinearLayout lang = card();
        LinearLayout r = row();
        r.addView(iconBadge(Ui.GLOBE, cAccent, cAccentSoft, 44, 24));
        TextView v = text(t("language_note"), 15, cMuted, 0);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(12), 0, 0, 0);
        r.addView(v, p);
        lang.addView(r);
        content.addView(lang);
    }

    private LinearLayout menuRow(int icon, String title, String subtitle,
                                 View.OnClickListener l) {
        LinearLayout r = row();
        r.setPadding(dp(10), dp(13), dp(6), dp(13));
        r.setMinimumHeight(dp(72));
        r.setClickable(true);
        r.setFocusable(true);
        r.setContentDescription(title);
        r.setBackground(rippled(new ColorDrawable(Color.TRANSPARENT)));
        r.addView(iconBadge(icon, cAccent, cAccentSoft, 48, 26));
        LinearLayout texts = column();
        texts.addView(text(title, 17, cText, 1));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(subtitle, 13, cMuted, 0);
            s.setMaxLines(2);
            s.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(s);
        }
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(14), 0, dp(8), 0);
        r.addView(texts, p);
        r.addView(iconView(Ui.CHEV_R, cMuted, 21));
        r.setOnClickListener(l);
        return r;
    }

    private void aboutScreen() {
        subHeader(t("about_title"), null);
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(24), dp(28), dp(24), dp(26));
        c.addView(logoMark(80));
        c.addView(spacer(16));
        TextView name = text("SmartPrinter", 23, cText, 2);
        name.setGravity(Gravity.CENTER);
        c.addView(name);
        c.addView(spacer(4));
        TextView ver = text(t("version", "2.0"), 14, cMuted, 1);
        ver.setGravity(Gravity.CENTER);
        c.addView(ver);
        c.addView(spacer(16));
        TextView b = text(t("about_body"), 15, cMuted, 0);
        b.setGravity(Gravity.CENTER);
        c.addView(b);
        content.addView(c);
        content.addView(safetyCard());
    }

    private LinearLayout safetyCard() {
        LinearLayout c = card();
        c.addView(sectionHead(Ui.SHIELD, t("safety_title")));
        c.addView(spacer(10));
        c.addView(body(t("safety_body")));
        return c;
    }

    // ---------------------------------------------------------------- réglages

    private void settingsScreen() {
        subHeader(t("settings_title"), t("settings_subtitle"));

        LinearLayout c = card();
        c.addView(sectionHead(Ui.PRINTER, t("device_title")));
        c.addView(spacer(16));
        final EditText ipField = field(t("ip_label"), ip(), false, c);
        ipField.setHint(t("ip_example"));
        c.addView(body(t("ip_hint")));
        content.addView(c);

        LinearLayout plan = card();
        plan.addView(sectionHead(Ui.STACK, t("plan_title")));
        plan.addView(spacer(10));
        plan.addView(body(t("recalibrate_body")));
        plan.addView(spacer(16));
        final EditText planField = field(t("plan_pages_month"),
                String.valueOf(prefs.getInt("plan", 0)), true, plan);
        final EditText rolloverMax = field(t("plan_rollover_max"),
                String.valueOf(prefs.getInt("rolloverMax", 0)), true, plan);
        final EditText renewal = field(t("renewal_day"),
                String.valueOf(prefs.getInt("renewalDay", 1)), true, plan);
        final EditText cycleCounter = field(t("cycle_start_counter"),
                prefs.getLong("cycleStartCounter", -1) < 0 ? ""
                        : String.valueOf(prefs.getLong("cycleStartCounter", -1)), true, plan);
        final EditText cycleRollover = field(t("cycle_rollover"),
                String.valueOf(prefs.getInt("cycleRollover", 0)), true, plan);
        if (lastInfo != null && lastInfo.subscriptionPages >= 0) {
            final long counter = lastInfo.subscriptionPages;
            plan.addView(noteRow(0xFF18B7A5,
                    t("counters_title") + " : " + fmt(counter) + " " + t("pages_unit"),
                    cText, 1));
            plan.addView(spacer(8));
            plan.addView(button(t("recalibrate"), Ui.REFRESH, BTN_SECONDARY,
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            cycleCounter.setText(String.valueOf(counter));
                            toast(t("common_done"));
                        }
                    }));
        }
        content.addView(plan);

        Button save = button(t("save"), Ui.CHECK, BTN_PRIMARY, new View.OnClickListener() {
            public void onClick(View v) {
                String address = ipField.getText().toString().trim();
                if (!validAddress(address)) { toast(t("invalid_ip")); return; }
                boolean addressChanged = !address.equals(ip());
                SharedPreferences.Editor e = prefs.edit();
                e.putString("ip", address);
                e.putInt("plan", parseInt(planField, 0));
                e.putInt("rolloverMax", parseInt(rolloverMax, 0));
                e.putInt("renewalDay", Math.max(1, Math.min(28, parseInt(renewal, 1))));
                String cc = cycleCounter.getText().toString().trim();
                e.putLong("cycleStartCounter", cc.isEmpty() ? -1 : parseLong(cc, -1));
                e.putInt("cycleRollover", parseInt(cycleRollover, 0));
                e.apply();
                if (addressChanged) {
                    lastInfo = null;
                    lastInfoIp = "";
                    preflight = null; // un contrôle ne vaut que pour son adresse
                }
                toast(t("saved"));
                go(TAB_HOME, MORE_MENU);
            }
        });
        save.setMinHeight(dp(62));
        content.addView(save);
        content.addView(spacer(12));

        LinearLayout lang = card();
        LinearLayout r = row();
        r.addView(iconBadge(Ui.GLOBE, cAccent, cAccentSoft, 44, 24));
        TextView v = text(t("language_note"), 15, cMuted, 0);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(12), 0, 0, 0);
        r.addView(v, p);
        lang.addView(r);
        content.addView(lang);
        content.addView(safetyCard());
    }

    private int parseInt(EditText e, int fallback) {
        try {
            return Integer.parseInt(e.getText().toString().trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    private long parseLong(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    // ------------------------------------------------------------- diagnostic
    // Le seul endroit où les codes bruts s'affichent, à dessein.

    private void diagnosticScreen() {
        subHeader(t("diagnostic_title"), t("diagnostic_subtitle"));

        LinearLayout note = softCard(cWarnSoft);
        LinearLayout r = row();
        r.addView(iconView(Ui.ALERT, cWarn, 23));
        TextView v = text(t("diagnostic_raw_note"), 14, cText, 0);
        LinearLayout.LayoutParams p = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.weight = 1f;
        p.setMargins(dp(12), 0, 0, 0);
        r.addView(v, p);
        note.addView(r);
        content.addView(note);

        if (diagRunning) {
            LinearLayout hero = heroCard();
            LinearLayout row2 = row();
            row2.addView(spinner(0xFF55E0C2));
            TextView label = text(t("diagnostic_running"), 18, Color.WHITE, 1);
            LinearLayout.LayoutParams lp2 = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp2.weight = 1f;
            lp2.setMargins(dp(14), 0, 0, 0);
            row2.addView(label, lp2);
            hero.addView(row2);
            content.addView(hero);
        } else {
            Button run = button(t("diagnostic_run"), Ui.DIAGNOSTIC, BTN_PRIMARY,
                    new View.OnClickListener() {
                        public void onClick(View view) { runDiagnostic(); }
                    });
            run.setMinHeight(dp(62));
            content.addView(run);
            content.addView(spacer(8));
        }

        if (!diagnosticReport.isEmpty()) {
            LinearLayout actions = row();
            Button copy = button(t("diagnostic_copy"), Ui.COPY, BTN_SECONDARY,
                    new View.OnClickListener() {
                        public void onClick(View view) {
                            ClipboardManager cm =
                                    (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText(
                                        "SmartPrinter", diagnosticReport));
                                toast(t("diagnostic_copied"));
                            }
                        }
                    });
            LinearLayout.LayoutParams cp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            cp.weight = 1f;
            cp.setMargins(0, dp(5), dp(6), dp(5));
            copy.setLayoutParams(cp);
            copy.setTextSize(14);
            actions.addView(copy);
            Button share = button(t("diagnostic_share"), Ui.SHARE, BTN_SECONDARY,
                    new View.OnClickListener() {
                        public void onClick(View view) {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("text/plain");
                            i.putExtra(Intent.EXTRA_SUBJECT, "SmartPrinter");
                            i.putExtra(Intent.EXTRA_TEXT, diagnosticReport);
                            startActivity(Intent.createChooser(i, t("diagnostic_share")));
                        }
                    });
            LinearLayout.LayoutParams shp = lp(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            shp.weight = 1f;
            shp.setMargins(dp(6), dp(5), 0, dp(5));
            share.setLayoutParams(shp);
            share.setTextSize(14);
            actions.addView(share);
            content.addView(actions);
            content.addView(spacer(10));
        }

        LinearLayout terminal = column();
        terminal.setBackground(rounded(0xFF081D33, 22, 0));
        terminal.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout.LayoutParams tp = matchWrap();
        tp.setMargins(0, 0, 0, dp(14));
        terminal.setLayoutParams(tp);
        TextView out = text(diagnosticReport.isEmpty() ? t("diagnostic_empty") : diagnosticReport,
                11, 0xFFC7DCEC, 0);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextIsSelectable(true);
        terminal.addView(out);
        content.addView(terminal);
    }

    private void runDiagnostic() {
        if (diagRunning) return;
        diagRunning = true;
        final String address = ip();
        render(false);
        runAsync(new Runnable() {
            public void run() {
                StringBuilder sb = new StringBuilder();
                sb.append("SmartPrinter 2.0 — diagnostic du ")
                        .append(new SimpleDateFormat("d MMMM yyyy HH:mm", locale())
                                .format(new Date()))
                        .append("\nAdresse : ").append(address).append("\n\n");
                PrinterApi.Info info = PrinterApi.fetch(address);
                lastInfo = info;
                lastInfoIp = address;
                sb.append("Joignable : ").append(info.reachable ? "oui" : "non")
                        .append(" · LEDM : ").append(info.ledmOk ? "oui" : "non")
                        .append(" · CDM : ").append(info.cdmOk ? "oui" : "non").append("\n");
                sb.append("Modèle lu : ").append(info.model)
                        .append("\nÉtat lu : ").append(info.status)
                        .append("\nCartouches lues : ").append(info.inks.size())
                        .append("\nTotal pages : ").append(info.totalPages)
                        .append("\nCompteur abonnement : ").append(info.subscriptionPages)
                        .append("\n\n");
                if (!lastRawDetail.isEmpty()) {
                    sb.append("===== Dernier envoi / scan (brut)\n")
                            .append(lastRawDetail).append("\n\n");
                }
                for (Map.Entry<String, String> e : info.raw.entrySet()) {
                    sb.append("===== ").append(e.getKey()).append("\n")
                            .append(e.getValue()).append("\n\n");
                }
                try {
                    Net.Resp cap = Escl.capabilities(address);
                    sb.append("===== eSCL ScannerCapabilities\nHTTP ").append(cap.code)
                            .append(" (").append(cap.millis).append(" ms)\n")
                            .append(PrinterApi.truncate(cap.text(), 6000)).append("\n\n");
                } catch (Exception e) {
                    sb.append("===== eSCL ScannerCapabilities\nErreur : ")
                            .append(PrinterApi.shortError(e)).append("\n\n");
                }
                try {
                    Net.Resp st = Escl.status(address);
                    sb.append("===== eSCL ScannerStatus\nHTTP ").append(st.code).append("\n")
                            .append(PrinterApi.truncate(st.text(), 2000)).append("\n\n");
                } catch (Exception e) {
                    sb.append("===== eSCL ScannerStatus\nErreur : ")
                            .append(PrinterApi.shortError(e)).append("\n\n");
                }
                try {
                    Net.Resp r = Ipp.getPrinterAttributes(address);
                    sb.append("===== IPP Get-Printer-Attributes (port 631)\nHTTP ")
                            .append(r.code).append(" (").append(r.millis).append(" ms)\n")
                            .append(Ipp.describe(r.body, 6000)).append("\n");
                } catch (Exception e) {
                    sb.append("===== IPP\nErreur : ").append(PrinterApi.shortError(e)).append("\n");
                }
                diagnosticReport = sb.toString();
                ui(new Runnable() {
                    public void run() {
                        diagRunning = false;
                        if (tab == TAB_MORE && morePage == MORE_DIAG) render(false);
                    }
                });
            }
        });
    }
}
