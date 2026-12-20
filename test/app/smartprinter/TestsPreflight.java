package app.smartprinter;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

/**
 * Tests du contrôle pré-impression et du suivi de job, contre une fausse
 * imprimante en mémoire à scénario (Net.Transport) : réponses IPP binaires
 * construites ici, aucun socket, aucune vraie imprimante, valeurs inventées.
 *
 * On juge les verdicts (vert/orange/rouge), les issues de job et les
 * compteurs de requêtes, pas le libellé exact des traductions : les textes
 * peuvent évoluer sans casser ces tests. Deux exceptions volontaires, qui
 * sont des règles du produit : aucun code brut (« media-jam ») ne doit
 * ressortir vers l'utilisateur, et le suivi ne doit jamais émettre de
 * Print-Job.
 *
 * Branchement : {@link #run()} rend le nombre d'échecs (0 = tout va bien) et
 * affiche un total clair ; {@link #main} sort en erreur si ce nombre n'est
 * pas nul. Les délais de Preflight sont raccourcis ici puis restaurés.
 */
public class TestsPreflight {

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

    public static void main(String[] args) {
        int echecs = run();
        if (echecs > 0) System.exit(1);
    }

    /** @return nombre d'échecs, 0 si tout passe. */
    public static int run() {
        passed = 0;
        failed = 0;
        I18n.setLanguageForTest("fr");
        try {
            parser();
            controle();
            suivi();
        } catch (Exception e) {
            failed++;
            System.out.println("  ECHEC exception inattendue -> " + e);
            e.printStackTrace(System.out);
        } finally {
            Net.testTransport = null;
            I18n.setLanguageForTest(null);
            delaisReels();
        }
        System.out.println("TestsPreflight : " + passed + " réussis, " + failed + " échoués"
                + " (total " + (passed + failed) + ")");
        return failed;
    }

    // ------------------------------------------------------------- délais

    private static void delaisReels() {
        Preflight.probeFirstTimeoutMs = 7000;
        Preflight.probeTimeoutMs = 4000;
        Preflight.probePauseMs = 300;
        Preflight.wakeSlowMs = 2500;
        Preflight.latencyAvgOrangeMs = 1500;
        Preflight.latencyWorstOrangeMs = 3000;
        Preflight.infoTimeoutMs = 10000;
        Preflight.jobTimeoutMs = 5000;
        Preflight.watchIntervalMs = 2500;
        Preflight.watchMaxMs = 300000;
        Preflight.stoppedGraceMs = 30000;
        Preflight.noProgressMs = 240000;
        Preflight.lostMs = 60000;
        Preflight.fallbackIdleMs = 15000;
    }

    /** Mêmes rapports qu'en vrai, en millisecondes plutôt qu'en minutes. */
    private static void delaisRapides() {
        delaisReels();
        Preflight.probePauseMs = 1;
        Preflight.infoTimeoutMs = 3000;
        Preflight.watchIntervalMs = 15;
        Preflight.watchMaxMs = 8000;
        Preflight.stoppedGraceMs = 120;
        Preflight.noProgressMs = 400;
        Preflight.lostMs = 200;
        Preflight.fallbackIdleMs = 150;
    }

    private static Fake branche() {
        delaisRapides();
        Fake f = new Fake();
        Net.testTransport = f;
        return f;
    }

    private static final List<String> progress = new ArrayList<String>();
    private static final Preflight.Progress COLLECT = new Preflight.Progress() {
        public void on(String message) {
            progress.add(message);
        }
    };

    private static Preflight.Result controle(Fake f) {
        progress.clear();
        return Preflight.run("192.0.2.10", COLLECT);
    }

    private static String texte(Preflight.Result r) {
        StringBuilder sb = new StringBuilder();
        for (Preflight.Check c : r.checks) sb.append(c.label).append(' ').append(c.value).append('\n');
        for (String s : r.blocking) sb.append(s).append('\n');
        for (String s : r.warnings) sb.append(s).append('\n');
        return sb.toString();
    }

