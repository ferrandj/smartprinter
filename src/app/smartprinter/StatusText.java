package app.smartprinter;

import java.io.EOFException;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.MalformedURLException;
import java.net.ProtocolException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.security.cert.CertificateException;
import java.text.Normalizer;
import java.util.Locale;

import javax.net.ssl.SSLException;

/**
 * Traduit ce que l'imprimante raconte en phrases humaines. Pur Java.
 *
 * Les firmwares ne parlent pas tous pareil : LEDM donne des catégories
 * (« ready », « jamInPrinter »), CDM des identifiants d'alerte concaténés
 * avec leur sévérité et parfois une description (voir PrinterApi), IPP des
 * mots-clés à tirets (« media-jam », « marker-supply-low-warning ») ou un
 * numéro d'état (3 = libre, 4 = occupée, 5 = arrêtée), eSCL des états de
 * scanner (Idle / Processing / Stopped).
 *
 * Plutôt qu'une table exacte, fragile au premier firmware venu, on réduit
 * le texte brut à des lettres et chiffres en minuscules, sans accents ni
 * ponctuation : « jamInPrinter », « jam-in-printer » et « Jam In Printer »
 * deviennent la même chose. On reconnaît ensuite des motifs, du plus
 * précis au plus général (un bourrage de chargeur avant un bourrage tout
 * court, l'encre basse avant le « warning » qui l'accompagne, les négations
 * comme « notReady » ou « unavailable » avant les mots qu'elles contiennent).
 * Quelques mots français et espagnols sont reconnus aussi, au cas où
 * l'imprimante décrirait l'alerte dans sa propre langue.
 *
 * Règle d'or : aucun code brut ne ressort d'ici. Ce qui n'est pas reconnu
 * devient une phrase honnête qui renvoie au Diagnostic, où l'UI montre les
 * réponses brutes. Une alerte inconnue garde quand même sa sévérité si elle
 * en porte une (« 1042 error » se lit comme une erreur).
 */
public final class StatusText {

    private StatusText() {}

    private static final class Rule {
        final String key;
        final int kind;

        Rule(String key, int kind) {
            this.key = key;
            this.kind = kind;
        }
    }

    /** État de l'imprimante -> phrase claire traduite, jamais le code brut. */
    public static String status(String raw) {
        if (raw == null || raw.trim().isEmpty()) return I18n.t("st_not_reported");
        Rule r = classify(compact(raw));
        return I18n.t(r == null ? "st_unknown" : r.key);
    }

    /** 0 inconnu, 1 prête, 2 occupée, 3 avertissement, 4 erreur. */
    public static int statusKind(String raw) {
        if (raw == null || raw.trim().isEmpty()) return 0;
        Rule r = classify(compact(raw));
        return r == null ? 0 : r.kind;
    }

    /**
     * Une ligne d'alerte brute (id + sévérité + description, telle que
     * PrinterApi la concatène) -> message humain traduit.
     */
    public static String alert(String raw) {
        if (raw == null || raw.trim().isEmpty()) return I18n.t("st_alert_unknown");
        String s = compact(raw);
        if (is(s, "none", "noalert", "noalerts", "noerror", "noerrors", "ok", "normal")) {
            return I18n.t("no_alerts");
        }
        Rule r = classify(s);
        return I18n.t(r == null ? "st_alert_unknown" : r.key);
    }

