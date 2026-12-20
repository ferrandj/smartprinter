package app.smartprinter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Contrôle pré-impression et suivi de job : la preuve, avant d'envoyer quoi
 * que ce soit, que l'app parle vraiment à l'imprimante et qu'elle répond.
 *
 * Pourquoi : l'app officielle échoue parfois en silence et gâche une page
 * arrêtée au milieu. Ici, pas de théâtre et pas de ping ICMP (peu fiable sur
 * Android, et un ping ne prouve pas que le service d'impression répond) :
 * la preuve, ce sont de vraies requêtes IPP Get-Printer-Attributes réussies
 * de suite, l'état IPP parsé, et les alertes/encre LEDM-CDM en second avis.
 *
 * Règles de sûreté, non négociables :
 *  - lecture seule : Get-Printer-Attributes, Get-Job-Attributes, GET
 *    LEDM/CDM. Aucune opération d'administration IPP (pause, reprise,
 *    purge, redémarrage), même si l'imprimante est en pause ;
 *  - cette classe n'envoie JAMAIS de Print-Job, donc aucun renvoi
 *    automatique n'est possible depuis le contrôle ou le suivi. Un job
 *    perdu de vue donne « inconnu », pas une seconde page ;
 *  - le vert est mérité, pas par défaut : tout ce qui est inconnu (état
 *    absent, encre inconnue, alerte non reconnue) vaut orange.
 *
 * Seuils exacts (voir aussi les champs ci-dessous) :
 *  ROUGE   injoignable (3 échecs avant le premier succès), impossible
 *          d'obtenir 3 réponses IPP propres de suite, 2 échecs ou plus
 *          après un premier succès, état « stopped », n'accepte pas les
 *          jobs, bourrage / plus de papier / capot ou porte ouverte /
 *          bac manquant / sortie pleine / en pause / hors ligne,
 *          cartouche vide (0 %) ou absente, alerte d'erreur LEDM/CDM.
 *  ORANGE  occupée ou file non vide, un échec isolé puis 3 réponses
 *          propres, réveil difficile, latence moyenne &gt; 1 500 ms ou
 *          pire réponse &gt; 3 000 ms, encre &le; 15 % ou inconnue, état ou
 *          « accepte les jobs » absent alors qu'IPP répond, alertes non
 *          bloquantes ou non reconnues, raison IPP en « -warning ».
 *  VERT    3 réponses IPP de suite sans échec, latence dans les seuils,
 *          au repos, accepte les jobs, file vide, aucune raison ni alerte
 *          gênante, encre connue au-dessus de 15 %.
 * La latence seule ne donne jamais rouge : une imprimante lente mais
 * régulière imprime, le Print-Job a 120 s devant lui.
 */
public final class Preflight {

    public static final int GREEN = 1, ORANGE = 2, RED = 3;

    /** Issues de {@link #watchJob}. */
    public static final int JOB_DONE = 0, JOB_STUCK = 1, JOB_ERROR = 2,
            JOB_UNKNOWN = 3, JOB_CANCELED = 4;

    public interface Progress {
        void on(String translatedMessage);
    }

    /** Une ligne visible du contrôle, déjà traduite et humaine. */
    public static final class Check {
        public String label = "";
        public String value = "";
        public int level = GREEN;

        public Check() {}

        Check(String label, String value, int level) {
            this.label = label == null ? "" : label;
            this.value = value == null ? "" : value;
            this.level = level;
        }
    }

    public static final class Result {
        public int level = RED;
        public List<Check> checks = new ArrayList<Check>();
        public boolean reachable = false;
        /** Latence moyenne des réponses IPP retenues, 0 si injoignable. */
        public long latencyMs = 0;
        /** Phrases traduites, jamais de code brut. */
        public List<String> blocking = new ArrayList<String>();
        public List<String> warnings = new ArrayList<String>();

        public boolean canPrint() {
            return level == GREEN || level == ORANGE;
        }
    }

    public static final class JobResult {
        public int outcome = JOB_UNKNOWN;
        public String message = "";
        public int jobId = -1;
    }

    // ---- Délais et seuils. Package-private et mutables pour que les tests
    // ---- contre la fausse imprimante ne durent ni 5 minutes ni 20 secondes.
    static int probeFirstTimeoutMs = 7000;   // premier appel : laisse le Wi-Fi se réveiller
    static int probeTimeoutMs = 4000;
    static long probePauseMs = 300;
    static long wakeSlowMs = 2500;           // 1re réponse plus lente = elle dormait
    static long latencyAvgOrangeMs = 1500;
    static long latencyWorstOrangeMs = 3000;
    static long infoTimeoutMs = 10000;       // plafond du fetch LEDM/CDM (10 requêtes)
    static int jobTimeoutMs = 5000;
    static long watchIntervalMs = 2500;
    static long watchMaxMs = 300000;         // 5 minutes de suivi au plus
    static long stoppedGraceMs = 30000;      // arrêté en continu avant de dire « bloqué »
    static long noProgressMs = 240000;       // ni changement d'état ni feuille pendant 4 min
    static long lostMs = 60000;              // plus aucune réponse pendant 1 min = inconnu
    static long fallbackIdleMs = 15000;      // sans job-id : jamais vue occupée = inconnu