    private static String verdict(Preflight.Result r) {
        return "niveau=" + r.level + " blocages=" + r.blocking + " avertissements=" + r.warnings;
    }

    // ============================================================== parseur

    private static void parser() throws Exception {
        System.out.println("== Parseur IPP structuré ==");
        Fake f = new Fake();
        f.reasons = Arrays.asList("media-low", "toner-low-warning");
        Ipp.Attrs a = Ipp.parse(f.printerResponse());
        check("statut succès", a.status == 0 && a.wellFormed, a.status + "/" + a.wellFormed);
        check("printer-state enum", a.integer("printer-state", -1) == 3, a.integer("printer-state"));
        check("raisons multiples gardées dans l'ordre",
                a.strings("printer-state-reasons").equals(f.reasons), a.strings("printer-state-reasons"));
        check("boolean vrai", Boolean.TRUE.equals(a.bool("printer-is-accepting-jobs")),
                a.bool("printer-is-accepting-jobs"));
        check("collection traversée sans désaligner la suite",
                a.integer("queued-job-count", -1) == 0 && !a.has("x-dimension")
                        && !a.has("media-col-ready"),
                a.integer("queued-job-count") + " " + a.map.keySet());
        check("attribut non supporté = absent, pas zéro",
                !a.has("cups-version") && a.integer("cups-version") == null, a.map.keySet());
        check("marker-levels multiples",
                a.integers("marker-levels").equals(Arrays.asList(64, 31)), a.integers("marker-levels"));
        check("absent != faux", a.bool("rien-du-tout") == null && a.integer("rien-du-tout") == null, "");

        byte[] complet = f.printerResponse();
        byte[] tronque = Arrays.copyOf(complet, complet.length - 12);
        Ipp.Attrs t = Ipp.parse(tronque);
        check("réponse tronquée : lue en partie, pas inventée",
                !t.wellFormed && t.integer("printer-state", -1) == 3, t.wellFormed);
        check("réponse vide", Ipp.parse(new byte[0]).status == -1 && !Ipp.parse(null).wellFormed, "");
        check("job-id absent = -1", Preflight.jobIdFrom(complet) == -1
                && Preflight.jobIdFrom(new byte[0]) == -1, "");

        check("gravité IPP : -warning plafonne à orange",
                Preflight.reasonLevel("media-empty-warning") == Preflight.ORANGE
                        && Preflight.reasonLevel("media-empty") == Preflight.RED
                        && Preflight.reasonLevel("media-empty-error") == Preflight.RED, "");
        check("veille et none sont bénins, inconnu vaut orange",
                Preflight.reasonLevel("none") == 0 && Preflight.reasonLevel("power-save") == 0
                        && Preflight.reasonLevel("flux-degraded") == Preflight.ORANGE, "");
    }

    // ============================================================== contrôle

