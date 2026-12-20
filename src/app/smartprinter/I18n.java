package app.smartprinter;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Textes de l'interface en français, anglais et espagnol. Pur Java, aucune
 * dépendance Android : testable en JVM et utilisable tel quel dans l'appli.
 *
 * La langue suit celle du téléphone (Locale.getDefault()) : français ou
 * espagnol si c'est la langue du système, anglais pour tout le reste.
 *
 * Chaque clé est déclarée une seule fois avec ses trois textes (add), donc
 * la parité fr/en/es est garantie par construction ; les tests la vérifient
 * quand même, plus l'absence de texte vide.
 *
 * Clés à arguments (et elles seules contiennent un % ; toutes les autres
 * peuvent être appelées avec ou sans arguments, les arguments en trop sont
 * ignorés par String.format) :
 *   page_n %d, scan_pages_count %d, ink_pages_left %s, plan_used %d,
 *   plan_remaining %d, plan_of %d, plan_renewal %s, scan_saved_images %d,
 *   version %s, check_latency %d (millisecondes).
 * Un %d accepte aussi un long. check_stable est volontairement sans
 * argument : l'UI peut ajouter elle-même le détail (« 3/3 ») si elle veut.
 *
 * Aucune marque dans les textes : on parle de « forfait pages » et du
 * « portail du fabricant ». Les codes bruts de l'imprimante ne passent pas
 * par ici (voir StatusText) et restent dans le Diagnostic.
 */
public final class I18n {

    private static final Map<String, Map<String, String>> TEXTS =
            new LinkedHashMap<String, Map<String, String>>();

    /** Langue forcée par les tests, null = automatique. */
    private static String forced = null;

    static {
        TEXTS.put("fr", new LinkedHashMap<String, String>());
        TEXTS.put("en", new LinkedHashMap<String, String>());
        TEXTS.put("es", new LinkedHashMap<String, String>());
        fill();
    }

    private I18n() {}

    /** "fr", "es" ou "en" : langue du téléphone, anglais par défaut. */
    public static String language() {
        if (forced != null) return forced;
        return normalize(Locale.getDefault().getLanguage());
    }

    /** Force la langue (tests) ; null = retour à l'automatique. */
    public static void setLanguageForTest(String lang) {
        forced = lang == null ? null : normalize(lang);
    }

    /** Toutes les clés d'une langue (copie ; langue inconnue = anglais). */
    public static Set<String> keys(String lang) {
        return new HashSet<String>(TEXTS.get(normalize(lang)).keySet());
    }

    public static String t(String key) {
        if (key == null) return "";
        String text = TEXTS.get(language()).get(key);
        // Clé absente : on montre la clé, visible en dev, jamais de crash.
        return text == null ? key : text;
    }

    /**
     * Texte formaté avec la locale choisie. Sans argument, retourne le texte
     * brut sans passer par String.format. Un format qui échoue (argument du
     * mauvais type) retombe sur le texte brut plutôt que de planter l'écran.
     */
    public static String t(String key, Object... args) {
        String text = t(key);
        if (args == null || args.length == 0) return text;
        try {
            return String.format(localeFor(language()), text, args);
        } catch (RuntimeException e) {
            return text;
        }
    }

    private static Locale localeFor(String lang) {
        if ("fr".equals(lang)) return Locale.FRENCH;
        if ("es".equals(lang)) return new Locale("es");
        return Locale.ENGLISH;
    }

