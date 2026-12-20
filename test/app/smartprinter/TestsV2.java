package app.smartprinter;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;
import javax.net.ssl.SSLHandshakeException;

/**
 * Tests v2 : textes fr/en/es, traduction des états de l'imprimante et PDF
 * multi-pages. Les JPEG de test sont de vrais JPEG fabriqués ici avec
 * javax.imageio (tests uniquement, jamais dans l'appli). Aucune vraie
 * imprimante, aucune donnée réelle.
 */
public class TestsV2 {

    private static int passed = 0;
    private static int failed = 0;

    private static void check(String name, boolean ok, Object detail) {
        if (ok) {
            passed++;
            System.out.println("  ok   " + name);
        } else {
            failed++;
            System.out.println("  ECHEC " + name + " -> " + detail);
        }
    }

    /** Le contrat de clés promis à l'UI, contrôle pré-impression compris. */
    private static final String[] CONTRAT = {
            "nav_home", "nav_scan", "nav_print", "nav_more", "nav_settings", "nav_diagnostic",
            "home_title", "home_subtitle", "checking", "refresh", "connected",
            "unreachable_title", "unreachable_body", "change_address",
            "printer_ready_label", "alerts_title", "no_alerts", "ink_title", "ink_unknown",
            "ink_pages_left", "ink_low", "counters_title", "pages_total", "pages_color",
            "pages_mono", "pages_unit",
            "plan_title", "plan_used", "plan_remaining", "plan_of", "plan_unavailable",
            "plan_not_configured", "plan_renewal", "plan_rollover_note", "plan_over",
            "device_title", "model", "serial", "firmware", "address", "protocol",
            "unknown", "not_available",
            "scan_title", "scan_subtitle", "scan_source", "platen", "feeder", "resolution",
            "color", "grayscale", "scan_start", "scan_add_page", "scan_scanning",
            "scan_sending", "scan_waiting", "scan_empty_title", "scan_empty_body",
            "scan_pages_count", "page_n", "scan_tap_zoom", "scan_delete_page",
            "scan_move_before", "scan_move_after", "scan_clear_all", "scan_clear_confirm",
            "scan_save_pdf", "scan_save_images", "scan_saved_pdf", "scan_saved_images",
            "scan_error_title", "scan_failed", "scan_no_pages", "close",
            "print_title", "print_subtitle", "print_choose", "print_no_file", "print_direct",
            "print_direct_body", "print_android", "print_android_body", "print_sending",
            "print_sent", "print_failed", "print_file_types",
            "settings_title", "settings_subtitle", "ip_label", "ip_hint", "ip_example",
            "plan_pages_month", "plan_rollover_max", "renewal_day", "cycle_start_counter",
            "cycle_rollover", "recalibrate", "recalibrate_body", "save", "saved", "invalid_ip",
            "safety_title", "safety_body", "language_note",
            "diagnostic_title", "diagnostic_subtitle", "diagnostic_run", "diagnostic_running",
            "diagnostic_copy", "diagnostic_share", "diagnostic_copied", "diagnostic_empty",
            "diagnostic_raw_note",
            "welcome_title", "welcome_body", "welcome_start", "welcome_ip_help",
            "more_title", "about_title", "about_body", "version",
            "common_cancel", "common_ok", "common_delete", "common_share", "common_retry",
            "common_error", "common_done", "common_back",
            "check_title", "check_running", "check_again", "check_green", "check_orange",
            "check_red", "check_green_body", "check_orange_body", "check_red_body",
            "check_reachable", "check_unreachable", "check_stability", "check_stable",
            "check_unstable", "check_latency", "check_state", "check_paper_ok", "check_ink_ok",
            "check_ink_low", "check_no_blocking", "check_waking", "check_awake",
            "check_sleeping", "check_busy", "check_accepting", "check_not_accepting",
            "print_blocked", "print_anyway", "print_check_first", "print_job_accepted",
            "print_job_printing", "print_job_waiting", "print_job_done", "print_job_stuck",
            "print_job_error", "print_job_canceled", "print_job_unknown",
            "print_no_resend_note", "print_sending_once"
    };