    private static void controle() throws Exception {
        System.out.println("== Contrôle pré-impression : vert ==");
        Fake f = branche();
        Preflight.Result r = controle(f);
        check("prête -> vert", r.level == Preflight.GREEN && r.canPrint(), verdict(r));
        check("3 réponses IPP de suite, pas une de plus", f.printerCalls == 3, f.printerCalls);
        check("lecture seule : que du Get-Printer-Attributes",
                f.ops.equals(Arrays.asList(0x000B, 0x000B, 0x000B)), f.ops);
        check("aucun blocage ni avertissement", r.blocking.isEmpty() && r.warnings.isEmpty(), verdict(r));
        check("lignes visibles et remplies", r.checks.size() >= 6 && r.reachable, r.checks.size());
        check("latence mesurée", r.latencyMs >= 0, r.latencyMs);
        check("progression annoncée", !progress.isEmpty(), progress);
        check("aucun code brut affiché", !texte(r).contains("printer-state")
                && !texte(r).contains("marker-") && !texte(r).contains("media-"), texte(r));

        f = branche();
        f.ledmMode = 1;                       // pas de LEDM du tout
        r = controle(f);
        check("LEDM absent mais IPP parfait -> vert quand même",
                r.level == Preflight.GREEN, verdict(r));

        f = branche();
        Preflight.wakeSlowMs = 60;
        f.printerScript.add("slow160");        // elle dormait, puis répond franchement
        r = controle(f);
        check("veille puis réveil franc -> vert", r.level == Preflight.GREEN, verdict(r));
        check("la réponse lente ne compte pas dans les 3", f.printerCalls == 4, f.printerCalls);
        check("réveil annoncé à l'utilisateur", progress.size() >= 3, progress);

        System.out.println("== Contrôle : orange ==");
        f = branche();
        f.state = 4;
        f.queued = 1;
        r = controle(f);
        check("occupée, file non vide -> orange imprimable",
                r.level == Preflight.ORANGE && r.canPrint() && !r.warnings.isEmpty(), verdict(r));

        f = branche();
        f.queued = 2;
        check("au repos mais 2 travaux en file -> orange",
                controle(f).level == Preflight.ORANGE, "");

        f = branche();
        f.printerScript.add("fail");           // un échec, puis 3 propres
        r = controle(f);
        check("échec isolé puis ok -> orange", r.level == Preflight.ORANGE && r.canPrint(), verdict(r));
        check("4 tentatives pour 3 propres", f.printerCalls == 4, f.printerCalls);

        f = branche();
        f.printerScript.addAll(Arrays.asList("ok", "fail"));
        r = controle(f);
        check("décrochage au milieu puis 3 propres -> orange",
                r.level == Preflight.ORANGE && f.printerCalls == 5, verdict(r) + " appels=" + f.printerCalls);

        f = branche();
        f.printerScript.addAll(Arrays.asList("fail", "fail"));
        check("réveil difficile mais 3 propres -> orange, pas rouge",
                controle(f).level == Preflight.ORANGE, "");

        f = branche();
        f.ledmMode = 1;
        f.markerLevels = new int[]{8, 31};
        r = controle(f);
        check("encre 8 % -> orange", r.level == Preflight.ORANGE && r.canPrint(), verdict(r));

        f = branche();
        f.ledmMode = 1;
        f.markers = false;
        check("encre inconnue -> orange, jamais vert par défaut",
                controle(f).level == Preflight.ORANGE, "");

        f = branche();
        f.markerLevels = new int[]{-2, -2};   // -2 = inconnu, surtout pas vide
        f.ledmInks = false;
        check("marker-levels négatifs = inconnu, pas cartouche vide",
                controle(f).level == Preflight.ORANGE, "");

        f = branche();
        f.state = null;
        check("état absent mais IPP répond -> orange", controle(f).level == Preflight.ORANGE, "");

        f = branche();
        f.accepting = null;
        check("« accepte les jobs » absent -> orange", controle(f).level == Preflight.ORANGE, "");

        f = branche();
        f.reasons = Arrays.asList("media-empty-warning");
        check("bac vide en -warning -> orange", controle(f).level == Preflight.ORANGE, "");

        f = branche();
        f.reasons = Arrays.asList("flux-degraded");
        check("raison inconnue -> orange", controle(f).level == Preflight.ORANGE, "");

        f = branche();
        Preflight.latencyAvgOrangeMs = 20;
        f.printerSleepMs = 55;
        r = controle(f);
        check("lente mais régulière -> orange, pas rouge",
                r.level == Preflight.ORANGE && r.latencyMs >= 20, verdict(r) + " " + r.latencyMs + "ms");

        System.out.println("== Contrôle : rouge ==");
        f = branche();
        f.reasons = Arrays.asList("media-empty");
        r = controle(f);
        check("plus de papier -> rouge, impression retenue",
                r.level == Preflight.RED && !r.canPrint() && !r.blocking.isEmpty(), verdict(r));
        check("blocage en phrase, pas en code", !texte(r).contains("media-empty"), texte(r));

        f = branche();
        f.state = 5;
        f.reasons = Arrays.asList("media-jam");
        r = controle(f);
        check("bourrage -> rouge", r.level == Preflight.RED && !r.canPrint(), verdict(r));
        check("bourrage sans code brut", !texte(r).contains("media-jam"), texte(r));

        f = branche();
        f.reasons = Arrays.asList("cover-open");
        check("capot ouvert -> rouge", controle(f).level == Preflight.RED, "");

        f = branche();
        f.state = 5;
        f.reasons = Arrays.asList("paused");
        r = controle(f);
        check("en pause -> rouge, et on ne la relance pas nous-mêmes",
                r.level == Preflight.RED && f.ops.equals(Arrays.asList(0x000B, 0x000B, 0x000B)),
                verdict(r) + " ops=" + f.ops);

        f = branche();
        f.accepting = Boolean.FALSE;
        check("n'accepte pas les jobs -> rouge", controle(f).level == Preflight.RED, "");

        f = branche();
        f.ledmMode = 1;
        f.markerLevels = new int[]{0, 31};
        check("cartouche à 0 % -> rouge", controle(f).level == Preflight.RED, "");

        f = branche();
        f.ledmAlert = "jamInPrinter";         // IPP dit prête, LEDM dit bourrage
        check("alerte bourrage LEDM malgré IPP au repos -> rouge",
                controle(f).level == Preflight.RED, "");

        f = branche();
        f.printerAlways = "fail";
        r = controle(f);
        check("injoignable -> rouge", r.level == Preflight.RED && !r.reachable && !r.canPrint(), verdict(r));
        check("3 tentatives avant de le dire, et pas de LEDM derrière",
                f.printerCalls == 3 && f.infoCalls == 0, f.printerCalls + "/" + f.infoCalls);

        f = branche();
        f.printerAlways = "html";             // un serveur web répond, pas IPP
        check("IPP muet (HTML à la place) -> rouge", controle(f).level == Preflight.RED, "");

        f = branche();
        f.printerAlways = "ipp-error";
        check("erreur IPP systématique -> rouge", controle(f).level == Preflight.RED, "");

        f = branche();
        f.printerScript.addAll(Arrays.asList("ok", "fail", "ok", "fail"));
        r = controle(f);
        check("échecs répétés après un succès -> rouge",
                r.level == Preflight.RED && r.reachable, verdict(r));
        check("pas de fetch LEDM vers une imprimante qui décroche", f.infoCalls == 0, f.infoCalls);

        System.out.println("== Contrôle : LEDM lent borné ==");
        f = branche();
        f.ledmMode = 2;                       // 1er GET LEDM : 700 ms
        Preflight.infoTimeoutMs = 150;
        long t0 = System.currentTimeMillis();
        r = controle(f);
        long duree = System.currentTimeMillis() - t0;
        check("fetch lent abandonné, verdict sur IPP seul",
                r.level == Preflight.GREEN && duree < 650, verdict(r) + " " + duree + "ms");
        f.attendreFinFetch();                  // le fil en lecture seule termine ses GET
    }

