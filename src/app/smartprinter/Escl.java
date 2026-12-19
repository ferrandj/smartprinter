package app.smartprinter;

import java.nio.charset.StandardCharsets;

/**
 * Numérisation eSCL (protocole de scan réseau HP / Mopria), réécrite depuis
 * le comportement public du protocole.
 *
 * Déroulé : POST /eSCL/ScanJobs avec les réglages, l'imprimante répond 201
 * avec l'URL du travail dans l'en-tête Location, puis on récupère la page
 * sur &lt;travail&gt;/NextDocument en réessayant pendant que le scanner travaille.
 *
 * Les firmwares divergent sur le nom du champ de format
 * (scan:DocumentFormatExt récent, pwg:DocumentFormat ancien) : on tente le
 * premier, puis le second si l'imprimante refuse.
 */
public final class Escl {

    public interface Progress {
        void on(String message);
    }

    private Escl() {}

    public static Net.Resp capabilities(String ip) throws Exception {
        return Net.get("http://" + ip + "/eSCL/ScannerCapabilities", ip);
    }

    public static Net.Resp status(String ip) throws Exception {
        return Net.get("http://" + ip + "/eSCL/ScannerStatus", ip);
    }

    private static String settingsXml(String source, int dpi, boolean color,
                                      String mime, boolean formatExt) {
        // Zone A4 exprimée en 1/300 de pouce, l'unité d'eSCL.
        int width = 2480;
        int height = 3508;
        StringBuilder s = new StringBuilder();
        s.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        s.append("<scan:ScanSettings xmlns:scan=\"http://schemas.hp.com/imaging/escl/2011/05/03\"");
        s.append(" xmlns:pwg=\"http://www.pwg.org/schemas/2010/12/sm\">");
        s.append("<pwg:Version>2.0</pwg:Version>");
        s.append("<scan:Intent>Document</scan:Intent>");
        s.append("<pwg:ScanRegions><pwg:ScanRegion>");
        s.append("<pwg:XOffset>0</pwg:XOffset><pwg:YOffset>0</pwg:YOffset>");
        s.append("<pwg:Width>").append(width).append("</pwg:Width>");
        s.append("<pwg:Height>").append(height).append("</pwg:Height>");
        s.append("<pwg:ContentRegionUnits>escl:ThreeHundredthsOfInches</pwg:ContentRegionUnits>");
        s.append("</pwg:ScanRegion></pwg:ScanRegions>");
        s.append("<pwg:InputSource>").append(source).append("</pwg:InputSource>");
        if (formatExt) {
            s.append("<scan:DocumentFormatExt>").append(mime).append("</scan:DocumentFormatExt>");
        } else {
            s.append("<pwg:DocumentFormat>").append(mime).append("</pwg:DocumentFormat>");
        }
        s.append("<scan:ColorMode>").append(color ? "RGB24" : "Grayscale8").append("</scan:ColorMode>");
        s.append("<scan:XResolution>").append(dpi).append("</scan:XResolution>");
        s.append("<scan:YResolution>").append(dpi).append("</scan:YResolution>");
        s.append("</scan:ScanSettings>");
        return s.toString();
    }

    /**
     * @param source "Platen" (vitre) ou "Feeder" (chargeur)
     * @param mime   "application/pdf" ou "image/jpeg"
     * @return le document numérisé
     */
    public static byte[] scan(String ip, String source, int dpi, boolean color,
                              String mime, Progress progress) throws Exception {
        Net.Resp created = null;
        String lastError = "";
        for (int attempt = 0; attempt < 2; attempt++) {
            boolean formatExt = attempt == 0;
            if (progress != null) progress.on(attempt == 0
                    ? "Envoi de la demande de scan…"
                    : "Refusé, nouvel essai avec l'ancien champ de format…");
            byte[] body = settingsXml(source, dpi, color, mime, formatExt)
                    .getBytes(StandardCharsets.UTF_8);
            created = Net.request("POST", "http://" + ip + "/eSCL/ScanJobs", body,
                    "text/xml", ip, 20000);
            if (created.code == 201 || created.code == 200) break;
            lastError = "HTTP " + created.code + " " + PrinterApi.truncate(created.text(), 300);
            created = null;
        }
        if (created == null) {
            throw new Exception("L'imprimante a refusé le scan (" + lastError
                    + "). Vérifie qu'elle est allumée, qu'aucun scan n'est en cours, "
                    + "et regarde l'écran Diagnostic.");
        }
        String location = created.header("Location");
        if (location == null || location.isEmpty()) {
            throw new Exception("Scan accepté mais aucune URL de travail renvoyée (HTTP "
                    + created.code + ").");
        }
        if (location.startsWith("/")) location = "http://" + ip + location;
        String next = location.endsWith("/") ? location + "NextDocument"
                : location + "/NextDocument";

        // Le scanner met de quelques secondes à une minute : 404/503/409
        // signifient « pas encore prêt » selon les firmwares.
        long deadline = System.currentTimeMillis() + 180000;
        int tries = 0;
        while (System.currentTimeMillis() < deadline) {
            tries++;
            if (progress != null) progress.on("Numérisation en cours… (" + tries + ")");
            Net.Resp doc;
            try {
                doc = Net.request("GET", next, null, null, ip, 60000);
            } catch (Exception e) {
                Thread.sleep(2000);
                continue;
            }
            if (doc.ok() && doc.body.length > 0) return doc.body;
            if (doc.code == 410) {
                throw new Exception("Le travail de scan a expiré avant la récupération.");
            }
            Thread.sleep(2000);
        }
        throw new Exception("Délai dépassé : le document n'est pas arrivé en 3 minutes.");
    }
}
