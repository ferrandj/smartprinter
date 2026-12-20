package app.smartprinter;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Un PDF multi-pages à partir des pages numérisées, sans dépendance.
 *
 * L'astuce qui rend ça simple et sans perte : un JPEG est déjà un flux
 * DCTDecode valide dans un PDF. On embarque donc les octets reçus de
 * l'imprimante tels quels, sans décodage ni recompression — le fichier
 * pèse la somme des scans, et la qualité est exactement celle du scan.
 * Il suffit de lire l'en-tête JPEG (marqueur SOF) pour connaître taille,
 * nombre de composants (1 = niveaux de gris, 3 = couleur) et précision.
 *
 * Chaque page est un A4, portrait ou paysage selon l'image, image ajustée
 * à la page sans déformation et centrée, sans marge : un scan A4 remplit
 * donc la page comme l'original. PDF 1.4 classique, table xref en clair,
 * lisible par n'importe quel lecteur comme par l'imprimante en IPP.
 *
 * Limite assumée : un JPEG 4 composants (CMYK) est refusé avec un message
 * clair plutôt qu'embarqué avec des couleurs probablement inversées. Un
 * scanner envoie du gris ou du RGB, jamais du CMYK.
 */
public final class Pdf {

    /** A4 en points PDF (210 x 297 mm). */
    private static final double A4_SHORT = 595.28;
    private static final double A4_LONG = 841.89;

    private Pdf() {}

    /** {largeur, hauteur, composants} d'un JPEG, ou null si illisible. */
    public static int[] jpegSize(byte[] jpeg) {
        int[] info = jpegInfo(jpeg);
        return info == null ? null : new int[]{info[0], info[1], info[2]};
    }