    // ================================================================ suivi

    private static void suivi() throws Exception {
        System.out.println("== Suivi de job avec job-id ==");
        Fake f = branche();
        f.jobScript = Arrays.asList("3", "5", "5#1", "9");
        Net.Resp envoi = Ipp.printJob("192.0.2.10",
                "%PDF-1.4\n% page de test\n%%EOF\n".getBytes(StandardCharsets.UTF_8),
                "application/pdf", "Test");
        int id = Preflight.jobIdFrom(envoi.body);
        check("job accepté, job-id lu dans la réponse", id == 42 && f.printJobs == 1,
                id + "/" + f.printJobs);
        progress.clear();
        Preflight.JobResult j = Preflight.watchJob("192.0.2.10", id, COLLECT);
        check("attente -> impression -> terminé",
                j.outcome == Preflight.JOB_DONE && j.jobId == 42 && !j.message.isEmpty(),
                j.outcome + " " + j.message);
        check("AUCUN renvoi pendant le suivi", f.printJobs == 1, f.printJobs);
        check("progression à chaque changement d'état", progress.size() >= 2, progress);
        check("Get-Job-Attributes 0x0009 avec le bon job-id",
                f.jobCalls > 0 && Ipp.parse(f.dernierJobRequest).integer("job-id", -1) == 42
                        && ((f.dernierJobRequest[2] & 0xFF) << 8 | (f.dernierJobRequest[3] & 0xFF)) == 0x0009,
                f.jobCalls);

        f = branche();
        f.jobScript = Arrays.asList("5", "6");            // processing-stopped, en continu
        j = Preflight.watchJob("192.0.2.10", 7, COLLECT);
        check("arrêté en cours de page -> bloqué", j.outcome == Preflight.JOB_STUCK, j.outcome);
        check("bloqué : zéro Print-Job", f.printJobs == 0 && !f.ops.contains(0x0002), f.ops);

        f = branche();
        f.jobScript = Arrays.asList("5", "6", "5", "9");  // arrêt bref, puis ça repart
        check("arrêt bref sous le délai de grâce -> terminé",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_DONE, "");

        f = branche();
        Preflight.noProgressMs = 150;
        f.jobScript = Arrays.asList("5");                 // figé, aucune feuille
        check("aucun progrès -> bloqué",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_STUCK, "");

        f = branche();
        Preflight.noProgressMs = 300;
        List<String> pages = new ArrayList<String>();     // long, mais ça avance
        for (int i = 1; i <= 30; i++) pages.add("5#" + i);
        pages.add("9");
        f.jobScript = pages;
        check("long travail qui avance feuille à feuille -> terminé, pas bloqué",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_DONE, "");

        f = branche();
        f.jobScript = Arrays.asList("5", "8");
        j = Preflight.watchJob("192.0.2.10", 7, COLLECT);
        check("aborted -> erreur, sans renvoi",
                j.outcome == Preflight.JOB_ERROR && f.printJobs == 0, j.outcome);

        f = branche();
        f.jobScript = Arrays.asList("3", "7");
        check("annulé -> annulé",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_CANCELED, "");

        f = branche();
        f.jobScript = Arrays.asList("5", "9err");
        check("terminé avec erreurs -> erreur, pas succès",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_ERROR, "");

        f = branche();
        f.jobScript = Arrays.asList("5", "fail");         // Wi-Fi perdu en cours
        j = Preflight.watchJob("192.0.2.10", 7, COLLECT);
        check("connexion perdue -> inconnu, pas échec certain",
                j.outcome == Preflight.JOB_UNKNOWN, j.outcome + " " + j.message);
        check("connexion perdue : zéro Print-Job", f.printJobs == 0, f.printJobs);

        f = branche();
        f.jobScript = Arrays.asList("5", "4046");         // job purgé après impression
        f.state = 3;
        check("job purgé après impression + imprimante au repos -> terminé",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_DONE, "");

        f = branche();
        f.jobScript = Arrays.asList("4046");              // jamais vu
        check("job introuvable d'emblée -> inconnu",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_UNKNOWN, "");

        f = branche();
        Preflight.watchMaxMs = 200;
        Preflight.noProgressMs = 60000;
        f.jobScript = Arrays.asList("5#1", "5#2", "5#3", "5#4", "5#5", "5#6", "5#7", "5#8",
                "5#9", "5#10", "5#11", "5#12", "5#13", "5#14", "5#15", "5#16", "5#17", "5#18");
        check("plafond de suivi atteint en avançant -> inconnu",
                Preflight.watchJob("192.0.2.10", 7, COLLECT).outcome == Preflight.JOB_UNKNOWN, "");

        f = branche();
        f.jobScript = Arrays.asList("0501");              // firmware sans Get-Job-Attributes
        f.stateScript = new ArrayList<Integer>(Arrays.asList(4, 4, 3));
        j = Preflight.watchJob("192.0.2.10", 7, COLLECT);
        check("Get-Job-Attributes refusé -> repli imprimante, job-id gardé",
                j.outcome == Preflight.JOB_DONE && j.jobId == 7 && f.printJobs == 0, j.outcome);

        System.out.println("== Suivi sans job-id (repli sur l'imprimante) ==");
        f = branche();
        f.stateScript = new ArrayList<Integer>(Arrays.asList(4, 4, 4, 3));
        j = Preflight.watchJob("192.0.2.10", -1, COLLECT);
        check("vue occupée puis au repos -> terminé",
                j.outcome == Preflight.JOB_DONE && f.printJobs == 0, j.outcome);

        f = branche();
        f.state = 3;
        check("jamais vue occupée -> inconnu honnête",
                Preflight.watchJob("192.0.2.10", -1, COLLECT).outcome == Preflight.JOB_UNKNOWN, "");

        f = branche();
        f.stateScript = new ArrayList<Integer>(Arrays.asList(4, 5));
        check("imprimante arrêtée pendant le travail -> bloqué",
                Preflight.watchJob("192.0.2.10", -1, COLLECT).outcome == Preflight.JOB_STUCK, "");

        f = branche();
        f.printerAlways = "fail";
        j = Preflight.watchJob("192.0.2.10", -1, COLLECT);
        check("plus de réponse sans job-id -> inconnu, zéro renvoi",
                j.outcome == Preflight.JOB_UNKNOWN && f.printJobs == 0, j.outcome);
    }