    /**
     * État d'une cartouche. Vide en entrée = vide en sortie (rien à
     * afficher) ; inconnu non vide = « Inconnu », pas le code brut.
     */
    public static String inkState(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String s = compact(raw);
        if (has(s, "missing", "notinstalled", "absent", "removed", "nocartridge",
                "notdetected", "ausente", "absente")) return I18n.t("inkstate_missing");
        if (isIncompatible(s)) return I18n.t("inkstate_incompatible");
        if (has(s, "expired", "expiree", "caducado", "caducada", "perimee")) {
            return I18n.t("inkstate_expired");
        }
        if (has(s, "empty", "depleted", "exhausted", "outofink", "outoftoner", "vide",
                "vacio", "vacia", "agotado", "agotada")) return I18n.t("inkstate_empty");
        if (has(s, "verylow", "criticallylow", "almostempty", "nearlyempty", "nearend",
                "neareol", "endoflife", "tresbas", "muybajo")) {
            return I18n.t("inkstate_very_low");
        }
        if (has(s, "low", "niveaubas", "basse", "bajo", "baja", "faible") || is(s, "bas")) {
            return I18n.t("ink_low");
        }
        if (has(s, "used", "refilled", "reused", "rechargee", "rellenado")) {
            return I18n.t("inkstate_used");
        }
        if (has(s, "error", "erreur", "problem", "probleme", "problema", "failure",
                "failed", "damaged", "defect", "fault", "bad")) {
            return I18n.t("inkstate_error");
        }
        if (has(s, "full", "pleine", "llena", "lleno", "new", "neuve", "nuevo")) {
            return I18n.t("inkstate_full");
        }
        if (has(s, "ok", "normal", "good", "ready", "genuine", "present", "installed",
                "available", "healthy", "operational", "fine")) return I18n.t("inkstate_ok");
        return I18n.t("unknown");
    }

    /**
     * Nom traduit d'une cartouche. Accepte les sorties actuelles de
     * PrinterApi.prettyColor (Noir, Couleur, Cyan, Magenta, Jaune,
     * Cartouche) et les codes bruts (k, cmy, black, triColor, c, m, y…).
     * Inconnu = « Cartouche », jamais le code brut.
     */
    public static String colorName(String raw) {
        if (raw == null || raw.trim().isEmpty()) return I18n.t("color_cartridge");
        String s = compact(raw);
        if (has(s, "lightcyan", "cyanclair", "cianclaro")) return I18n.t("color_light_cyan");
        if (has(s, "lightmagenta", "magentaclair", "magentaclaro")) {
            return I18n.t("color_light_magenta");
        }
        if (has(s, "matteblack", "noirmat", "negromate")) return I18n.t("color_matte_black");
        if (has(s, "photo", "foto")) return I18n.t("color_photo");
        if (is(s, "k", "bk", "b") || has(s, "black", "noir", "negro")) {
            return I18n.t("color_black");
        }
        if (is(s, "cmy", "cmyk", "rgb", "tri")
                || has(s, "tricolor", "tricolour", "color", "colour", "couleur")) {
            return I18n.t("color_color");
        }
        if (is(s, "c") || has(s, "cyan", "cian")) return I18n.t("color_cyan");
        if (is(s, "m") || has(s, "magenta")) return I18n.t("color_magenta");
        if (is(s, "y") || has(s, "yellow", "jaune", "amarillo")) return I18n.t("color_yellow");
        if (has(s, "gray", "grey", "gris")) return I18n.t("color_gray");
        return I18n.t("color_cartridge");
    }

    /**
     * Erreur -> phrase claire traduite. Reconnaît les pannes réseau
     * courantes, y compris enrobées dans une autre exception, et les
     * messages de nos propres appels (scan refusé, travail expiré, HTTP
     * 409/503…). Le reste devient un message générique : jamais de stack,
     * jamais le texte brut de l'exception.
     */
    public static String error(Exception e) {
        if (e == null) return I18n.t("err_generic");
        boolean sawIo = false;
        Throwable t = e;
        for (int i = 0; t != null && i < 8; i++) {
            String key = errorKey(t);
            if (key != null) return I18n.t(key);
            if (t instanceof IOException) sawIo = true;
            if (t.getCause() == t) break;
            t = t.getCause();
        }
        return I18n.t(sawIo ? "err_network" : "err_generic");
    }

