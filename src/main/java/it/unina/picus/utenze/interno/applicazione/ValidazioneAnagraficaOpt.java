package it.unina.picus.utenze.interno.applicazione;

import java.util.Locale;
import java.util.Objects;
import java.util.function.UnaryOperator;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.ComandoRegistrazioneOpt;
import it.unina.picus.utenze.interno.applicazione.RegistrazioneOptService.DatiOpt;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;

/**
 * Regole dell'anagrafica di una OPT, comuni alla registrazione manuale e all'importazione da file: campi
 * obbligatori, lunghezze massime, normalizzazione ed email. I campi si controllano nell'ordine del modulo e il primo
 * non valido ferma la lettura.
 */
final class ValidazioneAnagraficaOpt {

    static final int LUNGHEZZA_MAX_CODICE_STRUTTURA = 30;
    static final int LUNGHEZZA_MAX_NOME = 200;
    static final int LUNGHEZZA_MAX_COMUNE_CODICE = 50;

    private static final String EMAIL = "email";
    private static final String EMAIL_NON_VALIDA = "Inserisci un indirizzo email valido.";
    /** Stesso messaggio della regola sui caratteri degli Operatori. */
    static final String CARATTERI_NON_AMMESSI = "Il campo contiene caratteri non ammessi";

    private static final RegolaTesto CODICE_STRUTTURA = new RegolaTesto("codiceStruttura",
            "Il codice struttura è obbligatorio.", LUNGHEZZA_MAX_CODICE_STRUTTURA,
            "Il codice struttura non può superare " + LUNGHEZZA_MAX_CODICE_STRUTTURA + " caratteri.",
            testo -> testo.toUpperCase(Locale.ROOT));
    private static final RegolaTesto NOME = new RegolaTesto("nome",
            "Il nome della OPT è obbligatorio.", LUNGHEZZA_MAX_NOME,
            "Il nome della OPT non può superare " + LUNGHEZZA_MAX_NOME + " caratteri.",
            UnaryOperator.identity());
    private static final RegolaTesto COMUNE = new RegolaTesto("comune",
            "Il comune è obbligatorio.", LUNGHEZZA_MAX_COMUNE_CODICE,
            "Il codice del comune non può superare " + LUNGHEZZA_MAX_COMUNE_CODICE + " caratteri.",
            testo -> testo.toLowerCase(Locale.ROOT));

    private ValidazioneAnagraficaOpt() {
    }

    /**
     * Applica le regole condivise della registrazione manuale e dell'importazione.
     *
     * @param comando anagrafica di ingresso
     * @return anagrafica normalizzata
     * @throws DatiOptNonValidiException se un campo è invalido
     */
    static DatiOpt valida(ComandoRegistrazioneOpt comando) {
        Objects.requireNonNull(comando, "comando obbligatorio");
        String codiceStruttura = CODICE_STRUTTURA.applica(comando.codiceStruttura());
        String nome = NOME.applica(comando.nome());
        String comuneCodice = COMUNE.applica(comando.comuneCodice());
        String email = email(comando.email());
        return new DatiOpt(codiceStruttura, nome, comuneCodice, email);
    }

    /**
     * Controlla e normalizza la denominazione di un'OPT, con le regole della registrazione.
     *
     * @param valore denominazione inserita dal Banco
     * @return denominazione senza spazi ai lati
     * @throws DatiOptNonValidiException se manca, è troppo lunga o contiene caratteri non ammessi
     */
    static String nome(String valore) {
        return NOME.applica(valore);
    }

    /**
     * Controlla e normalizza il codice del comune di un'OPT, con le regole della registrazione.
     *
     * @param valore codice inserito dal Banco
     * @return codice in minuscolo, senza spazi ai lati
     * @throws DatiOptNonValidiException se manca o è troppo lungo
     */
    static String comune(String valore) {
        return COMUNE.applica(valore);
    }

    /**
     * Controlla e normalizza un indirizzo email di OPT, con le stesse regole di registrazione e importazione.
     *
     * @param valore indirizzo inserito dal Banco
     * @return indirizzo in minuscolo, senza spazi ai lati
     * @throws DatiOptNonValidiException se l'indirizzo non è valido
     */
    static String email(String valore) {
        String normalizzata = FormatoEmail.chiave(valore);
        if (!FormatoEmail.haFormatoBase(normalizzata)) {
            throw new DatiOptNonValidiException(EMAIL, EMAIL_NON_VALIDA);
        }
        try {
            InternetAddress indirizzo = new InternetAddress(normalizzata, true);
            indirizzo.validate();
            if (!normalizzata.equals(indirizzo.getAddress())) {
                throw new DatiOptNonValidiException(EMAIL, "Inserisci un singolo indirizzo email valido.");
            }
        } catch (AddressException ex) {
            throw new DatiOptNonValidiException(EMAIL, EMAIL_NON_VALIDA);
        }
        return normalizzata;
    }

    /**
     * Testo obbligatorio: ripulito dagli spazi esterni, normalizzato e poi controllato nei caratteri, come per gli
     * Operatori, e nella lunghezza. Il database non accetta il carattere nullo: senza il controllo una sola riga
     * sporca fermerebbe l'importazione invece di essere scartata con l'errore sul campo.
     *
     * @param campo campo dell'errore
     * @param obbligatorio messaggio se il testo manca
     * @param massimo lunghezza massima dopo la normalizzazione
     * @param troppoLungo messaggio se il testo supera il massimo
     * @param normalizza trasformazione del testo ripulito
     */
    private record RegolaTesto(String campo, String obbligatorio, int massimo, String troppoLungo,
            UnaryOperator<String> normalizza) {

        String applica(String valore) {
            if (valore == null || valore.isBlank()) {
                throw new DatiOptNonValidiException(campo, obbligatorio);
            }
            String normalizzato = normalizza.apply(valore.strip());
            if (Testo.contieneCaratteriDiControllo(normalizzato, Impaginazione.VIETATA)) {
                throw new DatiOptNonValidiException(campo, CARATTERI_NON_AMMESSI);
            }
            if (normalizzato.length() > massimo) {
                throw new DatiOptNonValidiException(campo, troppoLungo);
            }
            return normalizzato;
        }
    }
}
