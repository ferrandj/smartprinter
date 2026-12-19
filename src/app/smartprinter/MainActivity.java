package app.smartprinter;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfDocument;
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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * SmartPrinter — remplacement local de l'application HP officielle.
 *
 * Tout se passe sur le réseau de la maison : aucune donnée ne part chez HP
 * ni ailleurs. L'imprimante, elle, doit garder son accès Internet, sinon
 * HP+ / Instant Ink finit par bloquer l'impression.
 */
public class MainActivity extends Activity {

    private static final int BLUE = 0xFF0B5CAD;
    private static final int DARK = 0xFF14202B;
    private static final int GREY = 0xFF5A6B7A;
    private static final int BG = 0xFFF2F5F8;
    private static final int REQ_FILE = 42;

    private SharedPreferences prefs;
    private LinearLayout content;
    private PrinterApi.Info lastInfo;
    private String diagnosticReport = "";
    private Uri chosenFile;
    private String chosenName = "";
    private String chosenType = "";
    private TextView printStatus;

    // ------------------------------------------------------------ utilitaires

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private String ip() {
        return prefs.getString("ip", "").trim();
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(2), 0, dp(2));
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.WHITE);
        g.setCornerRadius(dp(14));
        c.setBackground(g);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        c.setLayoutParams(lp);
        c.setElevation(dp(1));
        return c;
    }

    private Button button(String label, boolean primary, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        if (primary) {
            g.setColor(BLUE);
            b.setTextColor(Color.WHITE);
        } else {
            g.setColor(0xFFE3EAF1);
            b.setTextColor(DARK);
        }
        b.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        lp.setMargins(0, dp(6), 0, dp(6));
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private EditText field(String label, String value, boolean numeric, LinearLayout parent) {
        parent.addView(text(label, 13, GREY, true));
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(16);
        e.setSingleLine(true);
        if (numeric) e.setInputType(InputType.TYPE_CLASS_NUMBER);
        parent.addView(e);
        return e;
    }

    private Spinner spinner(String label, String[] items, int selected, LinearLayout parent) {
        parent.addView(text(label, 13, GREY, true));
        Spinner s = new Spinner(this);
        ArrayAdapter<String> a = new ArrayAdapter<String>(
                this, android.R.layout.simple_spinner_dropdown_item, items);
        s.setAdapter(a);
        s.setSelection(selected);
        s.setMinimumHeight(dp(52));
        parent.addView(s);
        return s;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void runAsync(final Runnable work) {
        Executors.newSingleThreadExecutor().execute(work);
    }

    private void ui(Runnable r) {
        runOnUiThread(r);
    }

    // ------------------------------------------------------------------ cadre

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("smartprinter", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(DARK);
        header.setPadding(dp(18), dp(16), dp(18), dp(12));
        TextView title = text("SmartPrinter", 24, Color.WHITE, true);
        TextView sub = text("100 % réseau local, aucun cloud",
                12, 0xFFB9C7D4, false);
        header.addView(title);
        header.addView(sub);
        root.addView(header);

        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setBackgroundColor(Color.WHITE);
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4));
        String[] names = {"Accueil", "Scan", "Imprimer", "Diagnostic", "Réglages"};
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            Button b = new Button(this);
            b.setText(names[i]);
            b.setAllCaps(false);
            b.setTextSize(12);
            b.setTextColor(BLUE);
            b.setBackgroundColor(Color.TRANSPARENT);
            b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(48), 1f));
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { show(index); }
            });
            tabs.addView(b);
        }
        root.addView(tabs);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(14), dp(14), dp(14), dp(28));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        show(0);
    }

    private void show(int index) {
        content.removeAllViews();
        if (ip().isEmpty() && index != 4) { setupScreen(); return; }
        if (index == 0) home();
        else if (index == 1) scanScreen();
        else if (index == 2) printScreen();
        else if (index == 3) diagnosticScreen();
        else settingsScreen();
    }


    /** Premier lancement : aucune adresse n'est intégrée à l'application. */
    private void setupScreen() {
        LinearLayout c = card();
        c.addView(text("Bienvenue dans SmartPrinter", 20, DARK, true));
        c.addView(text("Indique l'adresse IP locale de ton imprimante. "
                + "Tu la trouves dans ses réglages réseau, sur son écran ou dans "
                + "l'interface de ta box. Elle reste uniquement sur ce téléphone.",
                14, GREY, false));
        final EditText ipField = field("Adresse IP de l'imprimante", "", false, c);
        ipField.setHint("ex. 192.168.1.50");
        c.addView(button("Enregistrer et continuer", true, new View.OnClickListener() {
            public void onClick(View v) {
                String value = ipField.getText().toString().trim();
                if (value.isEmpty()) { toast("Saisis l'adresse IP de l'imprimante."); return; }
                prefs.edit().putString("ip", value).apply();
                show(0);
            }
        }));
        content.addView(c);
    }

    // ---------------------------------------------------------------- accueil

    private void home() {
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        content.addView(box);
        content.addView(button("Actualiser", true, new View.OnClickListener() {
            public void onClick(View v) { loadHome(box); }
        }));
        LinearLayout warn = card();
        warn.addView(text("À savoir", 15, DARK, true));
        warn.addView(text("Cette appli ne parle qu'à ton imprimante, sur ton Wi-Fi. "
                + "Ne coupe pas l'accès Internet de l'imprimante : HP+ et Instant Ink "
                + "finissent par bloquer l'impression si elle ne peut plus joindre HP. "
                + "Ne l'expose jamais directement sur Internet.", 13, GREY, false));
        content.addView(warn);
        loadHome(box);
    }

    private void loadHome(final LinearLayout box) {
        box.removeAllViews();
        LinearLayout c = card();
        c.addView(text("Connexion à " + ip() + "…", 15, DARK, false));
        ProgressBar p = new ProgressBar(this);
        c.addView(p);
        box.addView(c);
        final String address = ip();
        runAsync(new Runnable() {
            public void run() {
                final PrinterApi.Info info = PrinterApi.fetch(address);
                lastInfo = info;
                ui(new Runnable() {
                    public void run() { renderHome(box, info); }
                });
            }
        });
    }

    private void renderHome(LinearLayout box, PrinterApi.Info info) {
        box.removeAllViews();
        LinearLayout c = card();
        if (!info.reachable) {
            c.addView(text("Imprimante injoignable", 19, 0xFFB3261E, true));
            c.addView(text("Aucune réponse de " + ip() + ". Vérifie qu'elle est allumée, "
                    + "que ton téléphone est sur le même Wi-Fi (pas en données mobiles, "
                    + "pas sur un VPN qui isole le réseau local), et que l'IP est toujours "
                    + "la bonne dans Réglages. L'écran Diagnostic donne le détail.", 14, DARK, false));
            box.addView(c);
            return;
        }
        c.addView(text(info.model.isEmpty() ? "Imprimante réseau" : info.model, 19, DARK, true));
        StringBuilder meta = new StringBuilder();
        meta.append(ip());
        if (!info.serial.isEmpty()) meta.append(" · n° ").append(info.serial);
        if (!info.firmware.isEmpty()) meta.append("\nFirmware : ").append(info.firmware);
        meta.append("\nProtocoles : ");
        meta.append(info.ledmOk ? "LEDM " : "");
        meta.append(info.cdmOk ? "CDM" : "");
        c.addView(text(meta.toString(), 13, GREY, false));
        c.addView(text("État : " + (info.status.isEmpty() ? "non communiqué" : info.status),
                16, DARK, true));
        if (info.alerts.isEmpty()) {
            c.addView(text("Aucune alerte.", 14, GREY, false));
        } else {
            for (String a : info.alerts) c.addView(text("⚠ " + a, 14, 0xFFB3261E, false));
        }
        box.addView(c);

        LinearLayout inkCard = card();
        inkCard.addView(text("Encre", 17, DARK, true));
        if (info.inks.isEmpty()) {
            inkCard.addView(text("Niveaux non lisibles avec ce firmware. Lance le Diagnostic "
                    + "et envoie le rapport : on ajustera la lecture à tes vraies réponses.",
                    14, GREY, false));
        } else {
            for (PrinterApi.Ink ink : info.inks) {
                String line = ink.label + (ink.percent >= 0 ? " — " + ink.percent + " %" : "");
                inkCard.addView(text(line, 15, DARK, true));
                if (ink.percent >= 0) {
                    ProgressBar bar = new ProgressBar(this, null,
                            android.R.attr.progressBarStyleHorizontal);
                    bar.setMax(100);
                    bar.setProgress(Math.max(0, Math.min(100, ink.percent)));
                    bar.setMinimumHeight(dp(14));
                    inkCard.addView(bar);
                }
                String extra = "";
                if (!ink.pagesRemaining.isEmpty())
                    extra += "Pages restantes estimées : " + ink.pagesRemaining + "  ";
                if (!ink.state.isEmpty()) extra += ink.state;
                if (!extra.trim().isEmpty()) inkCard.addView(text(extra.trim(), 13, GREY, false));
            }
        }
        box.addView(inkCard);

        LinearLayout pages = card();
        pages.addView(text("Compteurs", 17, DARK, true));
        if (info.totalPages >= 0) pages.addView(text("Total imprimé : " + info.totalPages + " pages", 15, DARK, false));
        if (info.colorPages >= 0) pages.addView(text("Couleur : " + info.colorPages, 14, GREY, false));
        if (info.monoPages >= 0) pages.addView(text("Noir et blanc : " + info.monoPages, 14, GREY, false));
        if (info.subscriptionPages >= 0)
            pages.addView(text("Compteur d'abonnement cumulé : " + info.subscriptionPages, 14, GREY, false));
        if (info.totalPages < 0 && info.subscriptionPages < 0)
            pages.addView(text("Aucun compteur exposé par ce firmware.", 14, GREY, false));
        box.addView(pages);

        box.addView(instantInkCard(info));
    }

    private LinearLayout instantInkCard(PrinterApi.Info info) {
        LinearLayout c = card();
        c.addView(text("Instant Ink", 17, DARK, true));
        if (info.subscriptionPages < 0) {
            c.addView(text("Ton firmware n'expose pas le compteur d'abonnement en local "
                    + "(fréquent sur les firmwares HP+ récents, qui ne gardent que le CDM). "
                    + "Le solde officiel n'existe alors que sur le portail HP. "
                    + "Si le Diagnostic montre un compteur qu'on a raté, on le branchera.",
                    14, GREY, false));
            return c;
        }
        int plan = prefs.getInt("plan", 0);
        long cycleStart = prefs.getLong("cycleStartCounter", -1);
        int rollover = prefs.getInt("cycleRollover", 0);
        int rolloverMax = prefs.getInt("rolloverMax", 0);
        if (plan <= 0 || cycleStart < 0) {
            c.addView(text("Compteur d'abonnement lisible : " + info.subscriptionPages
                    + ". Renseigne ton forfait et le recalage dans Réglages pour voir "
                    + "les pages restantes.", 14, DARK, false));
            return c;
        }
        long used = info.subscriptionPages - cycleStart;
        if (used < 0) used = 0;
        long allowance = plan + Math.min(rollover, rolloverMax > 0 ? rolloverMax : rollover);
        long remaining = allowance - used;
        c.addView(text(remaining + " pages restantes", 22,
                remaining < 0 ? 0xFFB3261E : BLUE, true));
        c.addView(text(used + " pages utilisées sur " + allowance + " ce cycle ("
                + plan + " de forfait"
                + (rollover > 0 ? " + " + Math.min(rollover, rolloverMax > 0 ? rolloverMax : rollover) + " de report" : "")
                + ").", 14, DARK, false));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax((int) Math.max(1, allowance));
        bar.setProgress((int) Math.min(allowance, used));
        bar.setMinimumHeight(dp(14));
        c.addView(bar);
        c.addView(text("Prochain renouvellement : " + nextRenewal()
                + "\nReconstitution locale à partir du compteur de l'imprimante : "
                + "le portail HP reste la référence, recale de temps en temps.", 13, GREY, false));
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
        return new SimpleDateFormat("d MMMM yyyy", Locale.FRENCH).format(next.getTime());
    }

    // ------------------------------------------------------------------- scan

    private void scanScreen() {
        LinearLayout c = card();
        c.addView(text("Numériser", 19, DARK, true));
        c.addView(text("Pose le document, puis lance. Le fichier arrive dans "
                + "Téléchargements / SmartPrinter Scans.", 13, GREY, false));
        final Spinner source = spinner("Source",
                new String[]{"Vitre", "Chargeur automatique"}, 0, c);
        final Spinner dpi = spinner("Résolution",
                new String[]{"200 dpi", "300 dpi", "600 dpi"}, 1, c);
        final Spinner color = spinner("Couleurs",
                new String[]{"Couleur", "Niveaux de gris"}, 0, c);
        final Spinner format = spinner("Format",
                new String[]{"PDF", "Image JPEG"}, 0, c);
        final TextView status = text("", 14, DARK, false);
        c.addView(button("Lancer le scan", true, new View.OnClickListener() {
            public void onClick(View v) {
                final String src = source.getSelectedItemPosition() == 0 ? "Platen" : "Feeder";
                final int res = new int[]{200, 300, 600}[dpi.getSelectedItemPosition()];
                final boolean col = color.getSelectedItemPosition() == 0;
                final boolean pdf = format.getSelectedItemPosition() == 0;
                final String mime = pdf ? "application/pdf" : "image/jpeg";
                final String address = ip();
                status.setText("Démarrage…");
                runAsync(new Runnable() {
                    public void run() {
                        try {
                            byte[] doc = Escl.scan(address, src, res, col, mime,
                                    new Escl.Progress() {
                                        public void on(final String m) {
                                            ui(new Runnable() {
                                                public void run() { status.setText(m); }
                                            });
                                        }
                                    });
                            final String name = "scan-"
                                    + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.FRENCH).format(new Date())
                                    + (pdf ? ".pdf" : ".jpg");
                            final Uri uri = saveToDownloads(name, mime, doc);
                            ui(new Runnable() {
                                public void run() {
                                    status.setText("Enregistré : " + name
                                            + " (" + (doc.length / 1024) + " Ko) dans Téléchargements / SmartPrinter Scans");
                                    share(uri, mime, name);
                                }
                            });
                        } catch (final Exception e) {
                            ui(new Runnable() {
                                public void run() {
                                    status.setText("Échec : " + e.getMessage());
                                }
                            });
                        }
                    }
                });
            }
        }));
        c.addView(status);
        content.addView(c);
    }

    private Uri saveToDownloads(String name, String mime, byte[] data) throws Exception {
        ContentValues v = new ContentValues();
        v.put(MediaStore.Downloads.DISPLAY_NAME, name);
        v.put(MediaStore.Downloads.MIME_TYPE, mime);
        v.put(MediaStore.Downloads.RELATIVE_PATH, "Download/SmartPrinter Scans");
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("Impossible de créer le fichier dans Téléchargements.");
        OutputStream os = getContentResolver().openOutputStream(uri);
        if (os == null) throw new Exception("Impossible d'écrire le fichier.");
        os.write(data);
        os.close();
        return uri;
    }

    private void share(Uri uri, String mime, String name) {
        if (uri == null) return;
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.putExtra(Intent.EXTRA_SUBJECT, name);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Partager ou ouvrir le scan"));
    }

    // --------------------------------------------------------------- imprimer

    private void printScreen() {
        LinearLayout c = card();
        c.addView(text("Imprimer", 19, DARK, true));
        c.addView(text("PDF ou image. Deux chemins : IPP direct vers l'imprimante "
                + "(aucun service d'impression à installer), ou l'impression "
                + "d'Android si le direct est refusé par le firmware.", 13, GREY, false));
        printStatus = text(chosenFile == null ? "Aucun fichier choisi." : "Fichier : " + chosenName,
                14, DARK, true);
        c.addView(printStatus);
        c.addView(button("Choisir un fichier", false, new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "image/*"});
                startActivityForResult(i, REQ_FILE);
            }
        }));
        c.addView(button("Imprimer en direct (IPP)", true, new View.OnClickListener() {
            public void onClick(View v) { printIpp(); }
        }));
        c.addView(button("Imprimer via Android", false, new View.OnClickListener() {
            public void onClick(View v) { printViaAndroid(); }
        }));
        content.addView(c);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == REQ_FILE && result == RESULT_OK && data != null && data.getData() != null) {
            chosenFile = data.getData();
            chosenType = getContentResolver().getType(chosenFile);
            if (chosenType == null) chosenType = "";
            chosenName = displayName(chosenFile);
            if (printStatus != null) printStatus.setText("Fichier : " + chosenName);
        }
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
        if (in == null) throw new Exception("Fichier illisible.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return out.toByteArray();
    }

    private boolean isPdf() {
        return chosenType.contains("pdf") || chosenName.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    /** Les images partent en JPEG, le format que les HP acceptent en IPP. */
    private byte[] toJpeg(byte[] raw) throws Exception {
        Bitmap b = BitmapFactory.decodeByteArray(raw, 0, raw.length);
        if (b == null) throw new Exception("Image illisible.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 92, out);
        return out.toByteArray();
    }

    private void printIpp() {
        if (chosenFile == null) { toast("Choisis d'abord un fichier."); return; }
        final String address = ip();
        printStatus.setText("Envoi à l'imprimante…");
        runAsync(new Runnable() {
            public void run() {
                try {
                    byte[] raw = readChosen();
                    boolean pdf = isPdf();
                    byte[] doc = pdf ? raw : toJpeg(raw);
                    Net.Resp r = Ipp.printJob(address, doc,
                            pdf ? "application/pdf" : "image/jpeg", chosenName);
                    final int code = Ipp.statusCode(r.body);
                    final String detail = Ipp.describe(r.body, 600);
                    ui(new Runnable() {
                        public void run() {
                            if (code >= 0 && code < 0x0100) {
                                printStatus.setText("Envoyé. L'impression devrait démarrer.\n" + detail);
                            } else {
                                printStatus.setText("Refusé en IPP direct (" + Ipp.statusText(code)
                                        + "). Essaie « Imprimer via Android ».\n" + detail);
                            }
                        }
                    });
                } catch (final Exception e) {
                    ui(new Runnable() {
                        public void run() {
                            printStatus.setText("Échec IPP : " + PrinterApi.shortError(e)
                                    + "\nEssaie « Imprimer via Android », et regarde le Diagnostic.");
                        }
                    });
                }
            }
        });
    }

    private void printViaAndroid() {
        if (chosenFile == null) { toast("Choisis d'abord un fichier."); return; }
        final byte[] pdfBytes;
        try {
            byte[] raw = readChosen();
            pdfBytes = isPdf() ? raw : imageToPdf(raw);
        } catch (Exception e) {
            toast("Fichier illisible : " + e.getMessage());
            return;
        }
        PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
        if (pm == null) { toast("Service d'impression Android indisponible."); return; }
        pm.print(chosenName, new PrintDocumentAdapter() {
            @Override
            public void onLayout(PrintAttributes oldA, PrintAttributes newA,
                                 CancellationSignal signal, LayoutResultCallback cb, Bundle extras) {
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
        if (b == null) throw new Exception("Image illisible.");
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

    // ------------------------------------------------------------- diagnostic

    private void diagnosticScreen() {
        LinearLayout c = card();
        c.addView(text("Diagnostic", 19, DARK, true));
        c.addView(text("Teste LEDM, CDM, eSCL et IPP sur " + ip() + " et affiche les "
                + "réponses brutes. C'est ce rapport qu'il faut envoyer à Cacahuète "
                + "si quelque chose ne s'affiche pas : il contient l'IP locale et le "
                + "numéro de série, rien d'autre de personnel.", 13, GREY, false));
        final TextView out = text(diagnosticReport.isEmpty() ? "Pas encore lancé." : diagnosticReport,
                11, DARK, false);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextIsSelectable(true);
        c.addView(button("Lancer les tests", true, new View.OnClickListener() {
            public void onClick(View v) {
                out.setText("Tests en cours…");
                final String address = ip();
                runAsync(new Runnable() {
                    public void run() {
                        StringBuilder sb = new StringBuilder();
                        sb.append("SmartPrinter — diagnostic du ")
                                .append(new SimpleDateFormat("d MMMM yyyy HH:mm", Locale.FRENCH).format(new Date()))
                                .append("\nAdresse : ").append(address).append("\n\n");
                        PrinterApi.Info info = PrinterApi.fetch(address);
                        lastInfo = info;
                        sb.append("Joignable : ").append(info.reachable ? "oui" : "non")
                                .append(" · LEDM : ").append(info.ledmOk ? "oui" : "non")
                                .append(" · CDM : ").append(info.cdmOk ? "oui" : "non").append("\n");
                        sb.append("Modèle lu : ").append(info.model)
                                .append("\nÉtat lu : ").append(info.status)
                                .append("\nCartouches lues : ").append(info.inks.size())
                                .append("\nTotal pages : ").append(info.totalPages)
                                .append("\nCompteur abonnement : ").append(info.subscriptionPages)
                                .append("\n\n");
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
                            public void run() { out.setText(diagnosticReport); }
                        });
                    }
                });
            }
        }));
        c.addView(button("Copier le rapport", false, new View.OnClickListener() {
            public void onClick(View v) {
                ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Diagnostic SmartPrinter", diagnosticReport));
                    toast("Rapport copié.");
                }
            }
        }));
        c.addView(button("Partager le rapport", false, new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_SUBJECT, "Diagnostic SmartPrinter");
                i.putExtra(Intent.EXTRA_TEXT, diagnosticReport);
                startActivity(Intent.createChooser(i, "Envoyer le rapport"));
            }
        }));
        c.addView(out);
        content.addView(c);
    }

    // ---------------------------------------------------------------- réglages

    private void settingsScreen() {
        LinearLayout c = card();
        c.addView(text("Réglages", 19, DARK, true));
        final EditText ipField = field("Adresse IP de l'imprimante", ip(), false, c);
        ipField.setHint("ex. 192.168.1.50");
        c.addView(text("Pense à réserver cette IP dans ta box (bail DHCP statique), "
                + "sinon elle peut changer au redémarrage.", 12, GREY, false));
        content.addView(c);

        LinearLayout ink = card();
        ink.addView(text("Instant Ink", 17, DARK, true));
        ink.addView(text("Le solde est reconstitué depuis le compteur local : "
                + "il faut lui dire ton forfait et le recaler une fois sur le portail HP.",
                13, GREY, false));
        final EditText plan = field("Forfait (pages par mois)",
                String.valueOf(prefs.getInt("plan", 0)), true, ink);
        final EditText rolloverMax = field("Report maximal autorisé",
                String.valueOf(prefs.getInt("rolloverMax", 0)), true, ink);
        final EditText renewal = field("Jour de renouvellement (1 à 28)",
                String.valueOf(prefs.getInt("renewalDay", 1)), true, ink);
        final EditText cycleCounter = field("Compteur d'abonnement au début du cycle",
                prefs.getLong("cycleStartCounter", -1) < 0 ? ""
                        : String.valueOf(prefs.getLong("cycleStartCounter", -1)), true, ink);
        final EditText cycleRollover = field("Pages reportées au début de ce cycle",
                String.valueOf(prefs.getInt("cycleRollover", 0)), true, ink);
        if (lastInfo != null && lastInfo.subscriptionPages >= 0) {
            ink.addView(text("Compteur lu à l'instant : " + lastInfo.subscriptionPages,
                    13, BLUE, true));
            ink.addView(button("Recaler : le cycle commence maintenant", false,
                    new View.OnClickListener() {
                        public void onClick(View v) {
                            cycleCounter.setText(String.valueOf(lastInfo.subscriptionPages));
                            toast("Compteur de début de cycle rempli. Pense à enregistrer.");
                        }
                    }));
        }
        content.addView(ink);

        content.addView(button("Enregistrer", true, new View.OnClickListener() {
            public void onClick(View v) {
                SharedPreferences.Editor e = prefs.edit();
                e.putString("ip", ipField.getText().toString().trim());
                e.putInt("plan", parseInt(plan, 0));
                e.putInt("rolloverMax", parseInt(rolloverMax, 0));
                int day = parseInt(renewal, 1);
                e.putInt("renewalDay", Math.max(1, Math.min(28, day)));
                String cc = cycleCounter.getText().toString().trim();
                e.putLong("cycleStartCounter", cc.isEmpty() ? -1 : parseLong(cc, -1));
                e.putInt("cycleRollover", parseInt(cycleRollover, 0));
                e.apply();
                toast("Réglages enregistrés.");
                show(0);
            }
        }));

        LinearLayout about = card();
        about.addView(text("Sécurité", 15, DARK, true));
        about.addView(text("Lecture seule, sauf le scan et l'impression que tu lances. "
                + "Aucun redémarrage, aucun reset, aucun effacement, aucun compte HP, "
                + "aucune donnée envoyée hors de chez toi. Le certificat auto-signé de "
                + "l'imprimante n'est accepté que pour l'adresse configurée ci-dessus.",
                13, GREY, false));
        content.addView(about);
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
}
