package app.smartprinter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lecture des informations de l'imprimante, en local uniquement.
 *
 * Deux dialectes existent selon le firmware HP :
 *  - LEDM : XML en HTTP sous /DevMgmt/*.xml (firmwares classiques) ;
 *  - CDM  : JSON en HTTPS sous /cdm/... (firmwares HP+ récents).
 * On essaie les deux et on fusionne ce qui répond. Lecture seule : que des
 * GET, jamais de redémarrage, de reset réseau ou d'effacement.
 *
 * Le parsage est volontairement tolérant (noms de balises/clés recherchés
 * sans tenir compte des espaces de noms ni de la structure exacte), parce
 * que la structure varie d'un firmware à l'autre et qu'aucun test n'a encore
 * été fait sur l'imprimante cible. L'écran Diagnostic montre les réponses
 * brutes pour pouvoir ajuster ensuite.
 */
public final class PrinterApi {

    public static final String[] LEDM_PATHS = {
            "/DevMgmt/ProductConfigDyn.xml",
            "/DevMgmt/ProductUsageDyn.xml",
            "/DevMgmt/ConsumableConfigDyn.xml",
            "/DevMgmt/ProductStatusDyn.xml",
            "/DevMgmt/DiscoveryTree.xml"
    };

    public static final String[] CDM_PATHS = {
            "/cdm/servicesDiscovery",
            "/cdm/system/v1/status",
            "/cdm/alert/v1/alerts",
            "/cdm/supply/v1/suppliesPublic",
            "/cdm/deviceUsage/v1/lifetimeCounters"
    };

    public static final class Ink {
        public String label = "Cartouche";
        public int percent = -1;
        public String pagesRemaining = "";
        public String state = "";
    }

    public static final class Info {
        public boolean reachable = false;
        public String model = "";
        public String serial = "";
        public String firmware = "";
        public String status = "";
        public List<String> alerts = new ArrayList<String>();
        public List<Ink> inks = new ArrayList<Ink>();
        public long totalPages = -1;
        public long colorPages = -1;
        public long monoPages = -1;
        /** Compteur cumulé d'abonnement (Instant Ink), -1 si non exposé. */
        public long subscriptionPages = -1;
        public boolean ledmOk = false;
        public boolean cdmOk = false;
        public List<String> errors = new ArrayList<String>();
        public Map<String, String> raw = new LinkedHashMap<String, String>();
    }

    private PrinterApi() {}

    public static Info fetch(String ip) {
        Info info = new Info();
        // --- LEDM (XML, HTTP) ---
        for (String p : LEDM_PATHS) {
            String url = "http://" + ip + p;
            try {
                Net.Resp r = Net.get(url, ip);
                info.raw.put(url, "HTTP " + r.code + " (" + r.millis + " ms)\n" + truncate(r.text(), 6000));
                if (r.ok() && r.body.length > 0) {
                    info.ledmOk = true;
                    info.reachable = true;
                    parseLedm(p, r.text(), info);
                }
            } catch (Exception e) {
                info.raw.put(url, "Erreur : " + e);
                info.errors.add(p + " : " + shortError(e));
            }
        }
        // --- CDM (JSON, HTTPS) : toujours tenté, il complète LEDM ---
        for (String p : CDM_PATHS) {
            String url = "https://" + ip + p;
            try {
                Net.Resp r = Net.get(url, ip);
                info.raw.put(url, "HTTP " + r.code + " (" + r.millis + " ms)\n" + truncate(r.text(), 6000));
                if (r.ok() && r.body.length > 0) {
                    info.cdmOk = true;
                    info.reachable = true;
                    parseCdm(p, r.text(), info);
                }
            } catch (Exception e) {
                info.raw.put(url, "Erreur : " + e);
                info.errors.add(p + " : " + shortError(e));
            }
        }
        return info;
    }

    public static String shortError(Exception e) {
        String m = e.getMessage();
        return e.getClass().getSimpleName() + (m == null ? "" : " : " + m);
    }