    public static void main(String[] args) throws Exception {
        Locale localeOrigine = Locale.getDefault();
        try {
            i18n();
            etats();
            cartouchesEtErreurs();
            pdf();
        } finally {
            I18n.setLanguageForTest(null);
            Locale.setDefault(localeOrigine);
        }
        System.out.println("\n" + passed + " tests v2 reussis, " + failed + " echecs");
        if (failed > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ i18n

    private static String formats(String text) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("%[a-zA-Z%]").matcher(text);
        while (m.find()) sb.append(m.group());
        return sb.toString();
    }

    private static void i18n() {
        System.out.println("== I18n : parite, contrat, langues ==");
        check("memes cles fr/en/es",
                I18n.keys("fr").equals(I18n.keys("en"))
                        && I18n.keys("en").equals(I18n.keys("es")),
                I18n.keys("fr").size() + "/" + I18n.keys("en").size()
                        + "/" + I18n.keys("es").size());
        System.out.println("    (" + I18n.keys("fr").size() + " cles par langue, "
                + CONTRAT.length + " au contrat UI)");

        List<String> manquantes = new ArrayList<String>();
        for (String k : CONTRAT) if (!I18n.keys("fr").contains(k)) manquantes.add(k);
        check("toutes les cles du contrat UI sont la", manquantes.isEmpty(), manquantes);

        List<String> soucis = new ArrayList<String>();
        for (String lang : new String[]{"fr", "en", "es"}) {
            I18n.setLanguageForTest(lang);
            for (String k : I18n.keys(lang)) {
                String text = I18n.t(k);
                if (text == null || text.trim().isEmpty()) soucis.add(lang + ":" + k + " vide");
                if (k.equals(text)) soucis.add(lang + ":" + k + " non traduit");
                if (Pattern.compile("\\bHP\\b|Instant Ink|HP\\+").matcher(text).find()) {
                    soucis.add(lang + ":" + k + " marque");
                }
            }
        }
        check("aucun texte vide, aucune marque, rien d'oublie", soucis.isEmpty(), soucis);

        // Les %d/%s doivent etre les memes dans les trois langues, sinon
        // l'UI planterait dans une langue et pas dans l'autre.
        List<String> formatsDifferents = new ArrayList<String>();
        for (String k : I18n.keys("fr")) {
            I18n.setLanguageForTest("fr");
            String fr = formats(I18n.t(k));
            I18n.setLanguageForTest("en");
            String en = formats(I18n.t(k));
            I18n.setLanguageForTest("es");
            String es = formats(I18n.t(k));
            if (!fr.equals(en) || !en.equals(es)) {
                formatsDifferents.add(k + " " + fr + "/" + en + "/" + es);
            }
        }
        check("arguments %d/%s identiques dans les 3 langues",
                formatsDifferents.isEmpty(), formatsDifferents);

        I18n.setLanguageForTest(null);
        Locale.setDefault(Locale.GERMAN);
        check("allemand -> anglais par defaut", "en".equals(I18n.language()), I18n.language());
        Locale.setDefault(Locale.JAPANESE);
        check("japonais -> anglais par defaut", "en".equals(I18n.language()), I18n.language());
        Locale.setDefault(Locale.FRANCE);
        check("fr_FR -> fr", "fr".equals(I18n.language()), I18n.language());
        Locale.setDefault(new Locale("es", "MX"));
        check("es_MX -> es", "es".equals(I18n.language()), I18n.language());

        I18n.setLanguageForTest("fr");
        check("langue forcee", "Accueil".equals(I18n.t("nav_home")), I18n.t("nav_home"));
        I18n.setLanguageForTest(null);
        check("null = retour auto", "es".equals(I18n.language()), I18n.language());
        check("cle absente = la cle, pas de crash",
                "cle_qui_nexiste_pas".equals(I18n.t("cle_qui_nexiste_pas")),
                I18n.t("cle_qui_nexiste_pas"));

        I18n.setLanguageForTest("fr");
        check("page_n %d", "Page 3".equals(I18n.t("page_n", 3)), I18n.t("page_n", 3));
        check("plan_remaining accepte un long",
                I18n.t("plan_remaining", 53L).contains("53"), I18n.t("plan_remaining", 53L));
        check("plan_used + plan_of se composent",
                (I18n.t("plan_used", 87) + " " + I18n.t("plan_of", 140))
                        .equals("87 pages utilisées sur 140 ce cycle"),
                I18n.t("plan_used", 87) + " " + I18n.t("plan_of", 140));
        check("ink_pages_left %s garde le texte de l'imprimante",
                I18n.t("ink_pages_left", "moins de 100").contains("moins de 100"),
                I18n.t("ink_pages_left", "moins de 100"));
        check("check_latency %d ms", I18n.t("check_latency", 42).contains("42 ms"),
                I18n.t("check_latency", 42));
        check("version %s", "Version 2.0".equals(I18n.t("version", "2.0")),
                I18n.t("version", "2.0"));
        check("sans argument : texte brut, aucun format",
                I18n.t("page_n").contains("%d") && I18n.t("page_n", new Object[0]).contains("%d"),
                I18n.t("page_n"));
        check("check_stable sans % : des arguments en trop ne cassent rien",
                !I18n.t("check_stable", 3, 3).contains("%"), I18n.t("check_stable", 3, 3));
        check("argument du mauvais type : pas de crash",
                I18n.t("page_n", "trois") != null, I18n.t("page_n", "trois"));

        I18n.setLanguageForTest("en");
        check("en : page plan, pas de marque",
                "Page plan".equals(I18n.t("plan_title")), I18n.t("plan_title"));
        I18n.setLanguageForTest("es");
        check("es : plan de paginas",
                "Plan de páginas".equals(I18n.t("plan_title")), I18n.t("plan_title"));
        I18n.setLanguageForTest("fr");
        check("feu vert honnete, pas de garantie",
                I18n.t("check_green_body").contains("pas une garantie absolue"),
                I18n.t("check_green_body"));
        check("travail coince : aucun renvoi automatique",
                I18n.t("print_job_stuck").contains("ne renverra rien toute seule"),
                I18n.t("print_job_stuck"));
    }

    // ----------------------------------------------------------------- etats

    /** {code brut, niveau attendu} : LEDM, CDM, IPP, eSCL, camelCase, tirets. */
    private static final Object[][] ETATS = {
            {"ready", 1}, {"Ready", 1}, {"idle", 1}, {"3", 1}, {"online", 1}, {"ok", 1},
            {"noError", 1}, {"sleep", 1}, {"standby", 1}, {"powerSave", 1},
            {"jobCompleted", 1},
            {"processing", 2}, {"4", 2}, {"busy", 2}, {"printing", 2}, {"scanning", 2},
            {"copying", 2}, {"warmingUp", 2}, {"initializing", 2}, {"subunit-warming-up", 2},
            {"cleaning", 2}, {"aligning", 2}, {"calibrating", 2}, {"firmwareUpdating", 2},
            {"cancelling", 2}, {"canceling", 2}, {"drying", 2}, {"pending", 2},
            {"selfTest", 2}, {"connecting-to-device", 2},
            {"paused", 3}, {"moving-to-paused", 3}, {"userInterventionRequired", 3},
            {"intervention-required", 3}, {"lowOnInk", 3}, {"toner-low", 3},
            {"marker-supply-low-warning", 3}, {"inkLowBlack", 3}, {"media-low", 3},
            {"paperLow", 3}, {"adfEmpty", 3}, {"feederEmpty", 3}, {"noDocument", 3},
            {"paperMismatch", 3}, {"maintenanceKitLow", 3}, {"wasteTonerFull", 3},
            {"opc-near-eol", 3}, {"coolingDown", 3}, {"notReady", 3}, {"cancelled", 3},
            {"warning", 3}, {"1042 warning", 3},
            {"stopped", 4}, {"5", 4}, {"offline", 4}, {"shutdown", 4}, {"turnedOff", 4},
            {"unavailable", 4}, {"jamInPrinter", 4}, {"media-jam", 4}, {"paperJam", 4},
            {"jamInADF", 4}, {"scannerJam", 4}, {"documentFeederJam", 4},
            {"doorOpen", 4}, {"cover-open", 4}, {"lidOpen", 4}, {"interlock-open", 4},
            {"outOfPaper", 4}, {"media-empty", 4}, {"paperOut", 4}, {"tray1Empty", 4},
            {"media-needed", 4}, {"input-tray-missing", 4}, {"output-tray-full", 4},
            {"cartridgeMissing", 4}, {"toner-cartridge-missing", 4}, {"inkEmpty", 4},
            {"toner-empty", 4}, {"nonGenuineCartridge", 4}, {"incompatibleCartridge", 4},
            {"printheadProblem", 4}, {"scannerFailure", 4}, {"spool-area-full", 4},
            {"networkError", 4}, {"error", 4}, {"1042 error", 4}, {"criticalError", 4},
    };

    private static void etats() {
        System.out.println("== Etats et alertes : niveaux, 3 langues, aucun code brut ==");
        I18n.setLanguageForTest("fr");
        List<String> mauvais = new ArrayList<String>();
        for (Object[] e : ETATS) {
            String raw = (String) e[0];
            int attendu = (Integer) e[1];
            if (StatusText.statusKind(raw) != attendu) {
                mauvais.add(raw + " niveau " + StatusText.statusKind(raw)
                        + " au lieu de " + attendu + " (" + StatusText.status(raw) + ")");
            }
        }
        check(ETATS.length + " etats connus au bon niveau", mauvais.isEmpty(), mauvais);

        for (String lang : new String[]{"fr", "en", "es"}) {
            I18n.setLanguageForTest(lang);
            List<String> fuites = new ArrayList<String>();
            for (Object[] e : ETATS) {
                String raw = (String) e[0];
                String text = StatusText.status(raw);
                if (text == null || text.trim().isEmpty()) fuites.add(raw + " vide");
                // Un code (camelCase, tirets, id numerique) ne doit jamais
                // ressortir ; un mot anglais simple comme « error » peut
                // legitiment apparaitre dans une phrase anglaise.
                boolean code = raw.matches(".*[a-z][A-Z].*")
                        || raw.contains("-") || raw.matches(".*[0-9].*");
                if (code && text.contains(raw)) fuites.add(raw + " -> " + text);
                if (text.equals(I18n.t("st_unknown"))) fuites.add(raw + " non reconnu");
            }
            check(lang + " : tous traduits, aucun code brut", fuites.isEmpty(), fuites);
        }

        I18n.setLanguageForTest("fr");
        check("bourrage en francais",
                StatusText.status("jamInPrinter").contains("Bourrage papier"),
                StatusText.status("jamInPrinter"));
        check("bourrage de chargeur != bourrage papier",
                !StatusText.status("jamInADF").equals(StatusText.status("jamInPrinter"))
                        && StatusText.status("jamInADF").contains("chargeur"),
                StatusText.status("jamInADF"));
        check("casse, tirets et espaces indifferents",
                StatusText.status("JAM-IN-PRINTER").equals(StatusText.status("jamInPrinter"))
                        && StatusText.status("Jam In Printer")
                                .equals(StatusText.status("jamInPrinter")),
                StatusText.status("JAM-IN-PRINTER"));
        check("alerte concatenee id + severite + description",
                StatusText.alert("jamInPrinter error Paper jam in the printer")
                        .equals(StatusText.status("jamInPrinter")),
                StatusText.alert("jamInPrinter error Paper jam in the printer"));
        check("encre basse + warning reste un avertissement d'encre",
                StatusText.alert("lowOnInk warning").equals(I18n.t("st_ink_low")),
                StatusText.alert("lowOnInk warning"));
        check("alerte inconnue mais grave : la severite est gardee",
                StatusText.alert("1042 error").equals(I18n.t("st_error")),
                StatusText.alert("1042 error"));
        check("notReady n'est pas prete",
                !StatusText.status("notReady").equals(I18n.t("st_ready")),
                StatusText.status("notReady"));
        check("bac de sortie vide n'est pas une panne de papier",
                !StatusText.status("outputTrayEmpty").equals(I18n.t("st_out_of_paper")),
                StatusText.status("outputTrayEmpty"));
        check("alertes en francais et espagnol reconnues",
                StatusText.alert("Bourrage papier").equals(I18n.t("st_paper_jam"))
                        && StatusText.alert("Atasco de papel").equals(I18n.t("st_paper_jam"))
                        && StatusText.alert("Sin papel").equals(I18n.t("st_out_of_paper")),
                StatusText.alert("Atasco de papel"));

        for (String lang : new String[]{"fr", "en", "es"}) {
            I18n.setLanguageForTest(lang);
            String inconnu = StatusText.status("xyzzyQuantum42");
            check(lang + " : inconnu propre, sans code, renvoie au diagnostic",
                    !inconnu.contains("xyzzy")
                            && inconnu.toLowerCase(Locale.ROOT).contains("diagn")
                            && StatusText.statusKind("xyzzyQuantum42") == 0
                            && !StatusText.alert("xyzzyQuantum42").contains("xyzzy"),
                    inconnu);
        }
        I18n.setLanguageForTest("fr");
        check("etat vide ou null : phrase honnete, niveau 0",
                StatusText.status("").equals(I18n.t("st_not_reported"))
                        && StatusText.status(null).equals(I18n.t("st_not_reported"))
                        && StatusText.statusKind(null) == 0
                        && StatusText.statusKind("  ") == 0,
                StatusText.status(""));
        check("alerte none / vide",
                StatusText.alert("none").equals(I18n.t("no_alerts"))
                        && !StatusText.alert("").isEmpty()
                        && !StatusText.alert(null).isEmpty(),
                StatusText.alert("none"));
        I18n.setLanguageForTest("es");
        check("es : bourrage et pret",
                StatusText.status("jamInPrinter").contains("Atasco")
                        && StatusText.status("ready").contains("Lista"),
                StatusText.status("jamInPrinter"));
        I18n.setLanguageForTest("en");
        check("en : plus de papier",
                StatusText.status("outOfPaper").contains("Out of paper"),
                StatusText.status("outOfPaper"));
    }

    private static void cartouchesEtErreurs() {
        System.out.println("== Cartouches, couleurs, erreurs ==");
        I18n.setLanguageForTest("en");
        check("prettyColor francais retraduit",
                "Black".equals(StatusText.colorName("Noir"))
                        && "Color".equals(StatusText.colorName("Couleur"))
                        && "Yellow".equals(StatusText.colorName("Jaune"))
                        && "Cartridge".equals(StatusText.colorName("Cartouche")),
                StatusText.colorName("Noir") + "/" + StatusText.colorName("Couleur"));
        check("codes bruts k/cmy/c/m/y",
                "Black".equals(StatusText.colorName("K"))
                        && "Color".equals(StatusText.colorName("CMY"))
                        && "Cyan".equals(StatusText.colorName("c"))
                        && "Magenta".equals(StatusText.colorName("m"))
                        && "Yellow".equals(StatusText.colorName("y"))
                        && "Color".equals(StatusText.colorName("triColor"))
                        && "Black".equals(StatusText.colorName("black")),
                StatusText.colorName("CMY"));
        check("couleur inconnue = cartouche, jamais le code",
                "Cartridge".equals(StatusText.colorName("XQZ9"))
                        && "Cartridge".equals(StatusText.colorName(null)),
                StatusText.colorName("XQZ9"));
        I18n.setLanguageForTest("es");
        check("es : negro y amarillo",
                "Negro".equals(StatusText.colorName("Noir"))
                        && "Amarillo".equals(StatusText.colorName("yellow")),
                StatusText.colorName("Noir"));

        I18n.setLanguageForTest("fr");
        check("etats de cartouche",
                StatusText.inkState("ok").equals(I18n.t("inkstate_ok"))
                        && StatusText.inkState("low").equals(I18n.t("ink_low"))
                        && StatusText.inkState("veryLow").equals(I18n.t("inkstate_very_low"))
                        && StatusText.inkState("empty").equals(I18n.t("inkstate_empty"))
                        && StatusText.inkState("missing").equals(I18n.t("inkstate_missing"))
                        && StatusText.inkState("nonGenuine")
                                .equals(I18n.t("inkstate_incompatible"))
                        && StatusText.inkState("expired").equals(I18n.t("inkstate_expired"))
                        && StatusText.inkState("refilled").equals(I18n.t("inkstate_used")),
                StatusText.inkState("veryLow"));
        check("cartouche : vide = rien a afficher, inconnu = Inconnu",
                StatusText.inkState("").isEmpty() && StatusText.inkState(null).isEmpty()
                        && StatusText.inkState("xyzzy42").equals(I18n.t("unknown")),
                StatusText.inkState("xyzzy42"));

        check("timeout", StatusText.error(new SocketTimeoutException("Read timed out"))
                .equals(I18n.t("err_timeout")), "");
        check("connexion refusee",
                StatusText.error(new ConnectException("Connection refused"))
                        .equals(I18n.t("err_connect_refused")), "");
        check("reseau injoignable",
                StatusText.error(new ConnectException("Network is unreachable"))
                        .equals(I18n.t("err_unreachable")), "");
        check("hote inconnu",
                StatusText.error(new UnknownHostException("imprimante"))
                        .equals(I18n.t("err_unknown_host")), "");
        check("SSL", StatusText.error(new SSLHandshakeException("handshake failure"))
                .equals(I18n.t("err_ssl")), "");
        check("connexion coupee",
                StatusText.error(new SocketException("Connection reset"))
                        .equals(I18n.t("err_reset")), "");
        check("cause enrobee retrouvee",
                StatusText.error(new Exception("scan", new SocketTimeoutException()))
                        .equals(I18n.t("err_timeout")), "");
        check("nos messages : scan refuse HTTP 503 = occupee",
                StatusText.error(new Exception(
                        "L'imprimante a refusé le scan (HTTP 503). Vérifie…"))
                        .equals(I18n.t("err_busy")),
                StatusText.error(new Exception("L'imprimante a refusé le scan (HTTP 503).")));
        check("nos messages : travail expire et delai depasse",
                StatusText.error(new Exception(
                        "Le travail de scan a expiré avant la récupération."))
                        .equals(I18n.t("err_expired"))
                        && StatusText.error(new Exception(
                                "Délai dépassé : le document n'est pas arrivé."))
                                .equals(I18n.t("err_timeout")), "");
        String generique = StatusText.error(new Exception("boum xyzzy42 en interne"));
        check("inconnue : message generique, aucune fuite technique",
                generique.equals(I18n.t("err_generic")) && !generique.contains("xyzzy")
                        && StatusText.error(null).equals(I18n.t("err_generic")),
                generique);
        I18n.setLanguageForTest("es");
        check("erreur traduite en espagnol",
                StatusText.error(new SocketTimeoutException()).contains("impresora"),
                StatusText.error(new SocketTimeoutException()));
    }

    // ------------------------------------------------------------------- pdf

    private interface Action {
        void run() throws Exception;
    }

    private static String erreurDe(Action a) {
        try {
            a.run();
            return "";
        } catch (Exception e) {
            return String.valueOf(e.getMessage());
        }
    }

    private static byte[] jpeg(int w, int h, boolean gris, Color couleur) throws Exception {
        BufferedImage img = new BufferedImage(w, h,
                gris ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(couleur);
        g.fillRect(w / 10, h / 10, w * 8 / 10, h / 5);
        g.setColor(Color.BLACK);
        for (int i = 0; i < 12; i++) g.fillRect(w / 10, h / 3 + i * h / 20, w * 7 / 10, 3);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(img, "jpg", out)) throw new Exception("pas d'encodeur JPEG");
        return out.toByteArray();
    }

    private static int indexOf(byte[] grand, byte[] petit) {
        outer:
        for (int i = 0; i + petit.length <= grand.length; i++) {
            for (int j = 0; j < petit.length; j++) {
                if (grand[i + j] != petit[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private static int occurrences(String text, String motif) {
        int n = 0;
        for (int i = text.indexOf(motif); i >= 0; i = text.indexOf(motif, i + 1)) n++;
        return n;
    }

    /** "" si la table xref pointe exactement sur chaque objet, sinon le souci. */
    private static String souciXref(String pdf) {
        int debut = pdf.lastIndexOf("startxref\n");
        if (debut < 0) return "pas de startxref";
        long annonce = Long.parseLong(
                pdf.substring(debut + 10, pdf.indexOf('\n', debut + 10)).trim());
        if (!pdf.startsWith("xref\n", (int) annonce)) return "startxref a cote : " + annonce;
        Matcher m = Pattern.compile("(\\d{10}) (\\d{5}) ([nf]) ").matcher(pdf);
        m.region((int) annonce, pdf.length());
        int objet = 0;
        while (m.find()) {
            long offset = Long.parseLong(m.group(1));
            if (objet == 0) {
                if (!"f".equals(m.group(3))) return "objet 0 pas libre";
            } else if (!pdf.startsWith(objet + " 0 obj", (int) offset)) {
                return "objet " + objet + " annonce a " + offset + " : "
                        + pdf.substring((int) offset, Math.min(pdf.length(), (int) offset + 16));
            }
            objet++;
        }
        return objet > 1 ? "" : "table xref vide";
    }

    private static void pdf() throws Exception {
        System.out.println("== PDF multi-pages, vrais JPEG ==");
        byte[] portrait = jpeg(620, 877, false, new Color(30, 90, 160));
        byte[] gris = jpeg(400, 400, true, Color.DARK_GRAY);
        byte[] paysage = jpeg(877, 620, false, new Color(170, 60, 40));

        check("jpegSize couleur", Arrays.equals(Pdf.jpegSize(portrait), new int[]{620, 877, 3}),
                Arrays.toString(Pdf.jpegSize(portrait)));
        check("jpegSize niveaux de gris",
                Arrays.equals(Pdf.jpegSize(gris), new int[]{400, 400, 1}),
                Arrays.toString(Pdf.jpegSize(gris)));
        check("jpegSize paysage",
                Arrays.equals(Pdf.jpegSize(paysage), new int[]{877, 620, 3}),
                Arrays.toString(Pdf.jpegSize(paysage)));
        check("jpegSize illisible = null, jamais de crash",
                Pdf.jpegSize(null) == null && Pdf.jpegSize(new byte[0]) == null
                        && Pdf.jpegSize("pas une image".getBytes(StandardCharsets.UTF_8)) == null
                        && Pdf.jpegSize(Arrays.copyOf(portrait, 10)) == null
                        && Pdf.jpegSize(new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10}) == null,
                "");

        // --- une page
        byte[] un = Pdf.fromJpegs(Arrays.asList(portrait));
        String t1 = new String(un, StandardCharsets.ISO_8859_1);
        check("1 page : en-tete, fin, Count",
                t1.startsWith("%PDF-1.4\n") && t1.trim().endsWith("%%EOF")
                        && t1.contains("/Count 1") && occurrences(t1, "/Type /Page /Parent") == 1,
                t1.substring(0, 120));
        check("1 page : A4 portrait, JPEG en DCTDecode couleur",
                t1.contains("/MediaBox [0 0 595.28 841.89]") && t1.contains("/DCTDecode")
                        && t1.contains("/DeviceRGB") && t1.contains("/Width 620 /Height 877")
                        && t1.contains("/Length " + portrait.length + " "),
                "");
        check("1 page : JPEG embarque octet pour octet, sans recompression",
                indexOf(un, portrait) > 0, indexOf(un, portrait));
        check("1 page : xref exacte", souciXref(t1).isEmpty(), souciXref(t1));

        // --- trois pages, gris + couleur + paysage
        byte[] trois = Pdf.fromJpegs(Arrays.asList(portrait, gris, paysage));
        String t3 = new String(trois, StandardCharsets.ISO_8859_1);
        check("3 pages : Count, pages et images",
                t3.contains("/Count 3") && occurrences(t3, "/Type /Page /Parent") == 3
                        && occurrences(t3, "/Subtype /Image") == 3
                        && t3.contains("/Kids [3 0 R 6 0 R 9 0 R]"),
                occurrences(t3, "/Subtype /Image"));
        check("3 pages : gris et couleur cohabitent",
                occurrences(t3, "/DeviceGray") == 1 && occurrences(t3, "/DeviceRGB") == 2, "");
        check("3 pages : la page paysage est en A4 paysage",
                occurrences(t3, "/MediaBox [0 0 841.89 595.28]") == 1
                        && occurrences(t3, "/MediaBox [0 0 595.28 841.89]") == 2, "");
        int a = indexOf(trois, portrait);
        int b = indexOf(trois, gris);
        int c = indexOf(trois, paysage);
        check("3 pages : les 3 JPEG tels quels, dans l'ordre",
                a > 0 && b > a && c > b, a + "/" + b + "/" + c);
        check("3 pages : xref exacte", souciXref(t3).isEmpty(), souciXref(t3));
        check("3 pages : taille = les scans + un peu de structure",
                trois.length > portrait.length + gris.length + paysage.length
                        && trois.length < portrait.length + gris.length + paysage.length + 4000,
                trois.length);

        // Proportions : chaque image dessinee garde le rapport de l'original,
        // tient dans la page et y est centree (le carre gris le prouve).
        Matcher cm = Pattern.compile("([0-9.]+) 0 0 ([0-9.]+) ([0-9.]+) ([0-9.]+) cm")
                .matcher(t3);
        int[][] tailles = {{620, 877}, {400, 400}, {877, 620}};
        List<String> deformations = new ArrayList<String>();
        int page = 0;
        while (cm.find() && page < 3) {
            double w = Double.parseDouble(cm.group(1));
            double h = Double.parseDouble(cm.group(2));
            double x = Double.parseDouble(cm.group(3));
            double y = Double.parseDouble(cm.group(4));
            double attendu = (double) tailles[page][0] / tailles[page][1];
            double pageW = page == 2 ? 841.89 : 595.28;
            double pageH = page == 2 ? 595.28 : 841.89;
            if (Math.abs(w / h - attendu) > 0.01) deformations.add("page " + page + " deformee");
            if (w > pageW + 0.1 || h > pageH + 0.1) deformations.add("page " + page + " deborde");
            if (Math.abs(x - (pageW - w) / 2) > 0.1 || Math.abs(y - (pageH - h) / 2) > 0.1) {
                deformations.add("page " + page + " pas centree");
            }
            if (Math.abs(w - pageW) > 0.1 && Math.abs(h - pageH) > 0.1) {
                deformations.add("page " + page + " pas ajustee a la page");
            }
            page++;
        }
        check("3 pages : ajustees, centrees, sans deformation",
                page == 3 && deformations.isEmpty(), deformations);

        final List<byte[]> vide = new ArrayList<byte[]>();
        check("liste vide refusee",
                !erreurDe(new Action() {
                    public void run() throws Exception { Pdf.fromJpegs(vide); }
                }).isEmpty(), "");
        final byte[] bon = portrait;
        String souci = erreurDe(new Action() {
            public void run() throws Exception {
                Pdf.fromJpegs(Arrays.asList(bon,
                        "pas un jpeg".getBytes(StandardCharsets.UTF_8)));
            }
        });
        check("page illisible refusee, en disant laquelle", souci.contains("page 2"), souci);

        // Un JPEG dont l'en-tete annonce 4 composants (CMYK) : refuse
        // proprement plutot qu'embarque avec des couleurs inversees.
        final byte[] cmyk = portrait.clone();
        for (int i = 0; i + 9 < cmyk.length; i++) {
            if ((cmyk[i] & 0xFF) == 0xFF && (cmyk[i + 1] & 0xFF) == 0xC0) {
                cmyk[i + 9] = 4;
                break;
            }
        }
        check("JPEG 4 composants refuse clairement",
                Pdf.jpegSize(cmyk)[2] == 4 && !erreurDe(new Action() {
                    public void run() throws Exception { Pdf.fromJpegs(Arrays.asList(cmyk)); }
                }).isEmpty(),
                Arrays.toString(Pdf.jpegSize(cmyk)));
    }
}