    static final int PROBES_REQUIRED = 3;    // réponses propres de suite
    static final int INK_LOW_PERCENT = 15;

    private Preflight() {}

    // ============================================================== contrôle

    public static Result run(String ip, Progress progress) {
        Result r = new Result();
        say(progress, I18n.t("check_running"));

        Probe p = probe(ip, progress);
        if (p.attrs == null) {
            // Injoignable ou IPP muet : on s'arrête là. Inutile d'enchaîner
            // 10 requêtes LEDM/CDM vers une adresse qui ne répond pas, et
            // surtout pas de faux espoir si seul le serveur web répondait.
            r.reachable = false;
            r.checks.add(new Check(I18n.t("check_unreachable"), p.lastError, RED));
            addBlocking(r, I18n.t("check_unreachable"));
            r.level = RED;
            return r;
        }
        r.reachable = true;
        r.latencyMs = p.avgMs;

        // 1. Joignabilité + latence des réponses retenues.
        boolean slow = p.avgMs > latencyAvgOrangeMs || p.worstMs > latencyWorstOrangeMs;
        r.checks.add(new Check(I18n.t("check_reachable"),
                I18n.t("check_latency", Long.valueOf(p.avgMs)), slow ? ORANGE : GREEN));
        if (slow) addWarning(r, I18n.t("check_latency", Long.valueOf(p.worstMs)));

        // 2. Stabilité : c'est elle qui protège de la page arrêtée au milieu.
        int stability = (p.consecutive < PROBES_REQUIRED || p.failuresAfterFirst >= 2) ? RED
                : (p.failures() > 0 ? ORANGE : GREEN);
        r.checks.add(new Check(I18n.t("check_stability"),
                stability == GREEN
                        ? I18n.t("check_stable") + " · " + p.consecutive + "/" + PROBES_REQUIRED
                        : p.consecutive + "/" + PROBES_REQUIRED + " · " + I18n.t("check_unstable"),
                stability));
        if (stability == RED) addBlocking(r, I18n.t("check_unstable"));
        else if (stability == ORANGE) addWarning(r, I18n.t("check_unstable"));

        // 3. Veille : seulement si on a réellement dû la réveiller.
        if (p.woke) {
            // Pas check_sleeping ici : ce texte dit qu'elle dort encore.
            r.checks.add(new Check(I18n.t("check_awake"), "", GREEN));
        }

        Ipp.Attrs a = p.attrs;

        // 4. État IPP et file d'attente.
        Integer state = a.integer("printer-state");   // 3 repos, 4 occupée, 5 arrêtée
        Integer queued = a.integer("queued-job-count");
        if (state == null) {
            r.checks.add(new Check(I18n.t("check_state"), I18n.t("unknown"), ORANGE));
            addWarning(r, I18n.t("check_state") + " : " + I18n.t("unknown"));
        } else if (state.intValue() == 3) {
            r.checks.add(new Check(I18n.t("check_state"), StatusText.status("idle"), GREEN));
        } else if (state.intValue() == 4) {
            r.checks.add(new Check(I18n.t("check_state"), StatusText.status("processing"), ORANGE));
            addWarning(r, I18n.t("check_busy"));
        } else if (state.intValue() == 5) {
            r.checks.add(new Check(I18n.t("check_state"), StatusText.status("stopped"), RED));
            addBlocking(r, StatusText.status("stopped"));
        } else {
            r.checks.add(new Check(I18n.t("check_state"), I18n.t("unknown"), ORANGE));
            addWarning(r, I18n.t("check_state") + " : " + I18n.t("unknown"));
        }
        if (queued != null && queued.intValue() > 0) {
            r.checks.add(new Check(I18n.t("check_busy"), String.valueOf(queued.intValue()), ORANGE));
            addWarning(r, I18n.t("check_busy"));
        }

        // 5. Accepte-t-elle les jobs ? Absent n'est pas « oui ».
        Boolean accepting = a.bool("printer-is-accepting-jobs");
        if (accepting == null) {
            r.checks.add(new Check(I18n.t("check_accepting"), I18n.t("unknown"), ORANGE));
            addWarning(r, I18n.t("check_accepting") + " : " + I18n.t("unknown"));
        } else if (accepting.booleanValue()) {
            r.checks.add(new Check(I18n.t("check_accepting"), "", GREEN));
        } else {
            r.checks.add(new Check(I18n.t("check_not_accepting"), "", RED));
            addBlocking(r, I18n.t("check_not_accepting"));
        }

        // 6. Raisons IPP, triées papier / encre / reste. L'encre attend le
        //    second avis LEDM avant d'être jugée, le reste est visible tel quel.
        List<String> mediaReasons = new ArrayList<String>();
        List<String> inkReasons = new ArrayList<String>();
        List<String> otherReasons = new ArrayList<String>();
        for (String raw : a.strings("printer-state-reasons")) {
            if (reasonLevel(raw) == 0) continue;
            int cat = reasonCategory(raw);
            if (cat == CAT_MEDIA) mediaReasons.add(raw);
            else if (cat == CAT_INK) inkReasons.add(raw);
            else otherReasons.add(raw);
        }
        if (mediaReasons.isEmpty()) {
            r.checks.add(new Check(I18n.t("check_paper_ok"), "", GREEN));
        } else {
            for (String raw : mediaReasons) addReasonCheck(r, raw);
        }
        for (String raw : otherReasons) addReasonCheck(r, raw);

        // 7. Second avis LEDM/CDM, borné dans le temps. Sauté si IPP est déjà
        //    instable au point du rouge : 10 requêtes de plus vers une
        //    imprimante qui décroche ne feraient qu'attendre l'utilisateur.
        PrinterApi.Info info = stability == RED ? null : fetchBounded(ip);
        if (info != null) {
            for (String alert : info.alerts) {
                int lvl = alertLevel(alert);
                if (lvl == 0) continue;
                String phrase = translatedAlert(alert);
                if (r.blocking.contains(phrase) || r.warnings.contains(phrase)) continue;
                r.checks.add(new Check(phrase, "", lvl));
                if (lvl == RED) addBlocking(r, phrase); else addWarning(r, phrase);
            }
            // L'état LEDM ne sert que si IPP n'a pas donné le sien : IPP est
            // l'autorité pour imprimer, un état web périmé ne doit pas
            // contredire 3 réponses IPP fraîches.
            if (state == null && info.status != null && !info.status.trim().isEmpty()) {
                int kind = StatusText.statusKind(info.status);
                if (kind == 4) {
                    String phrase = StatusText.status(info.status);
                    r.checks.add(new Check(I18n.t("check_state"), phrase, RED));
                    addBlocking(r, phrase);
                } else if (kind == 2 || kind == 3) {
                    String phrase = StatusText.status(info.status);
                    r.checks.add(new Check(I18n.t("check_state"), phrase, ORANGE));
                    addWarning(r, phrase);
                }
            }
        }

        // 8. Encre : niveaux IPP et LEDM, le plus mauvais gagne.
        checkInk(r, a, info, inkReasons);

        if (r.blocking.isEmpty()) {
            r.checks.add(new Check(I18n.t("check_no_blocking"), "", GREEN));
        }
        r.level = aggregate(r);
        return r;
    }