    private static String errorKey(Throwable t) {
        String m = compact(t.getMessage() == null ? "" : t.getMessage());
        if (t instanceof SocketTimeoutException || t instanceof InterruptedIOException) {
            return "err_timeout";
        }
        if (t instanceof UnknownHostException) return "err_unknown_host";
        if (t instanceof SSLException || t instanceof CertificateException) return "err_ssl";
        if (t instanceof MalformedURLException || t instanceof URISyntaxException) {
            return "err_address";
        }
        if (t instanceof ConnectException) {
            return isUnreachable(m) ? "err_unreachable" : "err_connect_refused";
        }
        if (t instanceof SocketException) {
            if (isUnreachable(m)) return "err_unreachable";
            if (has(m, "refused", "econnrefused")) return "err_connect_refused";
            if (has(m, "timedout", "timeout")) return "err_timeout";
            if (has(m, "reset", "brokenpipe", "closed", "abort")) return "err_reset";
            return "err_network";
        }
        if (t instanceof EOFException) return "err_reset";
        if (t instanceof FileNotFoundException) return "err_request_refused";
        if (t instanceof ProtocolException) return "err_network";
        if (t instanceof IllegalArgumentException
                && has(m, "host", "port", "url", "address", "adresse")) return "err_address";

        // Pas de type parlant : on lit le message (les nôtres sont en
        // français, ceux du système en anglais).
        if (has(m, "timedout", "timeout", "delaidepasse", "delai")) return "err_timeout";
        if (has(m, "connectionrefused", "econnrefused")) return "err_connect_refused";
        if (has(m, "unknownhost", "unabletoresolvehost", "nodename")) return "err_unknown_host";
        if (isUnreachable(m)) return "err_unreachable";
        if (has(m, "ssl", "certificate", "certificat", "handshake")) return "err_ssl";
        if (has(m, "connectionreset", "brokenpipe", "connectionclosed",
                "connectionabort", "econnreset")) return "err_reset";
        if (has(m, "http409", "http423", "http503")) return "err_busy";
        if (has(m, "http401", "http403", "unauthorized", "forbidden")) return "err_forbidden";
        if (has(m, "expire", "caduc")) return "err_expired";
        if (has(m, "refuse", "refused", "rejected", "rechaz")) return "err_request_refused";
        if (has(m, "busy", "occupee", "notready", "pasprete")) return "err_busy";
        return null;
    }

    private static boolean isUnreachable(String m) {
        return has(m, "unreachable", "noroutetohost", "ehostunreach", "enetunreach",
                "networkisdown");
    }

    // ------------------------------------------------------------ classement

