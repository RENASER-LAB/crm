package com.renaser.crm.renaser_crm.conversaciones.exportar;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Lee de vuelta un .xlsx de una hoja sin librerías extra: abre el zip y recorre sheet1.xml y sharedStrings.xml. */
final class LectorXlsx {
    /** Lo leído: nombre de la hoja, filas de texto y los tipos de celda («s» = texto, «str», «n»…). */
    record Hoja(String nombre, List<List<String>> filas, List<String> tipos) { }

    private LectorXlsx() { }

    static Hoja leer(byte[] xlsx) throws Exception {
        Map<String, byte[]> partes = new HashMap<>();
        // fastexcel escribe el zip en streaming (tamaños en el descriptor final): ZipInputStream no lo lee, ZipFile sí.
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile("xlsx", ".zip");
        try {
            java.nio.file.Files.write(tmp, xlsx);
            try (var zip = new java.util.zip.ZipFile(tmp.toFile())) {
                for (var en = zip.entries(); en.hasMoreElements();) {
                    ZipEntry e = en.nextElement();
                    try (var in = zip.getInputStream(e)) { partes.put(e.getName(), in.readAllBytes()); }
                }
            }
        } finally {
            java.nio.file.Files.deleteIfExists(tmp);
        }
        List<String> compartidas = new ArrayList<>();
        if (partes.containsKey("xl/sharedStrings.xml")) {
            NodeList si = xml(partes.get("xl/sharedStrings.xml")).getElementsByTagName("si");
            for (int i = 0; i < si.getLength(); i++) compartidas.add(si.item(i).getTextContent());
        }
        String libro = new String(partes.get("xl/workbook.xml"), java.nio.charset.StandardCharsets.UTF_8);
        String nombre = libro.replaceAll("(?s).*<sheet [^>]*name=\"([^\"]*)\".*", "$1");
        List<List<String>> filas = new ArrayList<>();
        List<String> tipos = new ArrayList<>();
        NodeList rows = xml(partes.get("xl/worksheets/sheet1.xml")).getElementsByTagName("row");
        for (int i = 0; i < rows.getLength(); i++) {
            List<String> fila = new ArrayList<>();
            NodeList cs = ((Element) rows.item(i)).getElementsByTagName("c");
            for (int j = 0; j < cs.getLength(); j++) {
                Element c = (Element) cs.item(j);
                String t = c.getAttribute("t");
                tipos.add(t);
                String v = c.getElementsByTagName("v").getLength() > 0 ? c.getElementsByTagName("v").item(0).getTextContent() : "";
                if (c.getElementsByTagName("is").getLength() > 0) v = c.getElementsByTagName("is").item(0).getTextContent();
                fila.add("s".equals(t) ? compartidas.get(Integer.parseInt(v)) : v);
            }
            filas.add(fila);
        }
        return new Hoja(nombre, filas, tipos);
    }

    private static Document xml(byte[] b) throws Exception {
        try {
            return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(b));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