    // ===================================================== fausse imprimante

    /**
     * Imprimante à scénario. Par défaut : prête, papier, encre 64/31, LEDM
     * qui répond et CDM absent. Chaque test ne change que ce qu'il éprouve.
     */
    static class Fake implements Net.Transport {
        Integer state = 3;
        List<String> reasons = new ArrayList<String>(Arrays.asList("none"));
        Boolean accepting = Boolean.TRUE;
        Integer queued = 0;
        boolean markers = true;
        int[] markerLevels = {64, 31};
        /** "ok", "fail", "slow160", "html", "ipp-error" ; consommé, puis ok. */
        List<String> printerScript = new ArrayList<String>();
        String printerAlways = null;
        long printerSleepMs = 0;
        /** États successifs (suivi sans job-id), le dernier se répète. */
        List<Integer> stateScript = null;

        int ledmMode = 0;                    // 0 répond, 1 absent, 2 premier GET lent
        boolean ledmInks = true;
        String ledmAlert = null;
        private boolean ledmRalenti = false;

        /** "5", "5#3" (3 feuilles), "9err", "fail", "4046" ; le dernier se répète. */
        List<String> jobScript = new ArrayList<String>(Arrays.asList("9"));
        private int jobIndex = 0;

        int printJobs = 0;
        int printerCalls = 0;
        int jobCalls = 0;
        int infoCalls = 0;
        List<Integer> ops = new ArrayList<Integer>();
        byte[] dernierJobRequest = new byte[0];