    /** "fr", "fr-FR", "FR"… -> "fr" ; tout ce qui n'est pas fr/es -> "en". */
    private static String normalize(String lang) {
        if (lang == null) return "en";
        String s = lang.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("fr")) return "fr";
        if (s.startsWith("es")) return "es";
        return "en";
    }

    private static void add(String key, String fr, String en, String es) {
        TEXTS.get("fr").put(key, fr);
        TEXTS.get("en").put(key, en);
        TEXTS.get("es").put(key, es);
    }

    private static void fill() {
        // ------------------------------------------------------ navigation
        add("nav_home", "Accueil", "Home", "Inicio");
        add("nav_scan", "Scan", "Scan", "Escanear");
        add("nav_print", "Imprimer", "Print", "Imprimir");
        add("nav_more", "Plus", "More", "Más");
        add("nav_settings", "Réglages", "Settings", "Ajustes");
        add("nav_diagnostic", "Diagnostic", "Diagnostics", "Diagnóstico");

        // ---------------------------------------------------------- accueil
        add("home_title", "Mon imprimante", "My printer", "Mi impresora");
        add("home_subtitle",
                "Tout reste sur ton réseau local, aucun cloud.",
                "Everything stays on your local network, no cloud.",
                "Todo queda en tu red local, sin nube.");
        add("checking", "Vérification de l'imprimante…", "Checking the printer…",
                "Comprobando la impresora…");
        add("refresh", "Actualiser", "Refresh", "Actualizar");
        add("connected", "Connectée", "Connected", "Conectada");
        add("unreachable_title", "Imprimante injoignable", "Printer unreachable",
                "No se encuentra la impresora");
        add("unreachable_body",
                "L'imprimante ne répond pas. Vérifie qu'elle est allumée, que ton "
                        + "téléphone est sur le même Wi-Fi (pas en données mobiles, pas "
                        + "sur un VPN qui isole le réseau local) et que l'adresse est "
                        + "toujours la bonne. Le diagnostic donne le détail.",
                "The printer is not answering. Check that it is on, that your phone is "
                        + "on the same Wi-Fi (not mobile data, and not a VPN that blocks "
                        + "the local network), and that the address is still correct. "
                        + "Diagnostics has the details.",
                "La impresora no responde. Comprueba que está encendida, que tu "
                        + "teléfono está en la misma red Wi-Fi (no con datos móviles ni "
                        + "con una VPN que aísle la red local) y que la dirección sigue "
                        + "siendo la correcta. El diagnóstico da los detalles.");
        add("change_address", "Changer l'adresse", "Change address", "Cambiar la dirección");
        add("printer_ready_label", "Imprimante prête", "Printer ready", "Impresora lista");
        add("alerts_title", "Alertes", "Alerts", "Alertas");
        add("no_alerts", "Aucune alerte.", "No alerts.", "Sin alertas.");
        add("ink_title", "Encre", "Ink", "Tinta");
        add("ink_unknown",
                "Niveaux d'encre non lisibles sur ce modèle. Le diagnostic montre ce "
                        + "que l'imprimante envoie vraiment.",
                "Ink levels can't be read on this model. Diagnostics shows what the "
                        + "printer actually sends.",
                "No se pueden leer los niveles de tinta en este modelo. El diagnóstico "
                        + "muestra lo que la impresora envía de verdad.");
        add("ink_pages_left", "Pages restantes estimées : %s",
                "Estimated pages left: %s", "Páginas restantes estimadas: %s");
        add("ink_low", "Niveau bas", "Low", "Nivel bajo");
        add("counters_title", "Compteurs", "Page counters", "Contadores");
        add("pages_total", "Total imprimé", "Total printed", "Total impreso");
        add("pages_color", "Couleur", "Color", "Color");
        add("pages_mono", "Noir et blanc", "Black and white", "Blanco y negro");
        add("pages_unit", "pages", "pages", "páginas");

        // ---------------------------------------------------- forfait pages
        add("plan_title", "Forfait pages", "Page plan", "Plan de páginas");
        add("plan_used", "%d pages utilisées", "%d pages used", "%d páginas usadas");
        add("plan_remaining", "%d pages restantes", "%d pages left", "%d páginas restantes");
        add("plan_of", "sur %d ce cycle", "of %d this cycle", "de %d en este ciclo");
        add("plan_unavailable",
                "Cette imprimante n'expose pas le compteur du forfait sur le réseau "
                        + "local. Le solde officiel n'existe alors que sur le portail du "
                        + "fabricant. Si le diagnostic montre un compteur qu'on a raté, "
                        + "on pourra le brancher.",
                "This printer does not share its page-plan counter on the local "
                        + "network, so the official balance only exists on the "
                        + "manufacturer's portal. If diagnostics turns up a counter we "
                        + "missed, it can be wired in.",
                "Esta impresora no comparte el contador del plan de páginas en la red "
                        + "local, así que el saldo oficial solo está en el portal del "
                        + "fabricante. Si el diagnóstico muestra un contador que se nos "
                        + "escapó, se podrá conectar.");
        add("plan_not_configured",
                "Renseigne ton forfait et le recalage dans les réglages pour voir les "
                        + "pages restantes.",
                "Enter your plan and the calibration in Settings to see your remaining pages.",
                "Indica tu plan y el ajuste en Ajustes para ver las páginas restantes.");
        add("plan_renewal", "Prochain renouvellement : %s", "Next renewal: %s",
                "Próxima renovación: %s");
        add("plan_rollover_note",
                "Les pages reportées sont incluses dans le total du cycle. Calcul fait "
                        + "ici, à partir du compteur de l'imprimante : le portail du "
                        + "fabricant reste la référence, recale de temps en temps.",
                "Rolled-over pages are included in this cycle's total. This is worked "
                        + "out here from the printer's own counter: the manufacturer's "
                        + "portal is still the reference, so recalibrate now and then.",
                "Las páginas acumuladas están incluidas en el total del ciclo. El "
                        + "cálculo se hace aquí, a partir del contador de la impresora: "
                        + "el portal del fabricante sigue siendo la referencia, así que "
                        + "reajusta de vez en cuando.");
        add("plan_over",
                "Forfait dépassé pour ce cycle : les pages en plus peuvent être "
                        + "facturées par le fabricant.",
                "You are over your plan for this cycle: extra pages may be charged by "
                        + "the manufacturer.",
                "Has superado tu plan en este ciclo: el fabricante puede cobrar las "
                        + "páginas extra.");

        // --------------------------------------------------------- appareil
        add("device_title", "Imprimante", "Printer", "Impresora");
        add("model", "Modèle", "Model", "Modelo");
        add("serial", "Numéro de série", "Serial number", "Número de serie");
        add("firmware", "Firmware", "Firmware", "Firmware");
        add("address", "Adresse", "Address", "Dirección");
        add("protocol", "Protocoles", "Protocols", "Protocolos");
        add("unknown", "Inconnu", "Unknown", "Desconocido");
        add("not_available", "Non disponible", "Not available", "No disponible");

        // ------------------------------------------------------------- scan
        add("scan_title", "Numériser", "Scan", "Escanear");
        add("scan_subtitle",
                "Pose le document, numérise page par page, puis enregistre un seul PDF "
                        + "ou des images.",
                "Place the document, scan page by page, then save one PDF or separate images.",
                "Coloca el documento, escanea página a página y guarda un solo PDF o "
                        + "imágenes sueltas.");
        add("scan_source", "Source", "Source", "Origen");
        add("platen", "Vitre", "Scanner glass", "Cristal");
        add("feeder", "Chargeur automatique", "Automatic feeder", "Alimentador automático");
        add("resolution", "Résolution", "Resolution", "Resolución");
        add("color", "Couleur", "Color", "Color");
        add("grayscale", "Niveaux de gris", "Grayscale", "Escala de grises");
        add("scan_start", "Numériser", "Start scanning", "Escanear");
        add("scan_add_page", "Ajouter une page", "Add a page", "Añadir una página");
        add("scan_scanning", "Numérisation en cours…", "Scanning…", "Escaneando…");
        add("scan_sending", "Envoi de la demande à l'imprimante…",
                "Sending the request to the printer…",
                "Enviando la petición a la impresora…");
        add("scan_waiting", "En attente de la page… ça peut prendre une minute.",
                "Waiting for the page… this can take a minute.",
                "Esperando la página… puede tardar un minuto.");
        add("scan_empty_title", "Aucune page pour l'instant", "No pages yet",
                "Aún no hay páginas");
        add("scan_empty_body",
                "Pose un document sur la vitre ou dans le chargeur, puis lance la "
                        + "numérisation. Tu pourras ajouter d'autres pages avant "
                        + "d'enregistrer.",
                "Put a document on the glass or in the feeder, then start scanning. You "
                        + "can add more pages before saving.",
                "Pon un documento en el cristal o en el alimentador y empieza a "
                        + "escanear. Podrás añadir más páginas antes de guardar.");
        add("scan_pages_count", "Pages : %d", "Pages: %d", "Páginas: %d");
        add("page_n", "Page %d", "Page %d", "Página %d");
        add("scan_tap_zoom", "Touche une page pour l'agrandir.",
                "Tap a page to zoom in.", "Toca una página para ampliarla.");
        add("scan_delete_page", "Supprimer cette page", "Delete this page",
                "Eliminar esta página");
        add("scan_move_before", "Déplacer avant", "Move earlier", "Mover antes");
        add("scan_move_after", "Déplacer après", "Move later", "Mover después");
        add("scan_clear_all", "Tout effacer", "Clear all", "Borrar todo");
        add("scan_clear_confirm",
                "Effacer toutes les pages numérisées ? Elles ne sont pas encore enregistrées.",
                "Clear all scanned pages? They have not been saved yet.",
                "¿Borrar todas las páginas escaneadas? Todavía no están guardadas.");
        add("scan_save_pdf", "Enregistrer en PDF", "Save as PDF", "Guardar como PDF");
        add("scan_save_images", "Enregistrer les images", "Save images",
                "Guardar las imágenes");
        add("scan_saved_pdf", "PDF enregistré dans Téléchargements / SmartPrinter Scans.",
                "PDF saved to Downloads / SmartPrinter Scans.",
                "PDF guardado en Descargas / SmartPrinter Scans.");
        add("scan_saved_images",
                "Images enregistrées : %d, dans Téléchargements / SmartPrinter Scans.",
                "Images saved: %d, in Downloads / SmartPrinter Scans.",
                "Imágenes guardadas: %d, en Descargas / SmartPrinter Scans.");
        add("scan_error_title", "Le scan n'a pas marché", "The scan did not work",
                "El escaneo no funcionó");
        add("scan_failed",
                "Vérifie que l'imprimante est allumée, qu'aucun autre scan n'est en "
                        + "cours et que le document est bien en place, puis réessaie. Le "
                        + "diagnostic donne le détail.",
                "Check the printer is on, no other scan is running and the document is "
                        + "in place, then try again. Diagnostics has the details.",
                "Comprueba que la impresora está encendida, que no hay otro escaneo en "
                        + "curso y que el documento está bien colocado, y vuelve a "
                        + "intentarlo. El diagnóstico da los detalles.");
        add("scan_no_pages", "Numérise d'abord au moins une page.",
                "Scan at least one page first.", "Escanea primero al menos una página.");
        add("close", "Fermer", "Close", "Cerrar");

        // --------------------------------------------------------- impression
        add("print_title", "Imprimer", "Print", "Imprimir");
        add("print_subtitle",
                "Choisis un fichier, puis envoie-le directement à l'imprimante, sans "
                        + "passer par un cloud.",
                "Pick a file and send it straight to the printer, with no cloud in between.",
                "Elige un archivo y envíalo directamente a la impresora, sin pasar por "
                        + "la nube.");
        add("print_choose", "Choisir un fichier", "Choose a file", "Elegir un archivo");
        add("print_no_file", "Aucun fichier choisi.", "No file chosen.",
                "Ningún archivo elegido.");
        add("print_direct", "Imprimer en direct", "Print directly", "Imprimir directamente");
        add("print_direct_body",
                "Envoi direct à l'imprimante sur ton Wi-Fi (IPP). Aucun service "
                        + "d'impression à installer.",
                "Sends the file straight to the printer over your Wi-Fi (IPP). No print "
                        + "service to install.",
                "Envía el archivo directamente a la impresora por tu Wi-Fi (IPP). Sin "
                        + "instalar ningún servicio de impresión.");
        add("print_android", "Imprimer via Android", "Print with Android",
                "Imprimir con Android");
        add("print_android_body",
                "Passe par le système d'impression d'Android, utile si l'envoi direct "
                        + "est refusé ou pour régler plus d'options.",
                "Uses Android's own print system, handy if direct printing is refused "
                        + "or you want more options.",
                "Usa el sistema de impresión de Android, útil si el envío directo es "
                        + "rechazado o quieres más opciones.");
        add("print_sending", "Envoi à l'imprimante…", "Sending to the printer…",
                "Enviando a la impresora…");
        add("print_sent", "Envoyé. L'impression devrait démarrer.",
                "Sent. Printing should start now.",
                "Enviado. La impresión debería empezar ahora.");
        add("print_failed",
                "L'envoi n'a pas marché. Vérifie que l'imprimante est allumée et prête, "
                        + "ou essaie l'impression via Android. Le diagnostic donne le détail.",
                "Sending did not work. Check the printer is on and ready, or try "
                        + "printing with Android. Diagnostics has the details.",
                "El envío no funcionó. Comprueba que la impresora está encendida y "
                        + "lista, o prueba a imprimir con Android. El diagnóstico da los "
                        + "detalles.");
        add("print_file_types", "Formats acceptés : PDF et images.",
                "Accepted formats: PDF and images.",
                "Formatos aceptados: PDF e imágenes.");

        // ------------------------------------- contrôle avant impression
        // Un feu vert veut dire « tout répond bien maintenant », jamais une
        // garantie. Et l'appli n'envoie chaque travail qu'une seule fois.
        add("check_title", "Contrôle avant impression", "Check before printing",
                "Comprobación antes de imprimir");
        add("check_running", "Contrôle en cours…", "Checking…", "Comprobando…");
        add("check_again", "Relancer le contrôle", "Run the check again",
                "Repetir la comprobación");
        add("check_green", "Feu vert", "Green light", "Luz verde");
        add("check_orange", "Feu orange", "Amber light", "Luz ámbar");
        add("check_red", "Feu rouge", "Red light", "Luz roja");
        add("check_green_body",
                "L'imprimante répond bien, là, maintenant : connexion stable, prête et "
                        + "rien qui bloque. Ce n'est pas une garantie absolue que la page "
                        + "sortira, mais tout est au vert au moment d'envoyer.",
                "The printer is answering properly, right now: stable connection, "
                        + "ready, and nothing blocking. That can't be an absolute "
                        + "guarantee the page will come out, but everything is green at "
                        + "the moment you send it.",
                "La impresora responde bien, ahora mismo: conexión estable, lista y "
                        + "nada que bloquee. No es una garantía absoluta de que la página "
                        + "salga, pero todo está en verde en el momento de enviar.");
        add("check_orange_body",
                "L'imprimante répond, mais quelque chose mérite un coup d'œil avant "
                        + "d'envoyer (voir ci-dessous). Tu peux imprimer quand même, ou "
                        + "corriger d'abord pour ne pas risquer une page.",
                "The printer is answering, but something deserves a look before you "
                        + "send anything (see below). You can print anyway, or fix it "
                        + "first so you don't risk a page.",
                "La impresora responde, pero algo merece un vistazo antes de enviar "
                        + "nada (mira abajo). Puedes imprimir igualmente o corregirlo "
                        + "primero para no arriesgar una página.");
        add("check_red_body",
                "Mieux vaut ne rien envoyer pour l'instant : quelque chose bloque (voir "
                        + "ci-dessous). Corrige le problème sur l'imprimante, puis relance "
                        + "le contrôle.",
                "Better not to send anything yet: something is blocking (see below). "
                        + "Fix the problem on the printer, then run the check again.",
                "Mejor no enviar nada todavía: algo está bloqueando (mira abajo). "
                        + "Corrige el problema en la impresora y repite la comprobación.");
        add("check_reachable", "L'imprimante répond", "The printer is answering",
                "La impresora responde");
        add("check_unreachable", "L'imprimante ne répond pas",
                "The printer is not answering", "La impresora no responde");
        add("check_stability", "Stabilité de la connexion", "Connection stability",
                "Estabilidad de la conexión");
        add("check_stable", "Connexion stable", "Stable connection", "Conexión estable");
        add("check_unstable",
                "Connexion instable : l'imprimante répond par moments seulement. "
                        + "Rapproche-toi du Wi-Fi ou attends un peu avant d'imprimer.",
                "Unstable connection: the printer only answers some of the time. Move "
                        + "closer to the Wi-Fi or wait a bit before printing.",
                "Conexión inestable: la impresora solo responde a ratos. Acércate al "
                        + "Wi-Fi o espera un poco antes de imprimir.");
        add("check_latency", "Temps de réponse : %d ms", "Response time: %d ms",
                "Tiempo de respuesta: %d ms");
        add("check_state", "État de l'imprimante", "Printer status",
                "Estado de la impresora");
        add("check_paper_ok", "Papier : rien à signaler", "Paper: no problem reported",
                "Papel: sin problemas");
        add("check_ink_ok", "Encre : rien à signaler", "Ink: no problem reported",
                "Tinta: sin problemas");
        add("check_ink_low",
                "Encre basse : la page peut sortir pâle ou incomplète.",
                "Ink is low: the page may come out pale or incomplete.",
                "Tinta baja: la página puede salir pálida o incompleta.");
        add("check_no_blocking", "Aucun blocage signalé", "Nothing blocking reported",
                "Sin bloqueos señalados");
        add("check_waking", "Réveil de l'imprimante…", "Waking the printer…",
                "Despertando la impresora…");
        add("check_awake", "Imprimante réveillée", "Printer is awake", "Impresora despierta");
        add("check_sleeping",
                "L'imprimante dort encore : touche son écran ou son bouton pour la "
                        + "réveiller, puis relance le contrôle.",
                "The printer is still asleep: touch its screen or button to wake it, "
                        + "then run the check again.",
                "La impresora sigue dormida: toca su pantalla o su botón para "
                        + "despertarla y repite la comprobación.");
        add("check_busy",
                "L'imprimante est déjà occupée : attends la fin du travail en cours.",
                "The printer is already busy: wait for the current job to finish.",
                "La impresora ya está ocupada: espera a que termine el trabajo en curso.");
        add("check_accepting", "Elle accepte les nouveaux travaux",
                "It is accepting new jobs", "Acepta trabajos nuevos");
        add("check_not_accepting", "Elle n'accepte pas de nouveau travail pour l'instant",
                "It is not accepting new jobs right now",
                "Ahora mismo no acepta trabajos nuevos");
        add("print_blocked",
                "Impression retenue : le contrôle a trouvé un blocage. Rien n'a été "
                        + "envoyé, aucune page gâchée.",
                "Printing held back: the check found a problem. Nothing was sent, no "
                        + "page wasted.",
                "Impresión retenida: la comprobación encontró un bloqueo. No se envió "
                        + "nada, ninguna página desperdiciada.");
        add("print_anyway", "Imprimer quand même", "Print anyway", "Imprimir igualmente");
        add("print_check_first", "Contrôler d'abord", "Check first", "Comprobar primero");
        add("print_job_accepted", "Travail accepté par l'imprimante.",
                "Job accepted by the printer.", "Trabajo aceptado por la impresora.");
        add("print_job_printing", "Impression en cours…", "Printing…", "Imprimiendo…");
        add("print_job_waiting", "En attente dans l'imprimante…",
                "Waiting in the printer…", "En espera en la impresora…");
        add("print_job_done", "Terminé : la page devrait être sortie.",
                "Done: the page should be out.",
                "Terminado: la página debería haber salido.");
        add("print_job_stuck",
                "Ça n'avance plus : la page est peut-être encore en cours, ou coincée "
                        + "dans l'imprimante. Va regarder l'imprimante et son écran. "
                        + "L'app ne renverra rien toute seule, pour ne pas gâcher une "
                        + "deuxième page.",
                "It has stopped moving: the page may still be printing, or it may be "
                        + "stuck inside the printer. Go and look at the printer and its "
                        + "screen. The app will not resend anything on its own, so it "
                        + "can't waste a second page.",
                "Ya no avanza: la página puede estar imprimiéndose todavía o atascada "
                        + "dentro de la impresora. Ve a mirar la impresora y su pantalla. "
                        + "La app no reenviará nada por su cuenta, para no desperdiciar "
                        + "una segunda página.");
        add("print_job_error",
                "L'imprimante signale un problème sur ce travail. Regarde son écran : "
                        + "l'app n'a rien renvoyé.",
                "The printer reports a problem with this job. Check its screen: the app "
                        + "has not resent anything.",
                "La impresora señala un problema con este trabajo. Mira su pantalla: "
                        + "la app no ha reenviado nada.");
        add("print_job_canceled", "Travail annulé.", "Job canceled.", "Trabajo cancelado.");
        add("print_job_unknown",
                "Impossible de suivre ce travail : l'imprimante ne donne pas son état. "
                        + "Regarde si la page est sortie avant de relancer quoi que ce soit.",
                "This job can't be tracked: the printer is not reporting its status. "
                        + "Check whether the page came out before sending anything again.",
                "No se puede seguir este trabajo: la impresora no da su estado. "
                        + "Comprueba si la página salió antes de enviar nada otra vez.");
        add("print_no_resend_note",
                "L'app n'envoie chaque travail qu'une seule fois et ne réessaie jamais "
                        + "toute seule : pas de page en double.",
                "The app sends each job only once and never retries on its own: no "
                        + "duplicate pages.",
                "La app envía cada trabajo una sola vez y nunca lo reintenta por su "
                        + "cuenta: sin páginas duplicadas.");
        add("print_sending_once", "Envoi unique en cours…", "Sending once…",
                "Enviando una sola vez…");

        // ----------------------------------------------------------- réglages
        add("settings_title", "Réglages", "Settings", "Ajustes");
        add("settings_subtitle",
                "L'adresse de l'imprimante et ton forfait pages. Tout reste sur ce téléphone.",
                "The printer's address and your page plan. Everything stays on this phone.",
                "La dirección de la impresora y tu plan de páginas. Todo queda en este teléfono.");
        add("ip_label", "Adresse IP de l'imprimante", "Printer IP address",
                "Dirección IP de la impresora");
        add("ip_hint",
                "Pense à réserver cette adresse dans ta box (bail DHCP statique), "
                        + "sinon elle peut changer au redémarrage.",
                "Reserve this address in your router (static DHCP lease) if you can, "
                        + "otherwise it may change when the printer restarts.",
                "Reserva esta dirección en tu router (DHCP estático) si puedes; si no, "
                        + "puede cambiar cuando la impresora se reinicie.");
        add("ip_example", "Exemple : 192.168.1.50", "Example: 192.168.1.50",
                "Ejemplo: 192.168.1.50");
        add("plan_pages_month", "Forfait (pages par mois)", "Plan (pages per month)",
                "Plan (páginas al mes)");
        add("plan_rollover_max", "Report maximal autorisé", "Maximum rollover allowed",
                "Máximo de páginas acumulables");
        add("renewal_day", "Jour de renouvellement (1 à 28)", "Renewal day (1 to 28)",
                "Día de renovación (1 a 28)");
        add("cycle_start_counter", "Compteur du forfait au début du cycle",
                "Plan counter at the start of the cycle",
                "Contador del plan al inicio del ciclo");
        add("cycle_rollover", "Pages reportées au début de ce cycle",
                "Pages rolled over at the start of this cycle",
                "Páginas acumuladas al inicio de este ciclo");
        add("recalibrate", "Recaler : le cycle commence maintenant",
                "Recalibrate: the cycle starts now",
                "Reajustar: el ciclo empieza ahora");
        add("recalibrate_body",
                "Le solde est reconstitué depuis le compteur de l'imprimante : dis-lui "
                        + "ton forfait, puis recale-le une fois sur le portail du fabricant.",
                "The balance is rebuilt from the printer's own counter: enter your "
                        + "plan, then calibrate it once against the manufacturer's portal.",
                "El saldo se reconstruye desde el contador de la impresora: indica tu "
                        + "plan y ajústalo una vez con el portal del fabricante.");
        add("save", "Enregistrer", "Save", "Guardar");
        add("saved", "Réglages enregistrés.", "Settings saved.", "Ajustes guardados.");
        add("invalid_ip",
                "Cette adresse ne ressemble pas à une adresse IP locale. Vérifie-la sur "
                        + "l'écran de l'imprimante.",
                "That does not look like a local IP address. Check it on the printer's screen.",
                "Eso no parece una dirección IP local. Compruébala en la pantalla de "
                        + "la impresora.");
        add("safety_title", "Sécurité", "Safety", "Seguridad");
        add("safety_body",
                "Lecture seule, sauf le scan et l'impression que tu lances. Aucun "
                        + "redémarrage, aucun reset, aucun effacement, aucun compte chez "
                        + "le fabricant, aucune donnée envoyée hors de chez toi. Le "
                        + "certificat auto-signé de l'imprimante n'est accepté que pour "
                        + "l'adresse configurée ici. Ne coupe pas l'accès Internet de "
                        + "l'imprimante si tu as un forfait pages : le fabricant peut "
                        + "finir par bloquer l'impression. Ne l'expose jamais directement "
                        + "sur Internet.",
                "Read-only, except the scanning and printing you start yourself. No "
                        + "restarts, no resets, no erasing, no manufacturer account, no "
                        + "data sent out of your home. The printer's self-signed "
                        + "certificate is only accepted for the address configured here. "
                        + "Don't cut the printer's Internet access if you have a page "
                        + "plan: the manufacturer may end up blocking printing. Never "
                        + "expose it directly to the Internet.",
                "Solo lectura, salvo el escaneo y la impresión que tú lanzas. Sin "
                        + "reinicios, sin reseteos, sin borrados, sin cuenta con el "
                        + "fabricante y sin datos fuera de tu casa. El certificado "
                        + "autofirmado de la impresora solo se acepta para la dirección "
                        + "configurada aquí. No cortes el acceso a Internet de la "
                        + "impresora si tienes un plan de páginas: el fabricante puede "
                        + "acabar bloqueando la impresión. No la expongas nunca "
                        + "directamente a Internet.");
        add("language_note",
                "La langue suit celle du téléphone : français, espagnol ou anglais.",
                "The language follows your phone: French, Spanish or English.",
                "El idioma sigue el del teléfono: francés, español o inglés.");

        // --------------------------------------------------------- diagnostic
        add("diagnostic_title", "Diagnostic", "Diagnostics", "Diagnóstico");
        add("diagnostic_subtitle",
                "Teste tout ce que l'imprimante sait faire sur le réseau local et "
                        + "affiche ses réponses brutes. C'est ce rapport qu'il faut "
                        + "envoyer si quelque chose ne s'affiche pas.",
                "Tests everything the printer can do on the local network and shows its "
                        + "raw answers. This is the report to send if something is missing.",
                "Prueba todo lo que la impresora sabe hacer en la red local y muestra "
                        + "sus respuestas sin tratar. Es el informe que hay que enviar si "
                        + "algo no aparece.");
        add("diagnostic_run", "Lancer les tests", "Run the tests", "Hacer las pruebas");
        add("diagnostic_running", "Tests en cours…", "Running tests…",
                "Haciendo las pruebas…");
        add("diagnostic_copy", "Copier le rapport", "Copy the report", "Copiar el informe");
        add("diagnostic_share", "Partager le rapport", "Share the report",
                "Compartir el informe");
        add("diagnostic_copied", "Rapport copié.", "Report copied.", "Informe copiado.");
        add("diagnostic_empty", "Pas encore lancé.", "Not run yet.", "Aún no se ha hecho.");
        add("diagnostic_raw_note",
                "Ce rapport contient les réponses brutes de l'imprimante, y compris son "
                        + "adresse locale et son numéro de série, rien d'autre de "
                        + "personnel. Partage-le seulement avec une personne de confiance.",
                "This report contains the printer's raw answers, including its local "
                        + "address and serial number, and nothing else personal. Only "
                        + "share it with someone you trust.",
                "Este informe contiene las respuestas sin tratar de la impresora, "
                        + "incluidas su dirección local y su número de serie, y nada más "
                        + "personal. Compártelo solo con alguien de confianza.");

        // ---------------------------------------------------------- bienvenue
        add("welcome_title", "Bienvenue dans SmartPrinter", "Welcome to SmartPrinter",
                "Te damos la bienvenida a SmartPrinter");
        add("welcome_body",
                "Ton imprimante, en direct sur ton Wi-Fi : état, encre, scan et "
                        + "impression, sans compte et sans cloud. Indique d'abord son "
                        + "adresse IP locale.",
                "Your printer, directly over your Wi-Fi: status, ink, scanning and "
                        + "printing, with no account and no cloud. First, enter its local "
                        + "IP address.",
                "Tu impresora, directamente por tu Wi-Fi: estado, tinta, escaneo e "
                        + "impresión, sin cuenta y sin nube. Primero indica su dirección "
                        + "IP local.");
        add("welcome_start", "Enregistrer et continuer", "Save and continue",
                "Guardar y continuar");
        add("welcome_ip_help",
                "Tu trouves l'adresse dans les réglages réseau de l'imprimante, sur son "
                        + "écran, ou dans l'interface de ta box. Elle reste uniquement "
                        + "sur ce téléphone.",
                "You'll find the address in the printer's network settings, on its "
                        + "screen, or in your router's interface. It stays only on this phone.",
                "Encontrarás la dirección en los ajustes de red de la impresora, en su "
                        + "pantalla o en la interfaz de tu router. Queda solo en este teléfono.");

        // -------------------------------------------------------------- divers
        add("more_title", "Plus", "More", "Más");
        add("about_title", "À propos", "About", "Acerca de");
        add("about_body",
                "SmartPrinter parle directement à ton imprimante sur ton réseau local : "
                        + "aucun compte, aucun cloud, aucune donnée envoyée ailleurs. "
                        + "Lecture seule, sauf le scan et l'impression que tu lances "
                        + "toi-même.",
                "SmartPrinter talks directly to your printer on your local network: no "
                        + "account, no cloud, no data sent anywhere else. Read-only, "
                        + "except the scanning and printing you start yourself.",
                "SmartPrinter habla directamente con tu impresora en tu red local: sin "
                        + "cuenta, sin nube y sin datos a ningún otro sitio. Solo lectura, "
                        + "salvo el escaneo y la impresión que tú lanzas.");
        add("version", "Version %s", "Version %s", "Versión %s");
        add("common_cancel", "Annuler", "Cancel", "Cancelar");
        add("common_ok", "OK", "OK", "Aceptar");
        add("common_delete", "Supprimer", "Delete", "Eliminar");
        add("common_share", "Partager", "Share", "Compartir");
        add("common_retry", "Réessayer", "Try again", "Reintentar");
        add("common_error", "Quelque chose n'a pas marché.", "Something went wrong.",
                "Algo salió mal.");
        add("common_done", "Terminé", "Done", "Listo");
        add("common_back", "Retour", "Back", "Atrás");

        // ------------------------------- états et alertes (voir StatusText)
        add("st_ready", "Prête à imprimer", "Ready to print", "Lista para imprimir");
        add("st_sleep", "En veille : elle se réveillera au premier travail.",
                "Asleep: it will wake up for the next job.",
                "En reposo: se despertará con el siguiente trabajo.");
        add("st_off", "Éteinte", "Switched off", "Apagada");
        add("st_offline", "Injoignable sur le réseau.", "Unreachable on the network.",
                "No se encuentra en la red.");
        add("st_printing", "Impression en cours…", "Printing…", "Imprimiendo…");
        add("st_scanning", "Numérisation en cours…", "Scanning…", "Escaneando…");
        add("st_copying", "Copie en cours…", "Copying…", "Copiando…");
        add("st_busy", "Occupée…", "Busy…", "Ocupada…");
        add("st_waiting", "Travail en attente.", "Job waiting.", "Trabajo en espera.");
        add("st_warming", "Démarrage ou chauffe en cours…",
                "Starting up or warming up…", "Arrancando o calentándose…");
        add("st_updating", "Mise à jour en cours : ne l'éteins pas.",
                "Updating: don't switch it off.", "Actualizándose: no la apagues.");
        add("st_cleaning", "Entretien en cours (nettoyage ou alignement)…",
                "Maintenance running (cleaning or alignment)…",
                "Mantenimiento en curso (limpieza o alineación)…");
        add("st_testing", "Auto-test en cours…", "Self-test running…",
                "Autoprueba en curso…");
        add("st_cancelling", "Annulation en cours…", "Canceling…", "Cancelando…");
        add("st_cancelled", "Travail annulé.", "Job canceled.", "Trabajo cancelado.");
        add("st_paused", "En pause.", "Paused.", "En pausa.");
        add("st_stopped", "Arrêtée : regarde son écran, quelque chose la bloque.",
                "Stopped: check its screen, something is blocking it.",
                "Parada: mira su pantalla, algo la bloquea.");
        add("st_intervention", "Elle attend une action de ta part : regarde son écran.",
                "It is waiting for you to do something: check its screen.",
                "Espera que hagas algo: mira su pantalla.");
        add("st_done", "Travail terminé.", "Job finished.", "Trabajo terminado.");
        add("st_door_open", "Capot ou porte ouvert : referme-le bien.",
                "A cover or door is open: close it properly.",
                "Una tapa o puerta está abierta: ciérrala bien.");
        add("st_paper_jam", "Bourrage papier : retire doucement la feuille coincée.",
                "Paper jam: gently pull out the stuck sheet.",
                "Atasco de papel: saca con cuidado la hoja atascada.");
        add("st_scanner_jam",
                "Document coincé dans le scanner ou le chargeur : retire-le doucement.",
                "Document stuck in the scanner or feeder: pull it out gently.",
                "Documento atascado en el escáner o el alimentador: sácalo con cuidado.");
        add("st_adf_empty",
                "Aucun document à numériser : pose-le sur la vitre ou dans le chargeur.",
                "No document to scan: put it on the glass or in the feeder.",
                "No hay documento que escanear: ponlo en el cristal o en el alimentador.");
        add("st_out_of_paper", "Plus de papier : recharge le bac.",
                "Out of paper: refill the tray.", "Sin papel: rellena la bandeja.");
        add("st_paper_low", "Papier bientôt épuisé.", "Paper is running low.",
                "El papel se está acabando.");
        add("st_tray_missing", "Bac papier absent ou mal enfoncé.",
                "Paper tray missing or not pushed in properly.",
                "Bandeja de papel ausente o mal encajada.");
        add("st_paper_mismatch",
                "Le papier chargé ne correspond pas à la demande (taille ou type).",
                "The loaded paper does not match the job (size or type).",
                "El papel cargado no coincide con el trabajo (tamaño o tipo).");
        add("st_output_full", "Bac de sortie plein ou absent : libère-le.",
                "Output tray full or missing: clear it.",
                "Bandeja de salida llena o ausente: vacíala.");
        add("st_ink_low", "Encre basse : prévois une cartouche.",
                "Ink is low: plan for a new cartridge.",
                "Tinta baja: prepara un cartucho nuevo.");
        add("st_ink_empty", "Cartouche vide : remplace-la.",
                "Cartridge empty: replace it.", "Cartucho vacío: cámbialo.");
        add("st_cartridge_missing", "Cartouche absente ou mal enclenchée.",
                "Cartridge missing or not seated properly.",
                "Cartucho ausente o mal encajado.");
        add("st_cartridge_incompatible", "Cartouche non reconnue ou incompatible.",
                "Cartridge not recognized or incompatible.",
                "Cartucho no reconocido o incompatible.");
        add("st_cartridge_error",
                "Problème de cartouche : retire-la puis remets-la, et regarde l'écran "
                        + "de l'imprimante.",
                "Cartridge problem: take it out, put it back, and check the printer's screen.",
                "Problema con un cartucho: sácalo, vuelve a ponerlo y mira la pantalla "
                        + "de la impresora.");
        add("st_printhead", "Problème de tête d'impression.", "Printhead problem.",
                "Problema con el cabezal de impresión.");
        add("st_scanner_error", "Problème de scanner.", "Scanner problem.",
                "Problema con el escáner.");
        add("st_maintenance",
                "Entretien nécessaire (kit d'entretien ou encre usagée).",
                "Maintenance needed (maintenance kit or waste ink).",
                "Mantenimiento necesario (kit de mantenimiento o tinta residual).");
        add("st_cooling", "Trop chaude : elle refroidit, laisse-lui un moment.",
                "Too hot: it is cooling down, give it a moment.",
                "Demasiado caliente: se está enfriando, dale un momento.");
        add("st_memory_full", "Mémoire de l'imprimante pleine.", "Printer memory full.",
                "Memoria de la impresora llena.");
        add("st_network", "Problème de connexion réseau de l'imprimante.",
                "The printer has a network connection problem.",
                "La impresora tiene un problema de conexión de red.");
        add("st_error", "L'imprimante signale une erreur : regarde son écran.",
                "The printer reports an error: check its screen.",
                "La impresora señala un error: mira su pantalla.");
        add("st_warning", "L'imprimante signale un avertissement : regarde son écran.",
                "The printer reports a warning: check its screen.",
                "La impresora señala un aviso: mira su pantalla.");
        add("st_unknown", "État signalé par l'imprimante — voir le diagnostic pour le détail.",
                "Status reported by the printer — see diagnostics for details.",
                "Estado señalado por la impresora: mira el diagnóstico para los detalles.");
        add("st_alert_unknown",
                "Alerte signalée par l'imprimante — regarde son écran, et le diagnostic "
                        + "pour le détail.",
                "Alert reported by the printer — check its screen, and diagnostics for details.",
                "Alerta señalada por la impresora: mira su pantalla y el diagnóstico "
                        + "para los detalles.");
        add("st_not_reported", "État non communiqué par l'imprimante.",
                "The printer does not report its status.",
                "La impresora no comunica su estado.");

        // ------------------------------------------- cartouches et couleurs
        add("inkstate_ok", "En bon état", "OK", "En buen estado");
        add("inkstate_full", "Pleine", "Full", "Llena");
        add("inkstate_very_low", "Très bas", "Very low", "Muy bajo");
        add("inkstate_empty", "Vide", "Empty", "Vacía");
        add("inkstate_missing", "Absente ou mal enclenchée",
                "Missing or not seated properly", "Ausente o mal encajado");
        add("inkstate_incompatible", "Non reconnue ou incompatible",
                "Not recognized or incompatible", "No reconocido o incompatible");
        add("inkstate_expired", "Expirée", "Expired", "Caducado");
        add("inkstate_error", "Problème signalé", "Problem reported", "Problema señalado");
        add("inkstate_used", "Déjà utilisée ou rechargée", "Previously used or refilled",
                "Ya usado o rellenado");
        add("color_black", "Noir", "Black", "Negro");
        add("color_color", "Couleur", "Color", "Color");
        add("color_cyan", "Cyan", "Cyan", "Cian");
        add("color_magenta", "Magenta", "Magenta", "Magenta");
        add("color_yellow", "Jaune", "Yellow", "Amarillo");
        add("color_gray", "Gris", "Gray", "Gris");
        add("color_photo", "Photo", "Photo", "Foto");
        add("color_light_cyan", "Cyan clair", "Light cyan", "Cian claro");
        add("color_light_magenta", "Magenta clair", "Light magenta", "Magenta claro");
        add("color_matte_black", "Noir mat", "Matte black", "Negro mate");
        add("color_cartridge", "Cartouche", "Cartridge", "Cartucho");

        // ---------------------------------------------------------- erreurs
        add("err_timeout",
                "L'imprimante n'a pas répondu à temps. Vérifie qu'elle est allumée et "
                        + "sur le même Wi-Fi, puis réessaie.",
                "The printer did not answer in time. Check it is on and on the same "
                        + "Wi-Fi, then try again.",
                "La impresora no respondió a tiempo. Comprueba que está encendida y en "
                        + "la misma red Wi-Fi, y vuelve a intentarlo.");
        add("err_connect_refused",
                "L'imprimante a refusé la connexion : elle est peut-être éteinte, en "
                        + "veille profonde, ou l'adresse n'est pas la bonne.",
                "The printer refused the connection: it may be off, in deep sleep, or "
                        + "the address may be wrong.",
                "La impresora rechazó la conexión: puede estar apagada, en reposo "
                        + "profundo, o la dirección puede no ser la correcta.");
        add("err_unknown_host",
                "Adresse introuvable sur ton réseau. Vérifie l'adresse IP dans les réglages.",
                "That address can't be found on your network. Check the IP address in Settings.",
                "Esa dirección no se encuentra en tu red. Comprueba la dirección IP en Ajustes.");
        add("err_unreachable",
                "Réseau local injoignable : ton téléphone n'est peut-être pas sur le bon "
                        + "Wi-Fi, ou un VPN isole le réseau local.",
                "Local network unreachable: your phone may not be on the right Wi-Fi, "
                        + "or a VPN may be blocking the local network.",
                "Red local inalcanzable: puede que tu teléfono no esté en la red Wi-Fi "
                        + "correcta o que una VPN aísle la red local.");
        add("err_ssl",
                "Connexion sécurisée refusée par l'imprimante. Le diagnostic donne le détail.",
                "The printer refused the secure connection. Diagnostics has the details.",
                "La impresora rechazó la conexión segura. El diagnóstico da los detalles.");
        add("err_reset",
                "La connexion a été coupée en cours de route. Réessaie dans un moment.",
                "The connection was cut off along the way. Try again in a moment.",
                "La conexión se cortó por el camino. Vuelve a intentarlo en un momento.");
        add("err_address",
                "Cette adresse n'est pas utilisable. Vérifie-la dans les réglages.",
                "That address can't be used. Check it in Settings.",
                "Esa dirección no se puede usar. Compruébala en Ajustes.");
        add("err_busy",
                "L'imprimante est occupée ou pas prête : attends un peu, puis réessaie.",
                "The printer is busy or not ready: wait a bit, then try again.",
                "La impresora está ocupada o no está lista: espera un poco y vuelve a intentarlo.");
        add("err_forbidden",
                "L'imprimante demande une autorisation que l'app n'a pas. Regarde ses "
                        + "réglages sur son écran.",
                "The printer is asking for permission the app does not have. Check its "
                        + "settings on its screen.",
                "La impresora pide un permiso que la app no tiene. Mira sus ajustes en "
                        + "su pantalla.");
        add("err_request_refused",
                "L'imprimante a refusé la demande : elle est peut-être occupée, ou "
                        + "quelque chose la bloque. Regarde son écran.",
                "The printer refused the request: it may be busy, or something may be "
                        + "blocking it. Check its screen.",
                "La impresora rechazó la petición: puede estar ocupada o algo puede "
                        + "estar bloqueándola. Mira su pantalla.");
        add("err_expired", "Le travail a expiré avant d'être récupéré. Relance-le.",
                "The job expired before it could be picked up. Start it again.",
                "El trabajo caducó antes de poder recogerse. Lánzalo otra vez.");
        add("err_network",
                "Problème de connexion avec l'imprimante. Vérifie le Wi-Fi, puis réessaie.",
                "Connection problem with the printer. Check the Wi-Fi, then try again.",
                "Problema de conexión con la impresora. Comprueba el Wi-Fi y vuelve a intentarlo.");
        add("err_generic", "Quelque chose n'a pas marché. Le diagnostic donne le détail.",
                "Something went wrong. Diagnostics has the details.",
                "Algo salió mal. El diagnóstico da los detalles.");
    }
}
