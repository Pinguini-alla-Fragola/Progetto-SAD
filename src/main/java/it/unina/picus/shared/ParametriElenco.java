package it.unina.picus.shared;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import it.unina.picus.shared.Testo.Impaginazione;

/**
 * Legge i parametri di un elenco paginato così come arrivano dalla pagina web: pagina, dimensione, testo da cercare e
 * filtri a scelta. Raccoglie tutti i parametri non ammessi e li segnala insieme con {@link #verifica()}, come per i
 * campi di un modulo. Un parametro assente o vuoto vale «nessun filtro».
 */
public final class ParametriElenco {

    /** Lunghezza massima del testo da cercare, come per le comunicazioni. */
    public static final int LUNGHEZZA_MASSIMA_TESTO = 100;

    private static final String PAGINA = "pagina";
    private static final String DIMENSIONE = "dimensione";
    private static final String TESTO = "testo";
    /** Al massimo 5 cifre: un numero enorme non arriva nemmeno alla conversione. */
    private static final int CIFRE_MASSIME = 5;

    private final Map<String, String> errori = new LinkedHashMap<>();

    /**
     * Legge pagina e dimensione; senza valori vale la prima pagina con la dimensione predefinita.
     *
     * @param pagina numero della pagina, da zero
     * @param dimensione elementi per pagina, da 1 a {@value Paginazione#DIMENSIONE_MASSIMA}
     * @return pagina chiesta, oppure la prima se un valore non è ammesso
     */
    public Paginazione paginazione(String pagina, String dimensione) {
        int numero = numero(PAGINA, pagina, 0, 0, Paginazione.PAGINA_MASSIMA, "Pagina non valida");
        int elementi = numero(DIMENSIONE, dimensione, Paginazione.DIMENSIONE_PREDEFINITA, 1,
                Paginazione.DIMENSIONE_MASSIMA,
                "Indica da 1 a " + Paginazione.DIMENSIONE_MASSIMA + " elementi per pagina");
        return new Paginazione(numero, elementi);
    }

    /**
     * Legge il testo da cercare, senza spazi iniziali e finali: al massimo {@value #LUNGHEZZA_MASSIMA_TESTO} caratteri
     * e {@value RicercaTestuale#PAROLE_MASSIME} parole diverse.
     *
     * @param valore testo ricevuto
     * @return testo da cercare, vuoto per non filtrare
     */
    public String testo(String valore) {
        String testo = valore == null ? "" : valore.strip();
        if (testo.length() > LUNGHEZZA_MASSIMA_TESTO) {
            errori.put(TESTO, "Cerca al massimo " + LUNGHEZZA_MASSIMA_TESTO + " caratteri");
            return "";
        }
        if (Testo.contieneCaratteriDiControllo(testo, Impaginazione.VIETATA)) {
            errori.put(TESTO, "Il testo da cercare contiene caratteri non ammessi");
            return "";
        }
        if (RicercaTestuale.parole(testo).size() > RicercaTestuale.PAROLE_MASSIME) {
            errori.put(TESTO, "Cerca al massimo " + RicercaTestuale.PAROLE_MASSIME + " parole");
            return "";
        }
        return testo;
    }

    /**
     * Legge un filtro a scelta, senza distinguere maiuscole e minuscole.
     *
     * @param <T> tipo della scelta
     * @param campo nome del parametro
     * @param valore valore ricevuto
     * @param ammesse scelte ammesse per nome, in minuscolo
     * @return scelta indicata, oppure {@code null} se il parametro manca o non è ammesso
     */
    public <T> T scelta(String campo, String valore, Map<String, T> ammesse) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        T scelta = ammesse.get(valore.strip().toLowerCase(Locale.ROOT));
        if (scelta == null) {
            errori.put(campo, "Filtro non valido");
        }
        return scelta;
    }

    /**
     * Legge un numero intero non negativo entro un massimo.
     *
     * @param campo nome del parametro
     * @param valore valore ricevuto
     * @param massimo valore massimo ammesso
     * @return numero indicato, oppure {@code null} se il parametro manca o non è ammesso
     */
    public Integer numero(String campo, String valore, int massimo) {
        if (valore == null || valore.isBlank()) {
            return null;
        }
        Integer numero = cifre(valore.strip());
        if (numero == null || numero > massimo) {
            errori.put(campo, "Valore non valido");
            return null;
        }
        return numero;
    }

    /**
     * Segnala i parametri non ammessi letti finora.
     *
     * @throws ParametriElencoNonValidiException se almeno un parametro non è ammesso
     */
    public void verifica() {
        if (!errori.isEmpty()) {
            throw new ParametriElencoNonValidiException(errori);
        }
    }

    private int numero(String campo, String valore, int predefinito, int minimo, int massimo, String messaggio) {
        if (valore == null || valore.isBlank()) {
            return predefinito;
        }
        Integer numero = cifre(valore.strip());
        if (numero == null || numero < minimo || numero > massimo) {
            errori.put(campo, messaggio);
            return predefinito;
        }
        return numero;
    }

    private static Integer cifre(String testo) {
        if (testo.isEmpty() || testo.length() > CIFRE_MASSIME
                || !testo.chars().allMatch(carattere -> carattere >= '0' && carattere <= '9')) {
            return null;
        }
        return Integer.parseInt(testo);
    }
}