    public static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "\n… [tronqué, " + s.length() + " caractères au total]";
    }

    // ------------------------------------------------------------------ XML

    /** Valeurs de toutes les balises portant ce nom local, espaces de noms ignorés. */
    public static List<String> xmlValues(String xml, String localName) {
        List<String> out = new ArrayList<String>();
        Pattern p = Pattern.compile(
                "<(?:[A-Za-z0-9_.-]+:)?" + Pattern.quote(localName) + "(?:\\s[^>]*)?>([^<]*)</(?:[A-Za-z0-9_.-]+:)?"
                        + Pattern.quote(localName) + ">");
        Matcher m = p.matcher(xml);
        while (m.find()) out.add(m.group(1).trim());
        return out;
    }

    public static String xmlFirst(String xml, String... names) {
        for (String n : names) {
            List<String> v = xmlValues(xml, n);
            for (String s : v) if (!s.isEmpty()) return s;
        }
        return "";
    }

    /** Blocs complets d'une balise (pour les cartouches, les alertes…). */
    public static List<String> xmlBlocks(String xml, String localName) {
        List<String> out = new ArrayList<String>();
        Pattern p = Pattern.compile(
                "<(?:[A-Za-z0-9_.-]+:)?" + Pattern.quote(localName) + "(?:\\s[^>]*)?>(.*?)</(?:[A-Za-z0-9_.-]+:)?"
                        + Pattern.quote(localName) + ">", Pattern.DOTALL);
        Matcher m = p.matcher(xml);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    private static long toLong(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    static void parseLedm(String path, String xml, Info info) {
        if (path.contains("ProductConfigDyn")) {
            if (info.model.isEmpty())
                info.model = xmlFirst(xml, "MakeAndModel", "ProductName", "ModelName", "DeviceModel");
            if (info.serial.isEmpty())
                info.serial = xmlFirst(xml, "SerialNumber", "DeviceSerialNumber");
            if (info.firmware.isEmpty())
                info.firmware = xmlFirst(xml, "FirmwareRevision", "FirmwareVersion", "Revision");
        } else if (path.contains("ProductUsageDyn")) {
            long sub = toLong(xmlFirst(xml, "SubscriptionImpressions", "SubscriptionTotalImpressions"));
            if (sub >= 0) info.subscriptionPages = sub;
            long total = toLong(xmlFirst(xml, "TotalImpressions", "TotalPrinterImpressions",
                    "CumulativeTotalImpressions"));
            if (total >= 0) info.totalPages = total;
            long c = toLong(xmlFirst(xml, "ColorImpressions", "TotalColorImpressions"));
            if (c >= 0) info.colorPages = c;
            long m = toLong(xmlFirst(xml, "MonochromeImpressions", "MonoImpressions",
                    "TotalMonochromeImpressions", "BlackImpressions"));
            if (m >= 0) info.monoPages = m;
        } else if (path.contains("ConsumableConfigDyn")) {
            List<String> blocks = xmlBlocks(xml, "ConsumableInfo");
            if (blocks.isEmpty()) blocks = xmlBlocks(xml, "Consumable");
            for (String b : blocks) {
                Ink ink = new Ink();
                String code = xmlFirst(b, "ConsumableLabelCode", "MarkerColor",
                        "ConsumableColor", "Color", "ConsumableTypeEnum");
                ink.label = prettyColor(code);
                long pct = toLong(xmlFirst(b, "ConsumablePercentageLevelRemaining",
                        "PercentageLevelRemaining", "LevelRemaining", "PercentRemaining"));
                ink.percent = (int) pct;
                ink.state = xmlFirst(b, "ConsumableState", "State");
                String pages = xmlFirst(b, "EstimatedPagesRemaining", "PagesRemaining",
                        "ApproximatePagesRemaining");
                ink.pagesRemaining = pages;
                if (ink.percent >= 0 || !code.isEmpty()) info.inks.add(ink);
            }
        } else if (path.contains("ProductStatusDyn")) {
            String st = xmlFirst(xml, "StatusCategory", "ProductStatus", "Status");
            if (!st.isEmpty()) info.status = st;
            for (String b : xmlBlocks(xml, "Alert")) {
                String id = xmlFirst(b, "AlertID", "AlertId", "ProductStatusAlertID");
                String sev = xmlFirst(b, "Severity", "AlertSeverity");
                String desc = xmlFirst(b, "AlertDetails", "Description", "UserAction");
                String line = (id + " " + sev + " " + desc).trim().replaceAll("\\s+", " ");
                if (!line.isEmpty() && !line.equalsIgnoreCase("none")) info.alerts.add(line);
            }
        }
    }

    public static String prettyColor(String code) {
        if (code == null || code.trim().isEmpty()) return "Cartouche";
        String c = code.trim().toLowerCase(Locale.ROOT);
        if (c.equals("k") || c.contains("black") || c.contains("noir")) return "Noir";
        if (c.equals("cmy") || c.contains("tri") || c.contains("color") || c.contains("colour")
                || c.contains("couleur")) return "Couleur";
        if (c.equals("c") || c.contains("cyan")) return "Cyan";
        if (c.equals("m") || c.contains("magenta")) return "Magenta";
        if (c.equals("y") || c.contains("yellow") || c.contains("jaune")) return "Jaune";
        return code.trim();
    }

    // ----------------------------------------------------------------- JSON

    static void parseCdm(String path, String text, Info info) {
        Object root;
        try {
            String t = text.trim();
            root = t.startsWith("[") ? new JSONArray(t) : new JSONObject(t);
        } catch (Exception e) {
            return;
        }
        if (path.contains("suppliesPublic")) {
            List<JSONObject> found = new ArrayList<JSONObject>();
            collectObjectsWith(root, "percentLifeDisplay", found);
            if (found.isEmpty()) collectObjectsWith(root, "percentLifeRemaining", found);
            if (found.isEmpty()) collectObjectsWith(root, "approximatePagesRemainingDisplay", found);
            // LEDM a déjà pu remplir les cartouches : CDM ne remplace que si vide.
            if (info.inks.isEmpty()) {
                for (JSONObject o : found) {
                    Ink ink = new Ink();
                    String color = firstString(o, "supplyColor", "color", "markerColor",
                            "supplyType", "type", "name", "description");
                    ink.label = prettyColor(color);
                    ink.percent = firstInt(o, "percentLifeDisplay", "percentLifeRemaining",
                            "percentRemaining", "levelPercent");
                    ink.pagesRemaining = firstString(o, "approximatePagesRemainingDisplay",
                            "approximatePagesRemaining", "pagesRemaining");
                    ink.state = firstString(o, "state", "supplyState", "status");
                    info.inks.add(ink);
                }
            }
        } else if (path.contains("lifetimeCounters")) {
            Map<String, String> flat = new LinkedHashMap<String, String>();
            flatten(root, "", flat);
            for (Map.Entry<String, String> e : flat.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                long v = toLong(e.getValue());
                if (v < 0) continue;
                if (k.contains("subscription") && info.subscriptionPages < 0) info.subscriptionPages = v;
                else if ((k.endsWith("totalimpressions") || k.endsWith("totalpages")
                        || k.endsWith("lifetimeimpressions") || k.endsWith(".impressions"))
                        && !k.contains("color") && !k.contains("mono") && !k.contains("black")
                        && info.totalPages < 0) info.totalPages = v;
                else if (k.contains("color") && k.contains("impression") && info.colorPages < 0) info.colorPages = v;
                else if ((k.contains("mono") || k.contains("black")) && k.contains("impression")
                        && info.monoPages < 0) info.monoPages = v;
            }
        } else if (path.contains("alerts")) {
            List<JSONObject> objs = new ArrayList<JSONObject>();
            collectObjectsWith(root, "alertId", objs);
            if (objs.isEmpty()) collectObjectsWith(root, "severity", objs);
            for (JSONObject o : objs) {
                String line = (firstString(o, "alertId", "id", "name") + " "
                        + firstString(o, "severity") + " "
                        + firstString(o, "description", "message", "details")).trim()
                        .replaceAll("\\s+", " ");
                if (!line.isEmpty() && !info.alerts.contains(line)) info.alerts.add(line);
            }
        } else if (path.contains("/status")) {
            Map<String, String> flat = new LinkedHashMap<String, String>();
            flatten(root, "", flat);
            for (Map.Entry<String, String> e : flat.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                if (info.status.isEmpty() && (k.endsWith("state") || k.endsWith("status")
                        || k.endsWith("devicestate"))) info.status = e.getValue();
                if (info.model.isEmpty() && (k.contains("model") || k.contains("productname")))
                    info.model = e.getValue();
                if (info.serial.isEmpty() && k.contains("serial")) info.serial = e.getValue();
                if (info.firmware.isEmpty() && k.contains("firmware")) info.firmware = e.getValue();
            }
        }
    }

    private static String firstString(JSONObject o, String... keys) {
        for (String k : keys) {
            if (o.has(k) && !o.isNull(k)) {
                String s = String.valueOf(o.opt(k)).trim();
                if (!s.isEmpty()) return s;
            }
        }
        return "";
    }

    private static int firstInt(JSONObject o, String... keys) {
        for (String k : keys) {
            if (o.has(k)) {
                String s = String.valueOf(o.opt(k)).replaceAll("[^0-9-]", "");
                try {
                    return Integer.parseInt(s);
                } catch (Exception ignored) {}
            }
        }
        return -1;
    }

    private static void collectObjectsWith(Object node, String key, List<JSONObject> out) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            if (o.has(key)) out.add(o);
            JSONArray names = o.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    collectObjectsWith(o.opt(names.optString(i)), key, out);
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) collectObjectsWith(a.opt(i), key, out);
        }
    }

    private static void flatten(Object node, String prefix, Map<String, String> out) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            JSONArray names = o.names();
            if (names == null) return;
            for (int i = 0; i < names.length(); i++) {
                String k = names.optString(i);
                flatten(o.opt(k), prefix.isEmpty() ? k : prefix + "." + k, out);
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) flatten(a.opt(i), prefix + "[" + i + "]", out);
        } else if (node != null) {
            out.put(prefix, String.valueOf(node));
        }
    }
}
