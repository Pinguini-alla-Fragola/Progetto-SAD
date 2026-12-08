package it.unina.picus.monitoraggio.interno.esportazione;

/** Testo da scrivere in un elemento XML: i caratteri speciali diventano entità, quelli che l'XML vieta si tolgono. */
final class XmlSicuro {

    private XmlSicuro() {
    }

    /**
     * @param testo testo qualsiasi
     * @return il testo pronto per stare dentro un elemento XML 1.0
     */
    static String testo(String testo) {
        StringBuilder sicuro = new StringBuilder(testo.length());
        testo.codePoints().forEach(carattere -> {
            switch (carattere) {
                case '&' -> sicuro.append("&amp;");
                case '<' -> sicuro.append("&lt;");
                case '>' -> sicuro.append("&gt;");
                case '"' -> sicuro.append("&quot;");
                default -> {
                    if (ammesso(carattere)) {
                        sicuro.appendCodePoint(carattere);
                    }
                }
            }
        });
        return sicuro.toString();
    }

    private static boolean ammesso(int carattere) {
        return carattere == '\t' || carattere == '\n' || carattere == '\r'
                || (carattere >= 0x20 && carattere <= 0xD7FF)
                || (carattere >= 0xE000 && carattere <= 0xFFFD)
                || (carattere >= 0x10000 && carattere <= 0x10FFFF);
    }
}
