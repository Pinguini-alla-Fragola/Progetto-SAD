package it.unina.picus.parita;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Contenuto confrontabile dei file scaricati: per un file Excel le parti dell'archivio e il valore di ogni cella dei
 * fogli; per lo ZIP delle schede il nome di ogni voce e il contenuto del suo file Excel. Stili, larghezze e date delle
 * voci non contano per il contenuto; l'impronta SHA-256 dei byte verifica che i file siano identici.
 */
final class ContenutoEsportazioni {

    private static final JsonNodeFactory NODI = JsonNodeFactory.instance;
    private static final String STRINGHE_CONDIVISE = "xl/sharedStrings.xml";
    private static final String FOGLI = "xl/worksheets/";

    private ContenutoEsportazioni() {
    }

    /**
     * @param file byte scaricati
     * @param normalizzatore normalizzatore dello scenario, per i testi delle celle
     * @return parti dell'archivio, celle dei fogli e impronta
     */
    static ObjectNode excel(byte[] file, NormalizzatoreParita normalizzatore) {
        ObjectNode contenuto = celle(voci(file), normalizzatore);
        contenuto.put("impronta", impronta(file));
        return contenuto;
    }

    /**
     * @param file byte dello ZIP con tutte le schede del trimestre
     * @param normalizzatore normalizzatore dello scenario, per nomi delle voci e celle
     * @return voci dell'archivio nell'ordine in cui compaiono, con il contenuto dei file Excel, e impronta
     */
    static ObjectNode zip(byte[] file, NormalizzatoreParita normalizzatore) {
        ArrayNode voci = NODI.arrayNode();
        voci(file).forEach((nome, byteVoce) -> {
            ObjectNode voce = NODI.objectNode();
            voce.put("nome", normalizzatore.testo(nome));
            voce.set("contenuto", nome.endsWith(".xlsx") ? celle(voci(byteVoce), normalizzatore)
                    : NODI.stringNode(normalizzatore.testo(new String(byteVoce, StandardCharsets.UTF_8))));
            voci.add(voce);
        });
        ObjectNode contenuto = NODI.objectNode();
        contenuto.set("voci", voci);
        contenuto.put("impronta", impronta(file));
        return contenuto;
    }

    private static ObjectNode celle(Map<String, byte[]> parti, NormalizzatoreParita normalizzatore) {
        List<String> condivise = parti.containsKey(STRINGHE_CONDIVISE)
                ? stringheCondivise(documento(parti.get(STRINGHE_CONDIVISE))) : List.of();
        ArrayNode nomi = NODI.arrayNode();
        ObjectNode fogli = NODI.objectNode();
        for (Map.Entry<String, byte[]> parte : parti.entrySet()) {
            nomi.add(parte.getKey());
            if (parte.getKey().startsWith(FOGLI) && parte.getKey().endsWith(".xml")) {
                fogli.set(parte.getKey(), foglio(documento(parte.getValue()), condivise, normalizzatore));
            }
        }
        ObjectNode contenuto = NODI.objectNode();
        contenuto.set("parti", nomi);
        contenuto.set("fogli", fogli);
        return contenuto;
    }

    private static JsonNode foglio(Document foglio, List<String> condivise, NormalizzatoreParita normalizzatore) {
        Map<String, String> valori = new TreeMap<>();
        NodeList celle = foglio.getElementsByTagName("c");
        for (int i = 0; i < celle.getLength(); i++) {
            Element cella = (Element) celle.item(i);
            String valore = valore(cella, condivise);
            String formula = testoDi(cella, "f");
            if (formula != null) {
                valore = (valore == null ? "" : valore) + " [=" + formula + "]";
            }
            if (valore != null) {
                valori.put(cella.getAttribute("r"), normalizzatore.testo(valore));
            }
        }
        ObjectNode risultato = NODI.objectNode();
        valori.forEach(risultato::put);
        return risultato;
    }

    private static String valore(Element cella, List<String> condivise) {
        String tipo = cella.getAttribute("t");
        if ("inlineStr".equals(tipo)) {
            NodeList testi = cella.getElementsByTagName("t");
            StringBuilder testo = new StringBuilder();
            for (int i = 0; i < testi.getLength(); i++) {
                testo.append(testi.item(i).getTextContent());
            }
            return testo.toString();
        }
        String valore = testoDi(cella, "v");
        if (valore != null && "s".equals(tipo)) {
            return condivise.get(Integer.parseInt(valore.strip()));
        }
        return valore;
    }

    private static String testoDi(Element elemento, String figlio) {
        NodeList trovati = elemento.getElementsByTagName(figlio);
        return trovati.getLength() == 0 ? null : trovati.item(0).getTextContent();
    }

    private static List<String> stringheCondivise(Document documento) {
        List<String> stringhe = new ArrayList<>();
        NodeList elementi = documento.getElementsByTagName("si");
        for (int i = 0; i < elementi.getLength(); i++) {
            Node elemento = elementi.item(i);
            NodeList testi = ((Element) elemento).getElementsByTagName("t");
            StringBuilder testo = new StringBuilder();
            for (int j = 0; j < testi.getLength(); j++) {
                testo.append(testi.item(j).getTextContent());
            }
            stringhe.add(testo.toString());
        }
        return stringhe;
    }

    private static Map<String, byte[]> voci(byte[] archivio) {
        Map<String, byte[]> voci = new LinkedHashMap<>();
        try (ZipInputStream lettore = new ZipInputStream(new ByteArrayInputStream(archivio))) {
            for (ZipEntry voce = lettore.getNextEntry(); voce != null; voce = lettore.getNextEntry()) {
                voci.put(voce.getName(), lettore.readAllBytes());
            }
        } catch (IOException errore) {
            throw new UncheckedIOException("Archivio scaricato non leggibile", errore);
        }
        return voci;
    }

    private static Document documento(byte[] xml) {
        try {
            DocumentBuilderFactory fabbrica = DocumentBuilderFactory.newInstance();
            fabbrica.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            fabbrica.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            fabbrica.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            fabbrica.setExpandEntityReferences(false);
            DocumentBuilder lettore = fabbrica.newDocumentBuilder();
            return lettore.parse(new ByteArrayInputStream(xml));
        } catch (ParserConfigurationException | SAXException | IOException errore) {
            throw new IllegalStateException("Parte XML del file Excel non leggibile", errore);
        }
    }

    private static String impronta(byte[] file) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file));
        } catch (NoSuchAlgorithmException errore) {
            throw new IllegalStateException(errore);
        }
    }
}