    /**
     * Un seul PDF, une image par page, dans l'ordre donné.
     *
     * @throws Exception si la liste est vide, ou si une image n'est pas un
     *                   JPEG gris/couleur lisible (le message dit laquelle)
     */
    public static byte[] fromJpegs(List<byte[]> jpegs) throws Exception {
        if (jpegs == null || jpegs.isEmpty()) {
            throw new Exception("Aucune page à mettre dans le PDF.");
        }
        List<int[]> infos = new ArrayList<int[]>();
        for (int i = 0; i < jpegs.size(); i++) {
            int[] info = jpegInfo(jpegs.get(i));
            if (info == null) {
                throw new Exception("La page " + (i + 1) + " n'est pas un JPEG lisible.");
            }
            if (info[2] != 1 && info[2] != 3) {
                throw new Exception("La page " + (i + 1) + " est un JPEG à " + info[2]
                        + " composants (ni gris ni couleur) : non pris en charge.");
            }
            infos.add(info);
        }

        int pages = jpegs.size();
        // 1 = catalogue, 2 = arbre des pages, puis 3 objets par page :
        // la page, son contenu, l'image.
        int objects = 2 + 3 * pages;
        long[] offsets = new long[objects + 1];
        ByteArrayOutputStream out = new ByteArrayOutputStream();

        write(out, "%PDF-1.4\n%");
        out.write(new byte[]{(byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3});
        write(out, "\n");

        offsets[1] = out.size();
        write(out, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");

        offsets[2] = out.size();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages; i++) {
            if (i > 0) kids.append(' ');
            kids.append(3 + 3 * i).append(" 0 R");
        }
        write(out, "2 0 obj\n<< /Type /Pages /Kids [" + kids + "] /Count " + pages
                + " >>\nendobj\n");

        for (int i = 0; i < pages; i++) {
            int[] info = infos.get(i);
            int width = info[0];
            int height = info[1];
            boolean landscape = width > height;
            double pageWidth = landscape ? A4_LONG : A4_SHORT;
            double pageHeight = landscape ? A4_SHORT : A4_LONG;
            // Ajustée à la page, proportions gardées, centrée.
            double scale = Math.min(pageWidth / width, pageHeight / height);
            double drawWidth = width * scale;
            double drawHeight = height * scale;
            double x = (pageWidth - drawWidth) / 2;
            double y = (pageHeight - drawHeight) / 2;

            int pageObj = 3 + 3 * i;
            int contentObj = pageObj + 1;
            int imageObj = pageObj + 2;

            offsets[pageObj] = out.size();
            write(out, pageObj + " 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 "
                    + num(pageWidth) + " " + num(pageHeight) + "] /Resources << /XObject "
                    + "<< /Im0 " + imageObj + " 0 R >> >> /Contents " + contentObj
                    + " 0 R >>\nendobj\n");

            String content = "q\n" + num(drawWidth) + " 0 0 " + num(drawHeight) + " "
                    + num(x) + " " + num(y) + " cm\n/Im0 Do\nQ\n";
            offsets[contentObj] = out.size();
            write(out, contentObj + " 0 obj\n<< /Length " + content.length()
                    + " >>\nstream\n" + content + "endstream\nendobj\n");

            byte[] jpeg = jpegs.get(i);
            offsets[imageObj] = out.size();
            write(out, imageObj + " 0 obj\n<< /Type /XObject /Subtype /Image /Width "
                    + width + " /Height " + height + " /ColorSpace "
                    + (info[2] == 1 ? "/DeviceGray" : "/DeviceRGB")
                    + " /BitsPerComponent " + info[3] + " /Filter /DCTDecode /Length "
                    + jpeg.length + " >>\nstream\n");
            out.write(jpeg);
            write(out, "\nendstream\nendobj\n");
        }

        long xref = out.size();
        StringBuilder tail = new StringBuilder();
        tail.append("xref\n0 ").append(objects + 1).append('\n');
        tail.append("0000000000 65535 f \n");
        for (int i = 1; i <= objects; i++) {
            tail.append(String.format(Locale.US, "%010d 00000 n \n", offsets[i]));
        }
        tail.append("trailer\n<< /Size ").append(objects + 1)
                .append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
        write(out, tail.toString());
        return out.toByteArray();
    }

    /** {largeur, hauteur, composants, précision}, ou null si illisible. */
    private static int[] jpegInfo(byte[] j) {
        if (j == null || j.length < 4) return null;
        if ((j[0] & 0xFF) != 0xFF || (j[1] & 0xFF) != 0xD8) return null;   // SOI
        int i = 2;
        while (i + 1 < j.length) {
            if ((j[i] & 0xFF) != 0xFF) return null;
            int marker = j[i + 1] & 0xFF;
            i += 2;
            while (marker == 0xFF && i < j.length) marker = j[i++] & 0xFF; // remplissage
            if (marker == 0xD8 || (marker >= 0xD0 && marker <= 0xD7) || marker == 0x01) {
                continue;                                                    // sans longueur
            }
            if (marker == 0xD9 || marker == 0xDA) return null;  // fin ou image avant l'en-tête
            if (i + 1 >= j.length) return null;
            int length = ((j[i] & 0xFF) << 8) | (j[i + 1] & 0xFF);
            if (length < 2 || i + length > j.length) return null;
            // SOF0 à SOF15, sauf DHT (C4), JPG (C8) et DAC (CC) : c'est là
            // que vivent précision, hauteur, largeur et composants.
            if (marker >= 0xC0 && marker <= 0xCF
                    && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                if (length < 8) return null;
                int precision = j[i + 2] & 0xFF;
                int height = ((j[i + 3] & 0xFF) << 8) | (j[i + 4] & 0xFF);
                int width = ((j[i + 5] & 0xFF) << 8) | (j[i + 6] & 0xFF);
                int components = j[i + 7] & 0xFF;
                if (width <= 0 || height <= 0 || components <= 0 || precision <= 0) return null;
                return new int[]{width, height, components, precision};
            }
            i += length;
        }
        return null;
    }

    private static void write(ByteArrayOutputStream out, String ascii) {
        for (int i = 0; i < ascii.length(); i++) out.write((byte) ascii.charAt(i));
    }

    private static String num(double v) {
        return String.format(Locale.US, "%.2f", v);
    }
}