        void attendreFinFetch() throws Exception {
            for (int i = 0; i < 300 && infoCalls < 10; i++) Thread.sleep(10);
        }

        public synchronized Net.Resp request(String method, String url, byte[] body, String type)
                throws Exception {
            if (url.contains(":631/ipp/print")) {
                int op = ((body[2] & 0xFF) << 8) | (body[3] & 0xFF);
                ops.add(Integer.valueOf(op));
                if (op == 0x0002) {
                    printJobs++;
                    return ipp(jobResponse(3, "job-incoming", -1, 0x0000));
                }
                if (op == 0x0009) {
                    jobCalls++;
                    dernierJobRequest = body;
                    String s = jobScript.get(Math.min(jobIndex, jobScript.size() - 1));
                    if (jobIndex < jobScript.size() - 1) jobIndex++;
                    if (s.equals("fail")) throw new java.io.IOException("connexion perdue (test)");
                    if (s.equals("4046")) return ipp(jobResponse(-1, "", -1, 0x0406));
                    if (s.equals("0501")) return ipp(jobResponse(-1, "", -1, 0x0501));
                    if (s.equals("9err")) return ipp(jobResponse(9, "job-completed-with-errors", 1, 0));
                    int sheets = -1;
                    int diese = s.indexOf('#');
                    if (diese > 0) {
                        sheets = Integer.parseInt(s.substring(diese + 1));
                        s = s.substring(0, diese);
                    }
                    return ipp(jobResponse(Integer.parseInt(s), "none", sheets, 0));
                }
                printerCalls++;
                String s = printerAlways != null ? printerAlways
                        : printerScript.isEmpty() ? "ok" : printerScript.remove(0);
                if (s.equals("fail")) throw new java.io.IOException("pas de réponse (test)");
                if (s.equals("html")) return texte(200, "<html><body>page web</body></html>");
                if (s.equals("ipp-error")) return ipp(jobResponse(-1, "", -1, 0x0506));
                if (s.startsWith("slow")) Thread.sleep(Long.parseLong(s.substring(4)));
                if (printerSleepMs > 0) Thread.sleep(printerSleepMs);
                if (stateScript != null && !stateScript.isEmpty()) {
                    state = stateScript.size() > 1 ? stateScript.remove(0) : stateScript.get(0);
                }
                return ipp(printerResponse());
            }

            infoCalls++;
            if (url.startsWith("https://")) throw new javax.net.ssl.SSLException("pas de CDM (test)");
            if (ledmMode == 1) throw new java.io.IOException("pas de LEDM (test)");
            if (ledmMode == 2 && !ledmRalenti) {
                ledmRalenti = true;
                Thread.sleep(700);
            }
            if (url.endsWith("/DevMgmt/ProductConfigDyn.xml")) return texte(200,
                    "<p:ProductConfigDyn><dd:MakeAndModel>Imprimante réseau</dd:MakeAndModel>"
                            + "<dd:SerialNumber>TESTSERIAL0000</dd:SerialNumber></p:ProductConfigDyn>");
            if (url.endsWith("/DevMgmt/ConsumableConfigDyn.xml")) return texte(200, ledmInks
                    ? "<c:ConsumableConfigDyn>"
                            + "<c:ConsumableInfo><dd:ConsumableLabelCode>K</dd:ConsumableLabelCode>"
                            + "<dd:ConsumablePercentageLevelRemaining>64</dd:ConsumablePercentageLevelRemaining>"
                            + "<dd:ConsumableState>ok</dd:ConsumableState></c:ConsumableInfo>"
                            + "<c:ConsumableInfo><dd:ConsumableLabelCode>CMY</dd:ConsumableLabelCode>"
                            + "<dd:ConsumablePercentageLevelRemaining>31</dd:ConsumablePercentageLevelRemaining>"
                            + "<dd:ConsumableState>ok</dd:ConsumableState></c:ConsumableInfo>"
                            + "</c:ConsumableConfigDyn>"
                    : "<c:ConsumableConfigDyn/>");
            if (url.endsWith("/DevMgmt/ProductStatusDyn.xml")) return texte(200,
                    "<p:ProductStatusDyn><dd:StatusCategory>ready</dd:StatusCategory>"
                            + (ledmAlert == null ? ""
                                    : "<dd:Alert><dd:AlertID>" + ledmAlert + "</dd:AlertID>"
                                            + "<dd:Severity>error</dd:Severity></dd:Alert>")
                            + "</p:ProductStatusDyn>");
            return texte(404, "inconnu");
        }

