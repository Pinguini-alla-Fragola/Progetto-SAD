package it.unina.picus.utenze.interno.dominio;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Persona di riferimento di un'OPT, che il Banco può contattare (#402). Nome e cognome si salvano già ripuliti:
 * spazi ai lati tolti, spazi interni ridotti a uno, forma Unicode composta. Telefono ed email sono facoltativi;
 * l'email, se c'è, riceve gli avvisi del Banco al posto dell'email di accesso.
 *
 * @param nome nome del referente
 * @param cognome cognome del referente
 * @param telefono telefono del referente, oppure {@code null}
 * @param email email per gli avvisi, in minuscolo, oppure {@code null}
 */
public record ReferenteOpt(String nome, String cognome, String telefono, String email) {

    /** Campo del modulo con il nome, usato anche negli errori. */
    public static final String CAMPO_NOME = "nome";
    /** Campo del modulo con il cognome, usato anche negli errori. */
    public static final String CAMPO_COGNOME = "cognome";
    /** Campo del modulo con il telefono, usato anche negli errori. */
    public static final String CAMPO_TELEFONO = "telefono";
    /** Campo del modulo con l'email per gli avvisi, usato anche negli errori. */
    public static final String CAMPO_EMAIL = "email";
    /** Lunghezza massima di nome e cognome, la stessa delle colonne. */
    public static final int LUNGHEZZA_MASSIMA = 80;

    /** Cifre e spazi, con un "+" facoltativo all'inizio: la stessa regola del telefono degli operatori. */
    private static final Pattern FORMATO_TELEFONO = Pattern.compile("\\+?[0-9][0-9 ]{5,19}");
    private static final Pattern SPAZI = Pattern.compile("\\s+");

    /**
     * Ripulisce e controlla i dati del referente scritti nel profilo. Gli errori riguardano tutti i campi insieme,
     * così il modulo li mostra al primo invio.
     *
     * @param nome nome inserito dall'OPT
     * @param cognome cognome inserito dall'OPT
     * @param telefono telefono inserito, facoltativo
     * @param email email per gli avvisi, facoltativa
     * @return il referente ripulito, oppure vuoto se tutti i campi sono vuoti
     * @throws ProfiloNonValidoException se manca nome o cognome, o un campo non è valido
     */
    public static Optional<ReferenteOpt> da(String nome, String cognome, String telefono, String email) {
        Map<String, String> errori = new LinkedHashMap<>();
        Optional<ReferenteOpt> referente = leggi(nome, cognome, telefono, email, errori);
        if (!errori.isEmpty()) {
            throw new ProfiloNonValidoException(errori);
        }
        return referente;
    }

    /** Come {@link #da}, ma annota gli errori in {@code errori} insieme a quelli degli altri campi del profilo. */
    static Optional<ReferenteOpt> leggi(String nome, String cognome, String telefono, String email,
            Map<String, String> errori) {
        if (vuoto(nome) && vuoto(cognome) && vuoto(telefono) && vuoto(email)) {
            return Optional.empty();
        }
        int erroriPrima = errori.size();
        String nomePulito = NomePersona.pulisci(nome, CAMPO_NOME, "Indica il nome del referente", LUNGHEZZA_MASSIMA,
                errori);
        String cognomePulito = NomePersona.pulisci(cognome, CAMPO_COGNOME, "Indica il cognome del referente",
                LUNGHEZZA_MASSIMA, errori);
        String telefonoPulito = telefono(telefono, errori);
        String emailPulita = email(email, errori);
        if (errori.size() > erroriPrima) {
            return Optional.empty();
        }
        return Optional.of(new ReferenteOpt(nomePulito, cognomePulito, telefonoPulito, emailPulita));
    }

    /** @return nome e cognome separati da uno spazio, come si mostrano al Banco */
    public String nomeCompleto() {
        return nome + " " + cognome;
    }

    private static String telefono(String valore, Map<String, String> errori) {
        if (vuoto(valore)) {
            return null;
        }
        String testo = SPAZI.matcher(valore).replaceAll(" ").strip();
        if (!FORMATO_TELEFONO.matcher(testo).matches()) {
            errori.put(CAMPO_TELEFONO, "Usa solo cifre e spazi, con il + davanti se serve");
        }
        return testo;
    }

    private static String email(String valore, Map<String, String> errori) {
        if (vuoto(valore)) {
            return null;
        }
        String chiave = FormatoEmail.chiave(valore);
        if (!FormatoEmail.recapitoValido(chiave)) {
            errori.put(CAMPO_EMAIL, "Scrivi un indirizzo email valido");
        }
        return chiave;
    }

    private static boolean vuoto(String valore) {
        return valore == null || valore.isBlank();
    }
}
