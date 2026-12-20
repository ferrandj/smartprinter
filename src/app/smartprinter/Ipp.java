package app.smartprinter;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Client IPP 1.1 minimal, écrit depuis la spécification (RFC 8010/8011).
 *
 * Trois opérations seulement :
 *  - Get-Printer-Attributes (0x000B), lecture, pour le diagnostic ;
 *  - Print-Job (0x0002), envoi d'un document PDF ou JPEG ;
 *  - Get-Job-Attributes (0x0009), lecture, pour suivre un job déjà envoyé.
 * Aucune opération d'administration (pause, purge, redémarrage, reprise…).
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

    // ======================================================================
    // Ajouts v2 (contrôle pré-impression) : rien ci-dessus n'a changé de
    // comportement. Même forme de requête que la v1 éprouvée sur la vraie
    // imprimante, seuls le délai et une opération de lecture s'ajoutent.
    // ======================================================================

    /**
     * Get-Printer-Attributes avec délai explicite. Octets identiques à
     * {@link #getPrinterAttributes(String)} : on ne demande pas une liste
     * d'attributs restreinte, la requête complète est celle qui a déjà
     * répondu sur l'imprimante réelle.
     */
    public static Net.Resp getPrinterAttributes(String ip, int timeoutMs) throws Exception {
        ByteArrayOutputStream o = header(0x000B, printerUri(ip));
        o.write(0x03);         // end-of-attributes-tag
        return Net.request("POST", "http://" + ip + ":631/ipp/print",
                o.toByteArray(), "application/ipp", ip, timeoutMs);
    }

    private static void attrInt(ByteArrayOutputStream o, String name, int value) {
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        o.write(0x21);         // integer
        u16(o, n.length);
        o.write(n, 0, n.length);
        u16(o, 4);
        u32(o, value);
    }

    /**
     * Get-Job-Attributes (0x0009), lecture seule : état d'un job déjà
     * accepté, désigné par printer-uri + job-id (RFC 8011 §4.3.4).
     * Ne renvoie, ne relance et n'annule jamais rien.
     */
    public static Net.Resp getJobAttributes(String ip, int jobId, int timeoutMs) throws Exception {
        ByteArrayOutputStream o = header(0x0009, printerUri(ip));
        attrInt(o, "job-id", jobId);
        o.write(0x03);         // end-of-attributes-tag
        return Net.request("POST", "http://" + ip + ":631/ipp/print",
                o.toByteArray(), "application/ipp", ip, timeoutMs);
    }

    public static Net.Resp getJobAttributes(String ip, int jobId) throws Exception {
        return getJobAttributes(ip, jobId, 10000);
    }

    /** Statut IPP de la famille « successful » (0x0000 à 0x00FF). */
    public static boolean isSuccess(int code) {
        return code >= 0x0000 && code <= 0x00FF;
    }

    /** Une valeur d'attribut : numérique (integer/enum/boolean) ou texte. */
    public static final class Value {
        public int tag;
        public boolean numeric;
        public int number;
        public String text = "";
    }

    /**
     * Attributs structurés d'une réponse IPP. Les attributs à valeurs
     * multiples (printer-state-reasons, marker-levels…) gardent toutes
     * leurs valeurs, dans l'ordre. Un attribut absent rend null / liste
     * vide : « absent » ne doit jamais se confondre avec « 0 » ou « faux »,
     * c'est toute la différence entre « encre vide » et « encre inconnue ».
     */
    public static final class Attrs {
        public int status = -1;
        /** Vrai si la balise de fin d'attributs (0x03) a été vue. */
        public boolean wellFormed = false;
        public final Map<String, List<Value>> map = new LinkedHashMap<String, List<Value>>();

        public boolean has(String name) {
            List<Value> v = map.get(name);
            return v != null && !v.isEmpty();
        }

        /** Premier integer/enum, ou null si absent ou non numérique. */
        public Integer integer(String name) {
            List<Value> v = map.get(name);
            if (v == null) return null;
            for (Value x : v) if (x.numeric && x.tag != 0x22) return Integer.valueOf(x.number);
            return null;
        }

        public int integer(String name, int defaut) {
            Integer v = integer(name);
            return v == null ? defaut : v.intValue();
        }

        /** Premier boolean, ou null si absent. */
        public Boolean bool(String name) {
            List<Value> v = map.get(name);
            if (v == null) return null;
            for (Value x : v) if (x.tag == 0x22) return Boolean.valueOf(x.number != 0);
            return null;
        }

        public String string(String name) {
            List<Value> v = map.get(name);
            return (v == null || v.isEmpty()) ? "" : v.get(0).text;
        }

        public List<String> strings(String name) {
            List<String> out = new ArrayList<String>();
            List<Value> v = map.get(name);
            if (v != null) for (Value x : v) if (!x.numeric) out.add(x.text);
            return out;
        }

        public List<Integer> integers(String name) {
            List<Integer> out = new ArrayList<Integer>();
            List<Value> v = map.get(name);
            if (v != null) for (Value x : v) if (x.numeric && x.tag != 0x22) out.add(Integer.valueOf(x.number));
            return out;
        }
    }

    /**
     * Parseur structuré (RFC 8010). Tolérant mais honnête : une réponse
     * tronquée rend ce qui a été lu avec wellFormed=false, elle n'invente
     * rien. Points délicats traités :
     *  - valeurs multiples : nom vide = suite de l'attribut précédent ;
     *  - collections (0x34 … 0x37, membres 0x4A) : traversées sans être
     *    stockées, sinon un membre « media-size » écraserait un attribut
     *    de premier niveau et la lecture se désalignerait ;
     *  - valeurs hors bande (unsupported 0x10, unknown 0x12, no-value
     *    0x13…) : non stockées, l'attribut est donc « absent » ;
     *  - dateTime, resolution, rangeOfInteger : gardés en texte illisible
     *    plutôt qu'en faux nombre.
     */
    public static Attrs parse(byte[] body) {
        Attrs a = new Attrs();
        if (body == null || body.length < 8) return a;
        a.status = statusCode(body);
        int i = 8;
        String lastName = "";
        int collectionDepth = 0;
        while (i < body.length) {
            int tag = body[i++] & 0xFF;
            if (tag == 0x03) {                  // fin des attributs
                a.wellFormed = true;
                break;
            }
            if (tag >= 0x01 && tag <= 0x0F) {   // début de groupe
                lastName = "";
                collectionDepth = 0;
                continue;
            }
            if (i + 2 > body.length) break;
            int nameLen = ((body[i] & 0xFF) << 8) | (body[i + 1] & 0xFF);
            i += 2;
            if (i + nameLen + 2 > body.length) break;
            String name = new String(body, i, nameLen, StandardCharsets.UTF_8);
            i += nameLen;
            int valLen = ((body[i] & 0xFF) << 8) | (body[i + 1] & 0xFF);
            i += 2;
            if (i + valLen > body.length) break;
            int at = i;
            i += valLen;

            if (tag == 0x34) {                  // begCollection
                if (collectionDepth == 0 && !name.isEmpty()) lastName = name;
                collectionDepth++;
                continue;
            }
            if (tag == 0x37) {                  // endCollection
                if (collectionDepth > 0) collectionDepth--;
                continue;
            }
            if (collectionDepth > 0) continue;  // membres : ignorés, pas désalignés
            if (tag >= 0x10 && tag <= 0x1F) {   // hors bande : pas de valeur
                if (!name.isEmpty()) lastName = name;
                continue;
            }
            if (!name.isEmpty()) lastName = name;
            if (lastName.isEmpty()) continue;

            Value v = new Value();
            v.tag = tag;
            if ((tag == 0x21 || tag == 0x23) && valLen == 4) {   // integer / enum
                v.numeric = true;
                v.number = ((body[at] & 0xFF) << 24) | ((body[at + 1] & 0xFF) << 16)
                        | ((body[at + 2] & 0xFF) << 8) | (body[at + 3] & 0xFF);
                v.text = String.valueOf(v.number);
            } else if (tag == 0x22 && valLen >= 1) {              // boolean
                v.numeric = true;
                v.number = body[at] != 0 ? 1 : 0;
                v.text = v.number != 0 ? "true" : "false";
            } else {
                v.text = new String(body, at, valLen, StandardCharsets.UTF_8)
                        .replaceAll("[\\p{Cntrl}]", "·").trim();
            }
            List<Value> list = a.map.get(lastName);
            if (list == null) {
                list = new ArrayList<Value>();
                a.map.put(lastName, list);
            }
            list.add(v);
        }
        return a;
    }
}