        private static Net.Resp texte(int code, String body) {
            Net.Resp r = new Net.Resp();
            r.code = code;
            r.body = body.getBytes(StandardCharsets.UTF_8);
            r.headers = new HashMap<String, List<String>>();
            r.millis = 3;
            return r;
        }

        private static Net.Resp ipp(byte[] body) {
            Net.Resp r = texte(200, "");
            r.body = body;
            return r;
        }

        byte[] printerResponse() {
            ByteArrayOutputStream o = entete(0x0000);
            o.write(0x04);                                  // printer-attributes
            txt(o, 0x42, "printer-name", "Imprimante réseau (test)");
            if (state != null) nombre(o, 0x23, "printer-state", state.intValue());
            for (int i = 0; i < reasons.size(); i++) {
                txt(o, 0x44, i == 0 ? "printer-state-reasons" : "", reasons.get(i));
            }
            // Collection imbriquée au milieu, comme un vrai firmware : ce qui
            // suit doit rester lisible et les membres ne doivent pas fuiter.
            brut(o, 0x34, "media-col-ready", new byte[0]);
            txt(o, 0x4A, "", "media-size");
            brut(o, 0x34, "", new byte[0]);
            txt(o, 0x4A, "", "x-dimension");
            nombre(o, 0x21, "", 21000);
            brut(o, 0x37, "", new byte[0]);
            txt(o, 0x4A, "", "media-type");
            txt(o, 0x44, "", "stationery");
            brut(o, 0x37, "", new byte[0]);
            if (queued != null) nombre(o, 0x21, "queued-job-count", queued.intValue());
            if (accepting != null) {
                brut(o, 0x22, "printer-is-accepting-jobs",
                        new byte[]{(byte) (accepting.booleanValue() ? 1 : 0)});
            }
            if (markers) {
                for (int i = 0; i < markerLevels.length; i++) {
                    nombre(o, 0x21, i == 0 ? "marker-levels" : "", markerLevels[i]);
                }
                txt(o, 0x42, "marker-names", "Black");
                txt(o, 0x42, "", "Tri-color");
                txt(o, 0x44, "marker-types", "ink");
                txt(o, 0x44, "", "ink");
            }
            o.write(0x05);                                  // unsupported-attributes
            brut(o, 0x10, "cups-version", new byte[0]);
            o.write(0x03);
            return o.toByteArray();
        }