    private static int aggregate(Result r) {
        int lvl = GREEN;
        for (Check c : r.checks) lvl = Math.max(lvl, c.level);
        if (!r.warnings.isEmpty()) lvl = Math.max(lvl, ORANGE);
        if (!r.blocking.isEmpty()) lvl = RED;
        return lvl;
    }

    private static void addBlocking(Result r, String phrase) {
        if (phrase == null || phrase.trim().isEmpty()) phrase = I18n.t("unknown");
        r.warnings.remove(phrase);
        if (!r.blocking.contains(phrase)) r.blocking.add(phrase);
    }

    private static void addWarning(Result r, String phrase) {
        if (phrase == null || phrase.trim().isEmpty()) phrase = I18n.t("unknown");
        if (!r.blocking.contains(phrase) && !r.warnings.contains(phrase)) r.warnings.add(phrase);
    }

    private static void addReasonCheck(Result r, String rawReason) {
        int lvl = reasonLevel(rawReason);
        if (lvl == 0) return;
        String phrase = translatedAlert(stripSeverity(rawReason));
        r.checks.add(new Check(phrase, "", lvl));
        if (lvl == RED) addBlocking(r, phrase); else addWarning(r, phrase);
    }

    private static String translatedAlert(String raw) {
        String s = StatusText.alert(raw);
        return (s == null || s.trim().isEmpty()) ? I18n.t("unknown") : s;
    }

    // ------------------------------------------------------------ sondes IPP

    private static final class Probe {
        Ipp.Attrs attrs = null;      // dernière réponse propre, la plus fraîche
        int consecutive = 0;
        int failuresBeforeFirst = 0;
        int failuresAfterFirst = 0;
        boolean woke = false;
        long avgMs = 0;
        long worstMs = 0;
        String lastError = "";

