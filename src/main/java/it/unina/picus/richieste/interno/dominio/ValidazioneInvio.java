package it.unina.picus.richieste.interno.dominio;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.RichiesteApi.DatiInvio;
import it.unina.picus.richieste.api.RichiesteApi.TipoDestinatario;

/**
 * Regole di forma dei dati di invio (#48): campi obbligatori, lunghezze e caratteri ammessi, più il numero
 * facoltativo di persone di un nucleo (#256).
 *
 * <p>Gli errori sono raccolti nell'ordine dei campi del modulo, come prima dell'estrazione.</p>
 */
public final class ValidazioneInvio {

    /** Messaggio per una misura assente o non selezionabile. */
    public static final String ERRORE_MISURA = "Seleziona una misura disponibile";
    /** Messaggio per un comune assente o non presente in catalogo. */
    public static final String ERRORE_COMUNE = "Seleziona un comune del catalogo";
    /** Messaggio per un numero di persone del nucleo inferiore a 1. */
    public static final String ERRORE_PERSONE_NUCLEO = "Indica un numero intero di persone, almeno 1";
    /** Messaggio per un numero di persone indicato per una sola persona. */
    public static final String ERRORE_PERSONE_PERSONA = "Il numero di persone si indica solo per un nucleo familiare";

    private static final String ERRORE_DESTINATARIO = "Seleziona PERSONA o NUCLEO";
    private static final String ERRORE_DESCRIZIONE =
            "Usa testo semplice, fino a 1000 caratteri, senza identificativi degli assistiti";
    private static final int MASSIMO_COMUNE = 50;
    private static final int MASSIMO_DESCRIZIONE = 1000;
    private static final DatiInvio ASSENTI = new DatiInvio(0, null, null, null);

    private ValidazioneInvio() {
    }

    /**
     * Controlla i dati e ne restituisce la forma normalizzata: comune e descrizione senza spazi ai
     * bordi, descrizione vuota come assente. Il numero di persone resta com'è: è ammesso solo per un nucleo.
     *
     * @param dati dati ricevuti, anche {@code null}
     * @return dati normalizzati
     * @throws DatiRichiestaNonValidiException con un errore per ogni campo non valido
     */
    public static DatiInvio normalizza(DatiInvio dati) {
        DatiInvio ricevuti = dati == null ? ASSENTI : dati;
        String comune = senzaSpazi(ricevuti.comuneCodice());
        String descrizione = senzaSpazi(ricevuti.description());
        Map<String, String> errori = new LinkedHashMap<>();
        if (ricevuti.misuraId() <= 0) {
            errori.put("misuraId", ERRORE_MISURA);
        }
        if (ricevuti.tipoDestinatario() == null) {
            errori.put("tipoDestinatario", ERRORE_DESTINATARIO);
        }
        if (!comuneValido(comune)) {
            errori.put("comuneCodice", ERRORE_COMUNE);
        }
        if (descrizione != null && !descrizioneValida(descrizione)) {
            errori.put("description", ERRORE_DESCRIZIONE);
        }
        errorePersoneNucleo(ricevuti).ifPresent(errore -> errori.put("personeNucleo", errore));
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }
        return new DatiInvio(ricevuti.misuraId(), ricevuti.tipoDestinatario(), comune,
                descrizione == null || descrizione.isEmpty() ? null : descrizione, ricevuti.personeNucleo());
    }

    /**
     * Il numero di persone è facoltativo, vale solo per un nucleo e conta almeno una persona. Senza un tipo di
     * destinatario valido resta da controllare solo il minimo: l'errore sul tipo è già segnalato.
     */
    private static Optional<String> errorePersoneNucleo(DatiInvio dati) {
        Integer persone = dati.personeNucleo();
        if (persone == null) {
            return Optional.empty();
        }
        if (dati.tipoDestinatario() == TipoDestinatario.PERSONA) {
            return Optional.of(ERRORE_PERSONE_PERSONA);
        }
        return persone < 1 ? Optional.of(ERRORE_PERSONE_NUCLEO) : Optional.empty();
    }

    private static String senzaSpazi(String testo) {
        return testo == null ? null : testo.strip();
    }

    private static boolean comuneValido(String comune) {
        return comune != null && !comune.isEmpty() && comune.length() <= MASSIMO_COMUNE
                && comune.codePoints().noneMatch(Character::isISOControl);
    }

    private static boolean descrizioneValida(String descrizione) {
        return descrizione.length() <= MASSIMO_DESCRIZIONE
                && descrizione.codePoints().noneMatch(ValidazioneInvio::controlloNonAmmesso);
    }

    private static boolean controlloNonAmmesso(int carattere) {
        return Character.isISOControl(carattere) && carattere != '\n' && carattere != '\r' && carattere != '\t';
    }
}
