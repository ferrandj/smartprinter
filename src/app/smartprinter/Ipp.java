package app.smartprinter;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Client IPP 1.1 minimal, écrit depuis la spécification (RFC 8010/8011).
 *
 * Deux opérations seulement :
 *  - Get-Printer-Attributes (0x000B), lecture, pour le diagnostic ;
 *  - Print-Job (0x0002), envoi d'un document PDF ou JPEG.
 * Aucune opération d'administration (pause, purge, redémarrage…).
 */
public final class Ipp {

    private Ipp() {}

    private static void u16(ByteArrayOutputStream o, int v) {
        o.write((v >> 8) & 0xFF);
        o.write(v & 0xFF);
    }

    private static void u32(ByteArrayOutputStream o, int v) {
        o.write((v >> 24) & 0xFF);
        o.write((v >> 16) & 0xFF);
        o.write((v >> 8) & 0xFF);
        o.write(v & 0xFF);
    }

    private static void attr(ByteArrayOutputStream o, int tag, String name, String value) {
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        byte[] v = value.getBytes(StandardCharsets.UTF_8);
        o.write(tag);
        u16(o, n.length);
        o.write(n, 0, n.length);
        u16(o, v.length);
        o.write(v, 0, v.length);
    }

    private static ByteArrayOutputStream header(int operation, String printerUri) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(1);            // version majeure
        o.write(1);            // version mineure
        u16(o, operation);
        u32(o, 1);             // request-id
        o.write(0x01);         // operation-attributes-tag
        attr(o, 0x47, "attributes-charset", "utf-8");
        attr(o, 0x48, "attributes-natural-language", "fr-fr");
        attr(o, 0x45, "printer-uri", printerUri);
        attr(o, 0x42, "requesting-user-name", "smartprinter");
        return o;
    }

    public static String printerUri(String ip) {
        return "ipp://" + ip + "/ipp/print";
    }

    public static Net.Resp getPrinterAttributes(String ip) throws Exception {
        ByteArrayOutputStream o = header(0x000B, printerUri(ip));
        o.write(0x03);         // end-of-attributes-tag
        return Net.request("POST", "http://" + ip + ":631/ipp/print",
                o.toByteArray(), "application/ipp", ip, 10000);
    }

    /** @param format "application/pdf" ou "image/jpeg" */
    public static Net.Resp printJob(String ip, byte[] document, String format,
                                    String jobName) throws Exception {
        ByteArrayOutputStream o = header(0x0002, printerUri(ip));
        attr(o, 0x42, "job-name", jobName == null ? "SmartPrinter" : jobName);
        attr(o, 0x49, "document-format", format);
        o.write(0x03);
        o.write(document, 0, document.length);
        return Net.request("POST", "http://" + ip + ":631/ipp/print",
                o.toByteArray(), "application/ipp", ip, 120000);
    }

    /** Code de statut IPP (octets 2-3), -1 si réponse illisible. */
    public static int statusCode(byte[] body) {
        if (body == null || body.length < 8) return -1;
        return ((body[2] & 0xFF) << 8) | (body[3] & 0xFF);
    }

    public static String statusText(int code) {
        if (code == 0x0000) return "succès";
        if (code == 0x0001) return "succès (attributs ignorés ou substitués)";
        if (code == 0x0002) return "succès (attributs en conflit)";
        if (code == 0x0400) return "requête invalide";
        if (code == 0x0401) return "non autorisé";
        if (code == 0x0403) return "non authentifié";
        if (code == 0x0406) return "imprimante introuvable à cette URI";
        if (code == 0x040A) return "format de document non accepté";
        if (code == 0x040C) return "attributs ou valeurs non pris en charge";
        if (code == 0x0501) return "opération non prise en charge";
        if (code == 0x0506) return "imprimante pas prête";
        if (code < 0) return "réponse illisible";
        return "code 0x" + Integer.toHexString(code);
    }

    /**
     * Extraction lisible des attributs d'une réponse IPP : on parcourt les
     * enregistrements tag / nom / valeur et on ne garde que le texte.
     */
    public static String describe(byte[] body, int maxChars) {
        if (body == null || body.length < 8) return "(réponse vide ou trop courte)";
        StringBuilder sb = new StringBuilder();
        sb.append("Statut IPP : ").append(statusText(statusCode(body)))
                .append(" (0x").append(Integer.toHexString(statusCode(body))).append(")\n");
        int i = 8;
        String lastName = "";
        while (i < body.length) {
            int tag = body[i++] & 0xFF;
            if (tag == 0x03) break;                 // fin des attributs
            if (tag >= 0x01 && tag <= 0x0F) continue; // début de groupe
            if (i + 2 > body.length) break;
            int nameLen = ((body[i] & 0xFF) << 8) | (body[i + 1] & 0xFF);
            i += 2;
            if (i + nameLen + 2 > body.length) break;
            String name = new String(body, i, nameLen, StandardCharsets.UTF_8);
            i += nameLen;
            int valLen = ((body[i] & 0xFF) << 8) | (body[i + 1] & 0xFF);
            i += 2;
            if (i + valLen > body.length) break;
            String value;
            if (tag == 0x21 && valLen == 4) {       // integer
                int v = ((body[i] & 0xFF) << 24) | ((body[i + 1] & 0xFF) << 16)
                        | ((body[i + 2] & 0xFF) << 8) | (body[i + 3] & 0xFF);
                value = String.valueOf(v);
            } else if (tag == 0x22 && valLen == 1) { // boolean
                value = body[i] != 0 ? "oui" : "non";
            } else if (tag == 0x23 && valLen == 4) { // enum
                int v = ((body[i] & 0xFF) << 24) | ((body[i + 1] & 0xFF) << 16)
                        | ((body[i + 2] & 0xFF) << 8) | (body[i + 3] & 0xFF);
                value = "enum " + v;
            } else {
                value = new String(body, i, valLen, StandardCharsets.UTF_8)
                        .replaceAll("[\\p{Cntrl}]", "·");
            }
            i += valLen;
            if (!name.isEmpty()) lastName = name;
            sb.append(name.isEmpty() ? "    " : lastName + " = ").append(value).append('\n');
            if (sb.length() > maxChars) {
                sb.append("… [tronqué]\n");
                break;
            }
        }
        return sb.toString();
    }
}