        int failures() {
            return failuresBeforeFirst + failuresAfterFirst;
        }
    }

    /**
     * Jusqu'à 3 réponses IPP propres de suite. Une « réponse propre », c'est
     * HTTP 2xx + statut IPP de la famille successful + en-tête IPP lisible :
     * un serveur web qui répond 404 ou du HTML ne compte pas.
     *
     * Veille : le premier appel a 7 s. S'il échoue, on réessaie (3 tentatives
     * avant de déclarer l'imprimante injoignable) ; s'il répond lentement
     * (&gt; 2,5 s), elle dormait, cette réponse ne compte pas dans les 3 et
     * on revérifie qu'elle répond franchement, éveillée. Réveiller se fait
     * par ces requêtes de lecture elles-mêmes, jamais par une opération
     * d'administration. Un échec après un succès remet le compteur à zéro :
     * c'est exactement l'instabilité qui arrête une page au milieu.
     */
    private static Probe probe(String ip, Progress progress) {
        Probe p = new Probe();
        List<Long> streak = new ArrayList<Long>();
        List<Long> all = new ArrayList<Long>();
        boolean firstSuccess = false;
        boolean saidWaking = false;
        boolean saidAwake = false;
        int attempts = 0;
        while (p.consecutive < PROBES_REQUIRED && attempts < 9) {
            if (attempts > 0 && !sleep(probePauseMs)) break;
            int timeout = attempts == 0 ? probeFirstTimeoutMs : probeTimeoutMs;
            attempts++;
            long t0 = System.currentTimeMillis();
            Ipp.Attrs attrs = null;
            try {
                Net.Resp resp = Ipp.getPrinterAttributes(ip, timeout);
                Ipp.Attrs parsed = Ipp.parse(resp.body);
                if (resp.ok() && Ipp.isSuccess(parsed.status)) {
                    attrs = parsed;
                } else {
                    p.lastError = I18n.t("check_unreachable");
                }
            } catch (Exception e) {
                p.lastError = StatusText.error(e);
            }
            long ms = System.currentTimeMillis() - t0;

            if (attrs == null) {
                if (!firstSuccess) {
                    p.failuresBeforeFirst++;
                    if (p.failuresBeforeFirst >= 3) break;
                    if (!saidWaking) {
                        saidWaking = true;
                        say(progress, I18n.t("check_waking"));
                    }
                } else {
                    p.failuresAfterFirst++;
                    p.consecutive = 0;
                    streak.clear();
                    if (p.failuresAfterFirst >= 2) break;
                }
                continue;
            }

            p.attrs = attrs;
            if (!firstSuccess) {
                firstSuccess = true;
                if (p.failuresBeforeFirst > 0) p.woke = true;
                if (ms > wakeSlowMs) {
                    // Elle dormait : cette réponse lente l'a réveillée, elle
                    // ne prouve rien sur la suite. On recompte à partir de là.
                    p.woke = true;
                    if (!saidWaking) {
                        saidWaking = true;
                        say(progress, I18n.t("check_waking"));
                    }
                    continue;
                }
            }
            if (p.woke && !saidAwake) {
                saidAwake = true;
                say(progress, I18n.t("check_awake"));
            }
            p.consecutive++;
            streak.add(Long.valueOf(ms));
            all.add(Long.valueOf(ms));
        }
        List<Long> kept = streak.size() == PROBES_REQUIRED ? streak : all;
        if (!kept.isEmpty()) {
            long sum = 0;
            for (Long v : kept) {
                sum += v.longValue();
                p.worstMs = Math.max(p.worstMs, v.longValue());
            }
            p.avgMs = sum / kept.size();
        }
        return p;
    }