    /** Null = pas reconnu (l'appelant choisit la phrase de repli). */
    private static Rule classify(String s) {
        if (s.isEmpty()) return null;

        // État IPP numérique, et réponses sans ambiguïté.
        if (is(s, "3")) return new Rule("st_ready", 1);
        if (is(s, "4")) return new Rule("st_busy", 2);
        if (is(s, "5")) return new Rule("st_stopped", 4);
        if (is(s, "noerror", "noerrors", "noalert", "noalerts")) return new Rule("st_ready", 1);
        if (is(s, "off", "down")) return new Rule("st_off", 4);

        // Négations d'abord : elles contiennent le mot qu'elles nient.
        if (has(s, "notready", "unready", "pasprete")) return new Rule("st_stopped", 3);
        if (has(s, "inactive", "disabled", "desactivee")) return new Rule("st_stopped", 3);
        if (has(s, "abnormal")) return new Rule("st_warning", 3);

        // Éteinte / injoignable.
        if (has(s, "shutdown", "turnedoff", "poweroff", "poweredoff", "eteinte", "apagada")) {
            return new Rule("st_off", 4);
        }
        if (has(s, "offline", "unreachable", "disconnected", "notconnected", "unavailable",
                "timedout", "injoignable", "desconectada", "horsligne")) {
            return new Rule("st_offline", 4);
        }

        // Capot, porte, verrouillage.
        if (has(s, "interlock")
                || (has(s, "door", "cover", "lid", "capot", "porte", "tapa", "puerta")
                        && has(s, "open", "ouvert", "abiert", "ajar"))) {
            return new Rule("st_door_open", 4);
        }

        // Bourrages : scanner et chargeur avant le bourrage tout court.
        boolean jam = has(s, "jam", "bourrage", "atasco", "stuck", "coince", "atrapado");
        if (jam && has(s, "adf", "feeder", "scanner", "scan", "document", "original",
                "chargeur", "alimentador", "escaner")) {
            return new Rule("st_scanner_jam", 4);
        }
        if (jam) return new Rule("st_paper_jam", 4);

        // Rien à numériser.
        if (has(s, "nodocument", "nooriginal", "adfempty", "feederempty", "emptyadf",
                "scannerempty", "platenempty", "chargeurvide", "alimentadorvacio",
                "sindocumento", "aucundocument")
                || (has(s, "adf", "feeder") && has(s, "empty", "nopaper", "vide"))) {
            return new Rule("st_adf_empty", 3);
        }

        // Papier.
        if (has(s, "output") && has(s, "full", "missing", "plein", "llena")) {
            return new Rule("st_output_full", 4);
        }
        if (has(s, "outofpaper", "paperout", "nopaper", "mediaempty", "paperempty",
                "paperneeded", "medianeeded", "loadpaper", "addpaper", "insertpaper",
                "paperdepleted", "nomedia", "plusdepapier", "sinpapel", "bacvide")
                || (!s.contains("output") && s.contains("tray") && has(s, "empty", "vide"))) {
            return new Rule("st_out_of_paper", 4);
        }
        if ((has(s, "tray", "bac", "bandeja")
                && has(s, "missing", "removed", "open", "notinstalled", "absent", "ausente"))
                || has(s, "inputtraymissing")) {
            return new Rule("st_tray_missing", 4);
        }
        if (has(s, "mismatch", "wrongpaper", "unexpectedpaper", "papersize", "checkpaper",
                "mediatype", "wrongsize", "mauvaispapier")) {
            return new Rule("st_paper_mismatch", 3);
        }
        if (has(s, "paperlow", "medialow", "lowpaper", "lowonpaper", "traylow",
                "papierbas", "pocopapel")) {
            return new Rule("st_paper_low", 3);
        }

        // Entretien et encre usagée, avant les cartouches : « wasteTonerFull »
        // n'est pas un toner vide.
        if (has(s, "waste", "maintenancekit", "servicekit", "opclife", "opcnear", "drum", "tambour",
                "developerlow", "developerempty", "subunitlifeover", "lifeover",
                "servicerequired", "needsservice", "encreusagee")) {
            return new Rule("st_maintenance", 3);
        }

        // Tête d'impression et scanner.
        if (has(s, "printhead", "teteimpression", "cabezal")) {
            return new Rule("st_printhead", 4);
        }
        if (has(s, "camerafailure", "scanfailure")
                || (has(s, "scanner", "escaner")
                        && has(s, "error", "erreur", "failure", "failed", "problem",
                                "probleme", "fault", "unavailable"))) {
            return new Rule("st_scanner_error", 4);
        }

        // Cartouches et encre.
        boolean supply = has(s, "cartridge", "cartouche", "cartucho", "ink", "encre",
                "tinta", "toner", "supply", "marker");
        if ((supply && has(s, "missing", "notinstalled", "absent", "removed",
                "notdetected", "ausente", "absente"))
                || has(s, "nocartridge", "installcartridge", "insertcartridge")) {
            return new Rule("st_cartridge_missing", 4);
        }
        if (isIncompatible(s)) return new Rule("st_cartridge_incompatible", 4);
        if (has(s, "outofink", "inkout", "outoftoner")
                || (supply && has(s, "empty", "depleted", "exhausted", "vide", "vacio",
                        "vacia", "agotado", "agotada"))) {
            return new Rule("st_ink_empty", 4);
        }
        if (supply && has(s, "expired", "error", "erreur", "problem", "probleme",
                "failure", "damaged", "defect", "fault", "caducado")) {
            return new Rule("st_cartridge_error", 4);
        }
        if (supply && has(s, "used", "refilled", "reused", "rechargee")) {
            return new Rule("st_cartridge_error", 3);
        }
        if (has(s, "lowonink", "lowontoner")
                || (supply && has(s, "low", "nearend", "neareol", "almostempty",
                        "nearlyempty", "niveaubas", "basse", "bajo", "baja", "faible"))) {
            return new Rule("st_ink_low", 3);
        }

        // Chaleur, mémoire, réseau.
        if (has(s, "cooling", "overheat", "toohot", "fuserovertemp", "surchauffe",
                "sobrecalentamiento")) {
            return new Rule("st_cooling", 3);
        }
        if (has(s, "spoolareafull", "memoryfull", "outofmemory", "storagefull", "diskfull",
                "memoirepleine")) {
            return new Rule("st_memory_full", 4);
        }
        if (has(s, "network", "wifi", "reseau", "connexionperdue", "connectionlost")) {
            return new Rule("st_network", 4);
        }

        // Activités précises, avant « occupée » tout court.
        if (has(s, "updating", "firmwareupdate", "upgrading", "miseajour", "actualizando")) {
            return new Rule("st_updating", 2);
        }
        if (has(s, "cleaning", "aligning", "alignment", "calibrating", "calibration",
                "nettoyage", "limpieza", "alineacion")) {
            return new Rule("st_cleaning", 2);
        }
        if (has(s, "selftest", "testing", "diagnostictest")) return new Rule("st_testing", 2);
        if (has(s, "cancelled", "canceled", "annule", "cancelado")) {
            return new Rule("st_cancelled", 3);
        }
        if (has(s, "cancelling", "canceling", "cancelinprogress", "annulation")) {
            return new Rule("st_cancelling", 2);
        }
        if (has(s, "initializing", "initialising", "warming", "starting", "booting",
                "poweringon", "startup", "preparing", "demarrage", "arrancando")) {
            return new Rule("st_warming", 2);
        }
        if (has(s, "printing", "printinprogress", "impressionencours", "imprimiendo")) {
            return new Rule("st_printing", 2);
        }
        if (has(s, "scanning", "scaninprogress", "numerisation", "escaneando")) {
            return new Rule("st_scanning", 2);
        }
        if (has(s, "copying", "copieencours", "copiando")) return new Rule("st_copying", 2);
        if (has(s, "paused", "pause", "onhold", "held", "suspended", "enpause", "enpausa")) {
            return new Rule("st_paused", 3);
        }
        if (has(s, "intervention", "useraction", "actionrequired", "attention",
                "checkprinter", "actionrequise")) {
            return new Rule("st_intervention", 3);
        }
        if (has(s, "stopped", "stopping", "halted", "arretee", "parada")) {
            return new Rule("st_stopped", 4);
        }
        if (has(s, "sleep", "standby", "powersave", "energysave", "lowpower", "dormant",
                "veille", "reposo", "dormida")) {
            return new Rule("st_sleep", 1);
        }
        if (!s.contains("incomplete")
                && has(s, "completed", "complete", "finished", "done", "success",
                        "termine", "terminado")) {
            return new Rule("st_done", 1);
        }
        if (has(s, "busy", "processing", "working", "inprogress", "active", "running",
                "receiving", "spooling", "rendering", "drying", "faxing", "connecting",
                "occupee", "ocupada", "encours", "encurso")) {
            return new Rule("st_busy", 2);
        }
        if (has(s, "waiting", "pending", "queued", "attente", "espera")) {
            return new Rule("st_waiting", 2);
        }
        if (has(s, "maintenance", "entretien", "mantenimiento")) {
            return new Rule("st_maintenance", 3);
        }
        if (has(s, "ready", "idle", "online", "available", "normal", "operational",
                "healthy", "prete", "lista", "listo", "disponible") || is(s, "ok", "up", "good")) {
            return new Rule("st_ready", 1);
        }

        // En dernier, la sévérité seule : une alerte inconnue mais marquée
        // « error » ou « warning » garde au moins son niveau.
        if (has(s, "error", "erreur", "failure", "failed", "fault", "critical", "critique",
                "problem", "probleme", "problema", "malfunction", "aborted", "missing",
                "fallo", "broken")) {
            return new Rule("st_error", 4);
        }
        if (has(s, "warning", "warn", "caution", "avertissement", "aviso", "alerte",
                "alerta")) {
            return new Rule("st_warning", 3);
        }
        return null;
    }

    private static boolean isIncompatible(String s) {
        return has(s, "incompatible", "nongenuine", "notgenuine", "counterfeit",
                "unauthorized", "unauthorised", "unsupported", "invalidcartridge",
                "wrongcartridge", "cartridgeblocked", "blockedcartridge", "cloned",
                "nonoriginal", "notoriginal", "thirdparty", "nonhp", "nothp",
                "nonreconnue", "noreconocido");
    }

    /**
     * Lettres et chiffres en minuscules, sans accents ni ponctuation :
     * casse, camelCase, tirets, points et espaces cessent de compter.
     */
    private static String compact(String raw) {
        String s = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT);
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) out.append(c);
        }
        return out.toString();
    }

    private static boolean has(String s, String... motifs) {
        for (String m : motifs) if (s.contains(m)) return true;
        return false;
    }

    private static boolean is(String s, String... valeurs) {
        for (String v : valeurs) if (s.equals(v)) return true;
        return false;
    }
}