        private static byte[] jobResponse(int jobState, String reason, int sheets, int status) {
            ByteArrayOutputStream o = entete(status);
            if (jobState >= 0) {
                o.write(0x02);                              // job-attributes
                nombre(o, 0x21, "job-id", 42);
                nombre(o, 0x23, "job-state", jobState);
                if (!reason.isEmpty()) txt(o, 0x44, "job-state-reasons", reason);
                if (sheets >= 0) nombre(o, 0x21, "job-media-sheets-completed", sheets);
            }
            o.write(0x03);
            return o.toByteArray();
        }

        private static ByteArrayOutputStream entete(int status) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            o.write(1);
            o.write(1);
            o.write((status >> 8) & 0xFF);
            o.write(status & 0xFF);
            o.write(0);
            o.write(0);
            o.write(0);
            o.write(1);
            o.write(0x01);
            txt(o, 0x47, "attributes-charset", "utf-8");
            txt(o, 0x48, "attributes-natural-language", "fr-fr");
            return o;
        }

        private static void brut(ByteArrayOutputStream o, int tag, String name, byte[] value) {
            byte[] n = name.getBytes(StandardCharsets.UTF_8);
            o.write(tag);
            o.write((n.length >> 8) & 0xFF);
            o.write(n.length & 0xFF);
            o.write(n, 0, n.length);
            o.write((value.length >> 8) & 0xFF);
            o.write(value.length & 0xFF);
            o.write(value, 0, value.length);
        }

        private static void txt(ByteArrayOutputStream o, int tag, String name, String value) {
            brut(o, tag, name, value.getBytes(StandardCharsets.UTF_8));
        }

        private static void nombre(ByteArrayOutputStream o, int tag, String name, int v) {
            brut(o, tag, name, new byte[]{(byte) (v >> 24), (byte) (v >> 16),
                    (byte) (v >> 8), (byte) v});
        }
    }
}