    /**
     * PrinterApi.fetch fait 10 requêtes à 8 s de délai chacune : si le HTTPS
     * CDM est avalé en silence, ça peut durer très longtemps alors qu'IPP a
     * déjà répondu trois fois. On le borne donc à infoTimeoutMs. Au-delà, on
     * rend null et le contrôle se juge sur IPP seul — LEDM absent ou lent ne
     * passe jamais rouge à lui tout seul. Le fil abandonné est en lecture
     * seule et démon : il finit ses GET en arrière-plan, sans effet.
     */
    private static PrinterApi.Info fetchBounded(final String ip) {
        final PrinterApi.Info[] box = new PrinterApi.Info[1];
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    box[0] = PrinterApi.fetch(ip);
                } catch (Throwable ignored) {
                    // Second avis seulement : son échec ne juge rien.
                }
            }
        }, "smartprinter-preflight-info");
        t.setDaemon(true);
        t.start();
        try {
            t.join(infoTimeoutMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return t.isAlive() ? null : box[0];
    }

    // ------------------------------------------------- raisons IPP et alertes

    static final int CAT_MEDIA = 1, CAT_INK = 2, CAT_OTHER = 3;

    /** « media-empty-error » -> « media-empty » (RFC 8011, suffixe de gravité). */
    static String stripSeverity(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (s.endsWith("-error")) return s.substring(0, s.length() - 6);
        if (s.endsWith("-warning")) return s.substring(0, s.length() - 8);
        if (s.endsWith("-report")) return s.substring(0, s.length() - 7);
        return s;
    }

    /**
     * 0 bénin, ORANGE, RED pour une raison printer-state-reasons.
     * Le suffixe de gravité de l'imprimante est respecté : « -warning »
     * plafonne à orange (un bac photo vide en warning ne doit pas interdire
     * d'imprimer en A4), « -error » vaut rouge. Une raison inconnue vaut
     * orange, jamais rien : l'imprimante signale quelque chose qu'on ne sait
     * pas nommer, le dire est plus honnête que l'ignorer.
     */
    static int reasonLevel(String raw) {
        if (raw == null) return 0;
        String full = raw.trim().toLowerCase(Locale.ROOT);
        String s = stripSeverity(full);
        if (s.isEmpty() || s.equals("none") || s.equals("power-save") || s.equals("powersave")
                || s.equals("sleep") || s.equals("sleeping") || s.equals("idle")
                || s.equals("ready")) {
            // La veille est jugée par les sondes, pas par ce mot : si elle a
            // répondu 3 fois franchement, elle est éveillée.
            return 0;
        }
        if (full.endsWith("-warning")) return ORANGE;
        if (full.endsWith("-error")) return RED;
        if (is(s, "media-low", "toner-low", "marker-supply-low", "ink-low", "developer-low",
                "marker-waste-almost-full", "output-area-almost-full", "opc-near-eol",
                "fuser-under-temp", "warmup", "warming-up", "initializing", "cleaning",
                "maintenance", "calibrating", "connecting-to-device", "timed-out",
                "stopping", "incomplete", "other", "cartridge-expired", "supply-expired")) {
            return ORANGE;
        }
        if (is(s, "media-empty", "media-needed", "media-jam", "paper-jam", "door-open",
                "cover-open", "interlock-open", "toner-empty", "ink-empty",
                "marker-supply-empty", "marker-supply-missing", "marker-waste-full",
                "developer-empty", "input-tray-missing", "output-tray-missing",
                "output-area-full", "spool-area-full", "fuser-over-temp", "opc-life-over",
                "offline", "shutdown", "paused", "moving-to-paused", "stopped-partly",
                "interpreter-resource-unavailable", "cartridge-missing",
                "printhead-missing", "supply-missing")) {
            return RED;
        }
        if (s.contains("almost") || s.contains("near") || s.contains("low")
                || s.contains("warm") || s.contains("clean") || s.contains("maintenance")
                || s.contains("calibrat") || s.contains("initializ")
                || s.contains("connecting") || s.contains("expired")) {
            return ORANGE;
        }
        if (s.contains("jam") || s.contains("empty") || s.contains("missing")
                || s.contains("open") || s.contains("full") || s.contains("offline")
                || s.contains("paused") || s.contains("stopped") || s.contains("shutdown")
                || s.contains("blocked") || s.contains("failure") || s.contains("error")) {
            return RED;
        }
        return ORANGE;
    }

    static int reasonCategory(String raw) {
        String s = stripSeverity(raw);
        if (s.contains("marker") || s.contains("toner") || s.contains("ink")
                || s.contains("cartridge") || s.contains("developer") || s.contains("opc")
                || s.contains("supply") || s.contains("printhead")) {
            return CAT_INK;
        }
        if (s.contains("media") || s.contains("paper") || s.contains("jam")
                || s.contains("tray") || s.contains("output")) {
            return CAT_MEDIA;
        }
        return CAT_OTHER;
    }

    private static boolean is(String s, String... values) {
        for (String v : values) if (s.equals(v)) return true;
        return false;
    }

    /**
     * Alerte LEDM/CDM (« jamInPrinter error … », identifiant + gravité +
     * description). Les cas d'impression évidents sont reconnus ici, mots
     * collés ou non ; le reste passe par StatusText.statusKind. Une alerte
     * présente mais non reconnue vaut orange.
     */
    static int alertLevel(String alert) {
        if (alert == null || alert.trim().isEmpty()) return 0;
        String n = alert.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (n.isEmpty() || n.equals("none") || n.equals("ok") || n.equals("ready")) return 0;
        boolean paper = n.contains("paper") || n.contains("media");
        boolean supply = n.contains("cartridge") || n.contains("printhead")
                || n.contains("supply") || n.contains("toner") || n.contains("ink");
        if (n.contains("jam")
                || (paper && (n.contains("empty") || n.contains("out") || n.contains("missing")
                        || n.contains("needed") || n.contains("nopaper")))
                || ((n.contains("door") || n.contains("cover") || n.contains("lid"))
                        && n.contains("open"))
                || (supply && (n.contains("missing") || n.contains("empty")
                        || n.contains("notinstalled") || n.contains("absent")
                        || n.contains("failure")))
                || n.contains("traymissing") || n.contains("outputfull")
                || n.contains("offline") || n.contains("paused")) {
            return RED;
        }
        if (n.contains("almost") || n.contains("near") || n.contains("expired")
                || ((supply || paper) && n.contains("low"))) {
            return ORANGE;
        }
        int kind = StatusText.statusKind(alert);
        if (kind == 4) return RED;
        if (kind == 1) return 0;
        return ORANGE;   // 0 inconnu, 2 occupé, 3 avertissement
    }

    // ------------------------------------------------------------------ encre

    private static void checkInk(Result r, Ipp.Attrs a, PrinterApi.Info info,
                                 List<String> inkReasons) {
        int level = GREEN;
        String reasonPhrase = "";
        for (String raw : inkReasons) {
            int lvl = reasonLevel(raw);
            if (lvl > level) {
                level = lvl;
                reasonPhrase = translatedAlert(stripSeverity(raw));
            } else if (reasonPhrase.isEmpty() && lvl > 0) {
                reasonPhrase = translatedAlert(stripSeverity(raw));
            }
        }

        int worst = -1;
        String display = "";

        // LEDM/CDM d'abord pour l'affichage (étiquettes humaines), IPP ensuite.
        if (info != null && !info.inks.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (PrinterApi.Ink ink : info.inks) {
                level = Math.max(level, inkStateLevel(ink.state));
                if (ink.percent >= 0) {
                    worst = worst < 0 ? ink.percent : Math.min(worst, ink.percent);
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append(StatusText.colorName(ink.label)).append(' ').append(ink.percent).append(" %");
                }
            }
            display = sb.toString();
        }

        List<Integer> levels = a.integers("marker-levels");
        List<String> names = a.strings("marker-names");
        if (names.isEmpty()) names = a.strings("marker-colors");
        List<String> types = a.strings("marker-types");
        StringBuilder ippDisplay = new StringBuilder();
        for (int i = 0; i < levels.size(); i++) {
            // Un réservoir de déchets à 0 n'est pas une cartouche vide.
            if (i < types.size() && types.get(i).toLowerCase(Locale.ROOT).contains("waste")) continue;
            int v = levels.get(i).intValue();
            if (v < 0) continue;   // -1/-2/-3 : inconnu, pas zéro
            worst = worst < 0 ? v : Math.min(worst, v);
            if (ippDisplay.length() > 0) ippDisplay.append(" · ");
            if (i < names.size() && !names.get(i).trim().isEmpty()) {
                ippDisplay.append(StatusText.colorName(names.get(i).trim())).append(' ');
            }
            ippDisplay.append(v).append(" %");
        }
        if (display.isEmpty()) display = ippDisplay.toString();

        if (worst == 0) level = RED;
        else if (worst > 0 && worst <= INK_LOW_PERCENT) level = Math.max(level, ORANGE);
        else if (worst < 0 && inkReasons.isEmpty()) level = Math.max(level, ORANGE);

        String phrase;
        if (level == RED) {
            phrase = reasonPhrase.isEmpty() ? translatedAlert("marker-supply-empty") : reasonPhrase;
            addBlocking(r, phrase);
        } else if (worst < 0 && inkReasons.isEmpty()) {
            phrase = I18n.t("unknown");
            addWarning(r, I18n.t("ink_title") + " : " + I18n.t("unknown"));
        } else if (level == ORANGE) {
            phrase = I18n.t("check_ink_low");
            addWarning(r, reasonPhrase.isEmpty() ? phrase : reasonPhrase);
        } else {
            phrase = I18n.t("check_ink_ok");
        }
        // check_ink_ok / check_ink_low sont déjà des phrases complètes.
        if (worst < 0 && inkReasons.isEmpty() && level != RED) {
            r.checks.add(new Check(I18n.t("ink_title"), phrase, level));
        } else {
            r.checks.add(new Check(phrase, display, level));
        }
    }

    private static int inkStateLevel(String state) {
        if (state == null) return GREEN;
        String n = state.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        if (n.contains("empty") || n.contains("missing") || n.contains("notinstalled")
                || n.contains("absent") || n.contains("failure") || n.contains("damaged")) {
            return RED;
        }
        if (n.contains("low") || n.contains("expired") || n.contains("near")) return ORANGE;
        return GREEN;   // « ok », « installed », inconnu : le pourcentage jugera
    }

    // ============================================================ suivi de job

    /** job-id d'une réponse Print-Job, -1 si l'imprimante n'en donne pas. */
    public static int jobIdFrom(byte[] ippResponse) {
        Integer id = Ipp.parse(ippResponse).integer("job-id");
        return (id == null || id.intValue() <= 0) ? -1 : id.intValue();
    }

    /**
     * Suit un job déjà envoyé, en lecture seule, sans jamais rien renvoyer.
     * Sondage toutes les 2,5 s, 5 minutes au plus. Connexion perdue plus
     * d'une minute : « inconnu », pas « échec » — une fois le document reçu,
     * l'imprimante finit souvent sa page sans le Wi-Fi, et conclure à tort
     * pousserait à réimprimer une page déjà sortie.
     */
    public static JobResult watchJob(String ip, int jobId, Progress progress) {
        return jobId > 0 ? watchKnownJob(ip, jobId, progress)
                : watchPrinterOnly(ip, progress);
    }

    private static JobResult watchKnownJob(String ip, int jobId, Progress progress) {
        long start = System.currentTimeMillis();
        long lastAnswer = start;
        long lastProgress = start;
        long stoppedSince = 0;
        int lastState = -1;
        int lastSheets = -1;
        boolean seenPrinting = false;

        while (true) {
            Ipp.Attrs a = null;
            boolean notFound = false;
            boolean refused = false;
            try {
                Net.Resp resp = Ipp.getJobAttributes(ip, jobId, jobTimeoutMs);
                Ipp.Attrs parsed = Ipp.parse(resp.body);
                if (resp.ok() && Ipp.isSuccess(parsed.status)) a = parsed;
                else if (parsed.status == 0x0406) notFound = true;
                else if (parsed.status == 0x0501 || parsed.status == 0x0400
                        || parsed.status == 0x0401 || parsed.status == 0x0403) refused = true;
            } catch (Exception ignored) {
                // Compté comme silence, jugé par lostMs ci-dessous.
            }
            long now = System.currentTimeMillis();

            if (refused) {
                // Firmware qui ne veut pas de Get-Job-Attributes (opération non
                // prise en charge, requête refusée) : on suit l'imprimante
                // plutôt que d'attendre une minute de silence pour rien.
                JobResult r = watchPrinterOnly(ip, progress);
                r.jobId = jobId;
                return r;
            }
            if (notFound) {
                // Beaucoup d'imprimantes purgent un job dès qu'il est fini :
                // disparu après avoir été vu en impression + imprimante au
                // repos = terminé. Disparu sans avoir jamais été vu = inconnu.
                Integer ps = printerState(ip);
                if (ps != null && ps.intValue() == 5) return job(JOB_STUCK, jobId);
                if (seenPrinting && ps != null && ps.intValue() == 3) return job(JOB_DONE, jobId);
                return job(JOB_UNKNOWN, jobId);
            }

            Integer state = a == null ? null : a.integer("job-state");
            if (a != null) lastAnswer = now;
            if (state != null) {
                int s = state.intValue();   // 3 attente 4 retenu 5 impression 6 arrêté 7 annulé 8 abandonné 9 terminé
                if (s == 5 || s == 6) seenPrinting = true;
                Integer sheets = a.integer("job-media-sheets-completed");
                if (sheets == null) sheets = a.integer("job-impressions-completed");
                if (sheets != null && sheets.intValue() > lastSheets) {
                    lastSheets = sheets.intValue();
                    if (lastSheets > 0) seenPrinting = true;
                    lastProgress = now;
                }
                if (s != lastState) {
                    lastState = s;
                    lastProgress = now;
                    stoppedSince = s == 6 ? now : 0;
                    if (s == 3 || s == 4) say(progress, I18n.t("print_job_waiting"));
                    else if (s == 5) say(progress, I18n.t("print_job_printing"));
                    else if (s == 6) say(progress, StatusText.status("stopped"));
                }
                if (s == 9) {
                    for (String reason : a.strings("job-state-reasons")) {
                        if (reason.toLowerCase(Locale.ROOT).contains("with-errors")) {
                            return job(JOB_ERROR, jobId);
                        }
                    }
                    return job(JOB_DONE, jobId);
                }
                if (s == 7) return job(JOB_CANCELED, jobId);
                if (s == 8) return job(JOB_ERROR, jobId);
                if (s == 6 && stoppedSince > 0 && now - stoppedSince >= stoppedGraceMs) {
                    return job(JOB_STUCK, jobId);
                }
                // Figé : ni changement d'état ni feuille de plus. Le seuil est
                // large (4 min) parce qu'une photo A4 en qualité maximale peut
                // légitimement prendre des minutes sans rien rapporter.
                if ((s == 3 || s == 4 || s == 5) && now - lastProgress >= noProgressMs) {
                    return job(JOB_STUCK, jobId);
                }
            } else if (now - lastAnswer >= lostMs) {
                return job(JOB_UNKNOWN, jobId);
            }

            if (System.currentTimeMillis() - start >= watchMaxMs) {
                // Toujours en cours au plafond, mais ça avançait : inconnu,
                // pas bloqué. L'utilisateur regarde l'imprimante.
                return job(JOB_UNKNOWN, jobId);
            }
            if (!sleep(watchIntervalMs)) return job(JOB_UNKNOWN, jobId);
        }
    }

    /**
     * Repli sans job-id : on ne peut observer que l'imprimante. Vue occupée
     * puis revenue au repos = probablement terminé ; jamais vue occupée au
     * bout de 15 s = inconnu (déjà fini avant le premier sondage, ou job
     * perdu — impossible de trancher, et surtout pas de renvoi).
     */
    private static JobResult watchPrinterOnly(String ip, Progress progress) {
        long start = System.currentTimeMillis();
        long lastAnswer = start;
        long busySince = 0;
        long stoppedSince = 0;
        boolean seenBusy = false;

        while (true) {
            Ipp.Attrs a = null;
            try {
                Net.Resp resp = Ipp.getPrinterAttributes(ip, jobTimeoutMs);
                Ipp.Attrs parsed = Ipp.parse(resp.body);
                if (resp.ok() && Ipp.isSuccess(parsed.status)) a = parsed;
            } catch (Exception ignored) {
                // Silence, jugé par lostMs.
            }
            long now = System.currentTimeMillis();
            if (a != null) {
                lastAnswer = now;
                Integer state = a.integer("printer-state");
                Integer queued = a.integer("queued-job-count");
                boolean busy = (state != null && state.intValue() == 4)
                        || (queued != null && queued.intValue() > 0);
                if (state != null && state.intValue() == 5) {
                    if (stoppedSince == 0) {
                        stoppedSince = now;
                        say(progress, StatusText.status("stopped"));
                    }
                    if (now - stoppedSince >= stoppedGraceMs) return job(JOB_STUCK, -1);
                } else if (busy) {
                    stoppedSince = 0;
                    if (!seenBusy) {
                        seenBusy = true;
                        busySince = now;
                        say(progress, I18n.t("print_job_printing"));
                    }
                    if (now - busySince >= noProgressMs) return job(JOB_STUCK, -1);
                } else if (state != null && state.intValue() == 3) {
                    stoppedSince = 0;
                    if (seenBusy) return job(JOB_DONE, -1);
                    if (now - start >= fallbackIdleMs) return job(JOB_UNKNOWN, -1);
                }
            } else if (now - lastAnswer >= lostMs) {
                return job(JOB_UNKNOWN, -1);
            }

            if (System.currentTimeMillis() - start >= watchMaxMs) return job(JOB_UNKNOWN, -1);
            if (!sleep(watchIntervalMs)) return job(JOB_UNKNOWN, -1);
        }
    }

    private static Integer printerState(String ip) {
        try {
            Net.Resp resp = Ipp.getPrinterAttributes(ip, jobTimeoutMs);
            Ipp.Attrs a = Ipp.parse(resp.body);
            return (resp.ok() && Ipp.isSuccess(a.status)) ? a.integer("printer-state") : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static JobResult job(int outcome, int jobId) {
        JobResult r = new JobResult();
        r.outcome = outcome;
        r.jobId = jobId;
        String key = outcome == JOB_DONE ? "print_job_done"
                : outcome == JOB_STUCK ? "print_job_stuck"
                : outcome == JOB_ERROR ? "print_job_error"
                : outcome == JOB_CANCELED ? "print_job_canceled"
                : "print_job_unknown";
        r.message = I18n.t(key);
        if (outcome == JOB_STUCK || outcome == JOB_ERROR || outcome == JOB_UNKNOWN) {
            r.message = r.message + " " + I18n.t("print_no_resend_note");
        }
        return r;
    }

    // ------------------------------------------------------------------ divers

    private static void say(Progress progress, String message) {
        if (progress == null || message == null) return;
        try {
            progress.on(message);
        } catch (RuntimeException ignored) {
            // Un affichage qui trébuche ne doit pas faire échouer le contrôle.
        }
    }

    private static boolean sleep(long ms) {
        if (ms <= 0) return true;
        try {
            Thread.sleep(ms);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
