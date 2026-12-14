package it.unina.picus.utenze.interno.applicazione;

/**
 * Codifica reversibile dei campi che un foglio di calcolo può interpretare come formule.
 * L'apostrofo impone il testo. La tabulazione successiva, vietata nei valori anagrafici,
 * distingue la protezione da un vero apostrofo iniziale, anche per i CSV compilati a mano.
 */
final class CellaCsvOpt {

    private static final String PROTEZIONE = "'\t";

    private CellaCsvOpt() {}

    /** Protegge anche le varianti a larghezza intera dei simboli di formula. */
    static String scrivi(String valore) {
        return aRischio(valore) ? PROTEZIONE + valore : valore;
    }

    /** Rimuove solo il prefisso prodotto per una formula, prima di validazione e ricerca dei duplicati. */
    static String leggi(String campo) {
        if (campo.startsWith(PROTEZIONE)) {
            String valore = campo.substring(PROTEZIONE.length());
            if (aRischio(valore)) {
                return valore;
            }
        }
        return campo;
    }

    private static boolean aRischio(String valore) {
        String testo = valore.stripLeading();
        return !testo.isEmpty() && "=+-@＝＋－＠".indexOf(testo.charAt(0)) >= 0;
    }
}
