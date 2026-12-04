package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

/**
 * Chi ha cambiato lo stato di una pratica e quando, come lo registra lo storico delle transizioni.
 * Dell'autore restano solo account e ruolo.
 *
 * @param attoreId account che ha dato il comando, {@code null} per un cambio automatico
 * @param ruolo ruolo dell'account, {@code null} per un cambio automatico
 * @param avvenutaIl istante del cambio, ridotto ai microsecondi che il database conserva
 */
public record OrigineTransizione(UUID attoreId, RuoloUtente ruolo, Instant avvenutaIl) {

    /**
     * Controlla che autore e ruolo siano entrambi presenti o entrambi assenti e riduce l'istante
     * ai microsecondi, così chi lo riceve vede lo stesso valore salvato nello storico.
     *
     * @throws IllegalArgumentException se manca solo uno dei due
     * @throws NullPointerException se manca l'istante
     */
    public OrigineTransizione {
        avvenutaIl = Objects.requireNonNull(avvenutaIl, "avvenutaIl").truncatedTo(ChronoUnit.MICROS);
        if ((attoreId == null) != (ruolo == null)) {
            throw new IllegalArgumentException("Autore e ruolo vanno indicati insieme");
        }
    }

    /**
     * Cambio chiesto da un account con un comando.
     *
     * @param attore identità verificata che ha dato il comando
     * @param istante istante del cambio
     * @return origine con account e ruolo dell'attore
     */
    public static OrigineTransizione comando(IdentitaAutenticata attore, Instant istante) {
        return new OrigineTransizione(attore.accountId(), attore.ruolo(), istante);
    }

    /**
     * Invio della pratica, che spetta sempre alla OPT titolare.
     *
     * @param richiesta pratica appena inviata
     * @return origine con la OPT titolare e l'istante di invio
     */
    public static OrigineTransizione invio(RichiestaDiMisura richiesta) {
        return new OrigineTransizione(richiesta.titolareId(), RuoloUtente.OPT, richiesta.inviataIl());
    }

    /**
     * Cambio eseguito dal sistema senza un comando, come l'annullamento dopo la revoca dell'erogatore.
     *
     * @param istante istante del cambio
     * @return origine senza autore
     */
    public static OrigineTransizione automatica(Instant istante) {
        return new OrigineTransizione(null, null, istante);
    }
}
