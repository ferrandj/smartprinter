package app.smartprinter;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/**
 * Fausse imprimante en mémoire pour les tests : mêmes réponses d'exemple que
 * test/fausse_imprimante.py, sans socket (la VM de développement bloque les
 * sockets Java, et ça rend les tests reproductibles partout).
 * Valeurs inventées, aucun relevé réel.
 */
public class FausseImprimante implements Net.Transport {

    public String scanXml = "";
    public int scanTries = 0;
    public List<Integer> ippOps = new ArrayList<Integer>();
    public boolean ippPdf = false;
    public boolean ippFormat = false;

    private static Net.Resp resp(int code, String body) {
        Net.Resp r = new Net.Resp();
        r.code = code;
        r.body = body.getBytes(StandardCharsets.UTF_8);
        r.headers = new HashMap<String, List<String>>();
        r.millis = 3;
        return r;
    }

    public Net.Resp request(String method, String url, byte[] body, String type) throws Exception {
        if (url.contains("absente")) throw new java.io.IOException("connexion refusée (test)");
        if (url.startsWith("https://")) throw new javax.net.ssl.SSLException("pas de CDM (test)");

        if (url.endsWith("/DevMgmt/ProductConfigDyn.xml")) return resp(200,
                "<prdcfgdyn:ProductConfigDyn xmlns:dd='urn:dd'><prdcfgdyn:ProductInformation>"
                + "<dd:MakeAndModel>Imprimante réseau</dd:MakeAndModel>"
                + "<dd:SerialNumber>TESTSERIAL0000</dd:SerialNumber>"
                + "<dd:FirmwareRevision>TEST-1.0</dd:FirmwareRevision>"
                + "</prdcfgdyn:ProductInformation></prdcfgdyn:ProductConfigDyn>");
        if (url.endsWith("/DevMgmt/ProductUsageDyn.xml")) return resp(200,
                "<pudyn:ProductUsageDyn xmlns:dd='urn:dd'><pudyn:PrinterSubunit>"
                + "<dd:TotalImpressions>4213</dd:TotalImpressions>"
                + "<dd:ColorImpressions>1200</dd:ColorImpressions>"
                + "<dd:MonochromeImpressions>3013</dd:MonochromeImpressions>"
                + "<dd:SubscriptionImpressions>987</dd:SubscriptionImpressions>"
                + "</pudyn:PrinterSubunit></pudyn:ProductUsageDyn>");
        if (url.endsWith("/DevMgmt/ConsumableConfigDyn.xml")) return resp(200,
                "<ccdyn:ConsumableConfigDyn xmlns:dd='urn:dd'>"
                + "<ccdyn:ConsumableInfo><dd:ConsumableLabelCode>K</dd:ConsumableLabelCode>"
                + "<dd:ConsumablePercentageLevelRemaining>64</dd:ConsumablePercentageLevelRemaining>"
                + "<dd:ConsumableState>ok</dd:ConsumableState></ccdyn:ConsumableInfo>"
                + "<ccdyn:ConsumableInfo><dd:ConsumableLabelCode>CMY</dd:ConsumableLabelCode>"
                + "<dd:ConsumablePercentageLevelRemaining>31</dd:ConsumablePercentageLevelRemaining>"
                + "<dd:ConsumableState>ok</dd:ConsumableState></ccdyn:ConsumableInfo>"
                + "</ccdyn:ConsumableConfigDyn>");
        if (url.endsWith("/DevMgmt/ProductStatusDyn.xml")) return resp(200,
                "<psdyn:ProductStatusDyn xmlns:dd='urn:dd'><psdyn:Status>"
                + "<dd:StatusCategory>ready</dd:StatusCategory></psdyn:Status></psdyn:ProductStatusDyn>");
        if (url.endsWith("/eSCL/ScannerCapabilities")) return resp(200,
                "<scan:ScannerCapabilities><scan:Platen/></scan:ScannerCapabilities>");

        if ("POST".equals(method) && url.endsWith("/eSCL/ScanJobs")) {
            scanXml = new String(body, StandardCharsets.UTF_8);
            scanTries = 0;
            Net.Resp r = resp(201, "");
            List<String> loc = new ArrayList<String>();
            loc.add("http://127.0.0.1:8765/eSCL/ScanJobs/1");
            r.headers.put("Location", loc);
            return r;
        }
        if (url.endsWith("/eSCL/ScanJobs/1/NextDocument")) {
            scanTries++;
            if (scanTries < 2) return resp(404, "not ready");
            return resp(200, "%PDF-1.4\n% fausse page scannee\n%%EOF\n");
        }
        if (url.contains(":631/ipp/print")) {
            ippOps.add(((body[2] & 0xFF) << 8) | (body[3] & 0xFF));
            String asText = new String(body, StandardCharsets.ISO_8859_1);
            if (asText.contains("%PDF")) ippPdf = true;
            if (asText.contains("document-format")) ippFormat = true;
            Net.Resp r = resp(200, "");
            r.body = ippResponse();
            return r;
        }
        return resp(404, "inconnu");
    }

    private static void attr(ByteArrayOutputStream o, int tag, String name, byte[] value) {
        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        o.write(tag);
        o.write((n.length >> 8) & 0xFF); o.write(n.length & 0xFF);
        o.write(n, 0, n.length);
        o.write((value.length >> 8) & 0xFF); o.write(value.length & 0xFF);
        o.write(value, 0, value.length);
    }

    private static byte[] ippResponse() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(1); o.write(1);
        o.write(0); o.write(0);              // statut : succès
        o.write(0); o.write(0); o.write(0); o.write(1);
        o.write(0x01);
        attr(o, 0x47, "attributes-charset", "utf-8".getBytes(StandardCharsets.UTF_8));
        o.write(0x04);
        attr(o, 0x42, "printer-name", "Imprimante réseau (test)".getBytes(StandardCharsets.UTF_8));
        attr(o, 0x23, "printer-state", new byte[]{0, 0, 0, 3});
        attr(o, 0x44, "document-format-supported", "application/pdf".getBytes(StandardCharsets.UTF_8));
        attr(o, 0x44, "", "image/jpeg".getBytes(StandardCharsets.UTF_8));
        attr(o, 0x21, "queued-job-count", new byte[]{0, 0, 0, 0});
        o.write(0x03);
        return o.toByteArray();
    }
}
