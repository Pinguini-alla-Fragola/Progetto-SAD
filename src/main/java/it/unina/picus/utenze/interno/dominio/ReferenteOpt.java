package it.unina.picus.utenze.interno.dominio;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Persona di riferimento di un'OPT, che il Banco può contattare (#402). Nome e cognome si salvano già ripuliti:
 * spazi ai lati tolti, spazi interni ridotti a uno, forma Unicode composta.
 *
 * @param nome nome del referente
 * @param cognome cognome del referente
 */
public record ReferenteOpt(String nome, String cognome) {

    /** Campo del modulo con il nome, usato anche negli errori. */
    public static final String CAMPO_NOME = "nome";
    /** Campo del modulo con il cognome, usato anche negli errori. */
    public static final String CAMPO_COGNOME = "cognome";
    /** Lunghezza massima di nome e cognome, la stessa delle colonne. */
    public static final int LUNGHEZZA_MASSIMA = 80;

    /** Spazi di ogni tipo, compreso quello non separabile che arriva copiando un nome da un documento. */
    private static final Pattern SPAZI = Pattern.compile("[\\s\\p{Z}]+");
    /** Una lettera di qualsiasi alfabeto, poi lettere, accenti, spazi, apostrofi, punti e trattini. */
    private static final Pattern CARATTERI_AMMESSI = Pattern.compile("\\p{L}[\\p{L}\\p{M} '’.\\-]*");

    /**
     * Ripulisce e controlla nome e cognome. Gli errori riguardano entrambi i campi insieme, così il modulo li mostra
     * tutti al primo invio.
     *
     * @param nome nome inserito dall'OPT
     * @param cognome cognome inserito dall'OPT
     * @return referente con i valori ripuliti
     * @throws ReferenteNonValidoException se un campo manca, è troppo lungo o contiene caratteri non ammessi
     */
    public static ReferenteOpt da(String nome, String cognome) {
        Map<String, String> errori = new LinkedHashMap<>();
        String nomePulito = pulisci(nome, CAMPO_NOME, "il nome", errori);
        String cognomePulito = pulisci(cognome, CAMPO_COGNOME, "il cognome", errori);
        if (!errori.isEmpty()) {
            throw new ReferenteNonValidoException(errori);
        }
        return new ReferenteOpt(nomePulito, cognomePulito);
    }

    /** @return nome e cognome separati da uno spazio, come si mostrano al Banco */
    public String nomeCompleto() {
        return nome + " " + cognome;
    }

    private static String pulisci(String valore, String campo, String descrizione, Map<String, String> errori) {
        if (valore == null || valore.isBlank()) {
            errori.put(campo, "Indica " + descrizione + " del referente");
            return null;
        }
        String testo = SPAZI.matcher(Normalizer.normalize(valore, Normalizer.Form.NFC)).replaceAll(" ").strip();
        if (testo.length() > LUNGHEZZA_MASSIMA) {
            errori.put(campo, "Usa al massimo " + LUNGHEZZA_MASSIMA + " caratteri");
        } else if (!CARATTERI_AMMESSI.matcher(testo).matches()) {
            errori.put(campo, "Usa solo lettere, spazi, apostrofi, punti e trattini");
        }
        return testo;
    }
}
