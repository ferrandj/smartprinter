package app.smartprinter;

import java.nio.charset.StandardCharsets;

/**
 * Tests locaux, sans imprimante réelle : parsers LEDM/CDM sur réponses
 * d'exemple, puis flux complets contre test/fausse_imprimante.py.
 * Aucune de ces valeurs ne vient de la vraie imprimante.
 */
public class Tests {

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

    public static void main(String[] args) throws Exception {
        String fake = "127.0.0.1:8765";
        FausseImprimante imprimante = new FausseImprimante();
        Net.testTransport = imprimante;

        System.out.println("== Parsers XML (espaces de noms ignores) ==");
        String xml = "<a:Root xmlns:a='urn:x'><dd:TotalImpressions>42</dd:TotalImpressions>"
                + "<SubscriptionImpressions>7</SubscriptionImpressions></a:Root>";
        check("balise avec prefixe", "42".equals(PrinterApi.xmlFirst(xml, "TotalImpressions")),
                PrinterApi.xmlFirst(xml, "TotalImpressions"));
        check("balise sans prefixe", "7".equals(PrinterApi.xmlFirst(xml, "SubscriptionImpressions")),
                PrinterApi.xmlFirst(xml, "SubscriptionImpressions"));
        check("balise absente = vide", PrinterApi.xmlFirst(xml, "Rien").isEmpty(), "");
        check("couleur K", "Noir".equals(PrinterApi.prettyColor("K")), PrinterApi.prettyColor("K"));
        check("couleur CMY", "Couleur".equals(PrinterApi.prettyColor("CMY")), PrinterApi.prettyColor("CMY"));

        System.out.println("== CDM JSON d'exemple (firmware HP+ recent) ==");
        PrinterApi.Info cdm = new PrinterApi.Info();
        PrinterApi.parseCdm("/cdm/supply/v1/suppliesPublic",
                "{\"supplies\":["
                        + "{\"supplyColor\":\"black\",\"percentLifeDisplay\":58,"
                        + "\"approximatePagesRemainingDisplay\":\"320\",\"state\":\"ok\"},"
                        + "{\"supplyColor\":\"triColor\",\"percentLifeDisplay\":22,"
                        + "\"approximatePagesRemainingDisplay\":\"moins de 100\",\"state\":\"low\"}]}",
                cdm);
        check("2 cartouches CDM", cdm.inks.size() == 2, cdm.inks.size());
        check("noir 58 %", cdm.inks.size() == 2 && cdm.inks.get(0).percent == 58
                && "Noir".equals(cdm.inks.get(0).label), cdm.inks.isEmpty() ? "-" : cdm.inks.get(0).percent);
        check("pages restantes en texte gardees",
                cdm.inks.size() == 2 && cdm.inks.get(1).pagesRemaining.contains("100"),
                cdm.inks.size() == 2 ? cdm.inks.get(1).pagesRemaining : "-");
        PrinterApi.parseCdm("/cdm/deviceUsage/v1/lifetimeCounters",
                "{\"counters\":{\"totalImpressions\":9001,\"colorImpressions\":1000}}", cdm);
        check("compteur total CDM", cdm.totalPages == 9001, cdm.totalPages);
        check("pas de compteur abonnement CDM = -1", cdm.subscriptionPages == -1, cdm.subscriptionPages);
        PrinterApi.parseCdm("/cdm/alert/v1/alerts",
                "{\"alerts\":[{\"alertId\":\"paperJam\",\"severity\":\"error\"}]}", cdm);
        check("alerte CDM", cdm.alerts.size() == 1 && cdm.alerts.get(0).contains("paperJam"), cdm.alerts);
        PrinterApi.parseCdm("/cdm/system/v1/status", "ceci n'est pas du JSON", cdm);
        check("JSON invalide sans crash", true, "");

        System.out.println("== Fausse imprimante : lecture LEDM complete ==");
        PrinterApi.Info info = PrinterApi.fetch(fake);
        check("joignable", info.reachable, info.errors);
        check("LEDM detecte", info.ledmOk, info.ledmOk);
        check("CDM absent gere proprement", !info.cdmOk, info.cdmOk);
        check("modele", info.model.contains("Imprimante réseau"), info.model);
        check("serie", "TESTSERIAL0000".equals(info.serial), info.serial);
        check("etat ready", "ready".equals(info.status), info.status);
        check("total 4213", info.totalPages == 4213, info.totalPages);
        check("abonnement 987", info.subscriptionPages == 987, info.subscriptionPages);
        check("2 cartouches", info.inks.size() == 2, info.inks.size());
        check("noir 64 %", info.inks.size() == 2 && info.inks.get(0).percent == 64,
                info.inks.isEmpty() ? "-" : info.inks.get(0).percent);
        check("couleur 31 %", info.inks.size() == 2 && info.inks.get(1).percent == 31
                && "Couleur".equals(info.inks.get(1).label),
                info.inks.size() == 2 ? info.inks.get(1).percent : "-");
        check("rapport brut rempli", info.raw.size() == 10, info.raw.size());

        System.out.println("== Instant Ink : calcul ==");
        long used = info.subscriptionPages - 900;          // cycle commence a 900
        long allowance = 100 + Math.min(40, 300);          // forfait 100 + report 40
        check("87 pages utilisees", used == 87, used);
        check("53 pages restantes", allowance - used == 53, allowance - used);

        System.out.println("== Scan eSCL contre la fausse imprimante ==");
        byte[] doc = Escl.scan(fake, "Platen", 300, true, "application/pdf",
                new Escl.Progress() {
                    public void on(String m) { System.out.println("    " + m); }
                });
        check("PDF recu apres attente", new String(doc, StandardCharsets.UTF_8).startsWith("%PDF"),
                doc.length);
        String sent = imprimante.scanXml;
        check("reglages envoyes : vitre", sent.contains("<pwg:InputSource>Platen</pwg:InputSource>"), "");
        check("reglages envoyes : 300 dpi", sent.contains("<scan:XResolution>300</scan:XResolution>"), "");
        check("reglages envoyes : PDF", sent.contains("application/pdf"), "");
        check("reglages envoyes : couleur", sent.contains("RGB24"), "");

        System.out.println("== IPP binaire (port 631 de la fausse imprimante) ==");
        Net.Resp attrs = Ipp.getPrinterAttributes("127.0.0.1");
        check("HTTP 200", attrs.code == 200, attrs.code);
        check("statut IPP succes", Ipp.statusCode(attrs.body) == 0, Ipp.statusCode(attrs.body));
        String desc = Ipp.describe(attrs.body, 4000);
        check("nom imprime lu", desc.contains("Imprimante réseau (test)"), desc);
        check("formats supportes lus", desc.contains("application/pdf") && desc.contains("image/jpeg"), desc);
        check("entier IPP lu", desc.contains("queued-job-count = 0"), desc);

        byte[] pdf = "%PDF-1.4\npage de test\n%%EOF\n".getBytes(StandardCharsets.UTF_8);
        Net.Resp job = Ipp.printJob("127.0.0.1", pdf, "application/pdf", "test.pdf");
        check("Print-Job accepte", Ipp.statusCode(job.body) == 0, Ipp.statusText(Ipp.statusCode(job.body)));
        check("operations IPP recues (attributs puis print-job)",
                imprimante.ippOps.toString().equals("[11, 2]"), imprimante.ippOps);
        check("document PDF bien joint", imprimante.ippPdf, imprimante.ippPdf);
        check("document-format declare", imprimante.ippFormat, imprimante.ippFormat);

        System.out.println("== Imprimante absente ==");
        PrinterApi.Info none = PrinterApi.fetch("absente");
        check("injoignable sans crash", !none.reachable && !none.errors.isEmpty(), none.errors.size());

        System.out.println("\n" + passed + " tests reussis, " + failed + " echecs");
        if (failed > 0) System.exit(1);
    }
}
