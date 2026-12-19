#!/usr/bin/env python3
"""Fausse imprimante HP pour les tests locaux.

Sert des réponses LEDM / eSCL d'exemple sur le port donné en argument, et
répond en IPP binaire sur le port 631. Les valeurs sont inventées : ce n'est
en aucun cas un relevé de la vraie imprimante.
"""
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer as HTTPServer
import threading

CONFIG = """<?xml version="1.0"?>
<prdcfgdyn:ProductConfigDyn xmlns:prdcfgdyn="http://www.hp.com/schemas/imaging/con/ledm/productconfigdyn/2007/09/06"
 xmlns:dd="http://www.hp.com/schemas/imaging/con/dictionaries/1.0/">
 <prdcfgdyn:ProductInformation>
  <dd:MakeAndModel>Imprimante réseau</dd:MakeAndModel>
  <dd:SerialNumber>TESTSERIAL0000</dd:SerialNumber>
  <dd:FirmwareRevision>TEST-1.0</dd:FirmwareRevision>
 </prdcfgdyn:ProductInformation>
</prdcfgdyn:ProductConfigDyn>"""

USAGE = """<?xml version="1.0"?>
<pudyn:ProductUsageDyn xmlns:pudyn="http://www.hp.com/schemas/imaging/con/ledm/productusagedyn/2007/09/06"
 xmlns:dd="http://www.hp.com/schemas/imaging/con/dictionaries/1.0/">
 <pudyn:PrinterSubunit>
  <dd:TotalImpressions>4213</dd:TotalImpressions>
  <dd:ColorImpressions>1200</dd:ColorImpressions>
  <dd:MonochromeImpressions>3013</dd:MonochromeImpressions>
  <dd:SubscriptionImpressions>987</dd:SubscriptionImpressions>
 </pudyn:PrinterSubunit>
</pudyn:ProductUsageDyn>"""

CONSUMABLES = """<?xml version="1.0"?>
<ccdyn:ConsumableConfigDyn xmlns:ccdyn="http://www.hp.com/schemas/imaging/con/ledm/consumableconfigdyn/2007/09/06"
 xmlns:dd="http://www.hp.com/schemas/imaging/con/dictionaries/1.0/">
 <ccdyn:ConsumableInfo>
  <dd:ConsumableLabelCode>K</dd:ConsumableLabelCode>
  <dd:ConsumablePercentageLevelRemaining>64</dd:ConsumablePercentageLevelRemaining>
  <dd:ConsumableState>ok</dd:ConsumableState>
 </ccdyn:ConsumableInfo>
 <ccdyn:ConsumableInfo>
  <dd:ConsumableLabelCode>CMY</dd:ConsumableLabelCode>
  <dd:ConsumablePercentageLevelRemaining>31</dd:ConsumablePercentageLevelRemaining>
  <dd:ConsumableState>ok</dd:ConsumableState>
 </ccdyn:ConsumableInfo>
</ccdyn:ConsumableConfigDyn>"""

STATUS = """<?xml version="1.0"?>
<psdyn:ProductStatusDyn xmlns:psdyn="http://www.hp.com/schemas/imaging/con/ledm/productstatusdyn/2007/09/06"
 xmlns:dd="http://www.hp.com/schemas/imaging/con/dictionaries/1.0/">
 <psdyn:Status><dd:StatusCategory>ready</dd:StatusCategory></psdyn:Status>
</psdyn:ProductStatusDyn>"""

CAPS = """<?xml version="1.0"?>
<scan:ScannerCapabilities xmlns:scan="http://schemas.hp.com/imaging/escl/2011/05/03">
 <scan:Platen><scan:PlatenInputCaps/></scan:Platen>
</scan:ScannerCapabilities>"""

PDF = b"%PDF-1.4\n% fausse page scannee de test\n%%EOF\n"
scan_state = {"tries": 0, "xml": b""}
ipp_jobs = []


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def reply(self, code, body, ctype="text/xml", extra=None):
        if isinstance(body, str):
            body = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        routes = {
            "/DevMgmt/ProductConfigDyn.xml": CONFIG,
            "/DevMgmt/ProductUsageDyn.xml": USAGE,
            "/DevMgmt/ConsumableConfigDyn.xml": CONSUMABLES,
            "/DevMgmt/ProductStatusDyn.xml": STATUS,
            "/eSCL/ScannerCapabilities": CAPS,
        }
        if self.path in routes:
            return self.reply(200, routes[self.path])
        if self.path == "/eSCL/ScanJobs/1/NextDocument":
            scan_state["tries"] += 1
            if scan_state["tries"] < 2:      # pas encore pret, comme en vrai
                return self.reply(404, "not ready")
            return self.reply(200, PDF, "application/pdf")
        if self.path == "/test/etat":
            return self.reply(200, scan_state["xml"].decode("utf-8", "replace")
                              + "\n---IPP---\n" + repr(ipp_jobs), "text/plain")
        self.reply(404, "inconnu")

    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", 0)))
        if self.path == "/eSCL/ScanJobs":
            scan_state["xml"] = body
            scan_state["tries"] = 0
            host = self.headers.get("Host", "127.0.0.1")
            return self.reply(201, "", extra={
                "Location": f"http://{host}/eSCL/ScanJobs/1"})
        if self.path == "/ipp/print":
            op = int.from_bytes(body[2:4], "big")
            ipp_jobs.append({"op": op, "taille": len(body),
                             "pdf": b"%PDF" in body,
                             "format": b"application/pdf" in body})
            return self.reply(200, ipp_response(), "application/ipp")
        self.reply(404, "inconnu")


def attr(tag, name, value):
    n, v = name.encode(), value if isinstance(value, bytes) else value.encode()
    return bytes([tag]) + len(n).to_bytes(2, "big") + n + len(v).to_bytes(2, "big") + v


def ipp_response():
    out = bytes([1, 1]) + (0).to_bytes(2, "big") + (1).to_bytes(4, "big")
    out += bytes([0x01])
    out += attr(0x47, "attributes-charset", "utf-8")
    out += attr(0x48, "attributes-natural-language", "fr-fr")
    out += bytes([0x04])
    out += attr(0x42, "printer-name", "Imprimante réseau (test)")
    out += attr(0x23, "printer-state", (3).to_bytes(4, "big"))
    out += attr(0x44, "document-format-supported", "application/pdf")
    out += attr(0x44, "", "image/jpeg")
    out += attr(0x21, "queued-job-count", (0).to_bytes(4, "big"))
    out += bytes([0x03])
    return out


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    threading.Thread(target=HTTPServer(("127.0.0.1", 631), Handler).serve_forever,
                     daemon=True).start()
    print(f"fausse imprimante sur 127.0.0.1:{port} et IPP 631", flush=True)
    HTTPServer(("127.0.0.1", port), Handler).serve_forever()
