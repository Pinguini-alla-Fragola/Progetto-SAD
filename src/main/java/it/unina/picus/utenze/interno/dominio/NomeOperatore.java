package it.unina.picus.utenze.interno.dominio;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Nome e cognome di un operatore, come li corregge dal proprio profilo. Si salvano ripuliti, con le stesse regole
 * del referente di un'OPT e la lunghezza ammessa alla creazione dell'operatore.
 *
 * @param nome nome dell'operatore
 * @param cognome cognome dell'operatore
 */
public record NomeOperatore(String nome, String cognome) {

    /** Campo del modulo con il nome, usato anche negli errori. */
    public static final String CAMPO_NOME = "nome";
    /** Campo del modulo con il cognome, usato anche negli errori. */
    public static final String CAMPO_COGNOME = "cognome";
    /** Lunghezza massima di nome e cognome, la stessa della creazione e delle colonne. */
    public static final int LUNGHEZZA_MASSIMA = RegolaAnagrafica.LUNGHEZZA_MAX_NOME;

    /**
     * @param nome nome inserito
     * @param cognome cognome inserito
     * @return nome e cognome ripuliti
     * @throws ProfiloNonValidoException se uno dei due manca, è troppo lungo o ha caratteri non ammessi
     */
    public static NomeOperatore da(String nome, String cognome) {
        Map<String, String> errori = new LinkedHashMap<>();
        String nomePulito = NomePersona.pulisci(nome, CAMPO_NOME, "Indica il tuo nome", LUNGHEZZA_MASSIMA, errori);
        String cognomePulito = NomePersona.pulisci(cognome, CAMPO_COGNOME, "Indica il tuo cognome",
                LUNGHEZZA_MASSIMA, errori);
        if (!errori.isEmpty()) {
            throw new ProfiloNonValidoException(errori);
        }
        return new NomeOperatore(nomePulito, cognomePulito);
    }

    /**
     * Divide il nome visualizzato di un account al primo spazio, per gli operatori creati prima che nome e cognome
     * si salvassero separati: "Salvatore Di Costanzo" diventa "Salvatore" e "Di Costanzo".
     *
     * @param nomeVisualizzato nome dell'account
     * @return nome e cognome; il cognome è vuoto se il nome non ha spazi
     */
    public static NomeOperatore dividi(String nomeVisualizzato) {
        String testo = nomeVisualizzato == null ? "" : nomeVisualizzato.strip();
        int spazio = testo.indexOf(' ');
        return spazio < 0 ? new NomeOperatore(testo, "")
                : new NomeOperatore(testo.substring(0, spazio), testo.substring(spazio + 1).strip());
    }

    /** @return nome e cognome separati da uno spazio, il nome visualizzato dell'account */
    public String nomeVisualizzato() {
        return nome + " " + cognome;
    }
}
