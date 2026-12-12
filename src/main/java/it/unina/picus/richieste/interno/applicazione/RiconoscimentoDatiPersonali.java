package it.unina.picus.richieste.interno.applicazione;

import java.util.List;

import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione;

/**
 * Riconoscimento dei dati personali prima del salvataggio (#257): nella descrizione di una richiesta, nel motivo di un
 * annullamento e nelle preferenze di una proposta di appuntamento. L'implementazione può usare un servizio fuori dal
 * processo, purché nell'ambiente di PICUS: il testo non lascia l'installazione e non compare nei log.
 */
@FunctionalInterface
public interface RiconoscimentoDatiPersonali {

    /**
     * Scompone una descrizione in parti da conservare e dati personali da sostituire.
     *
     * @param descrizione descrizione già validata, non vuota
     * @return frammenti nell'ordine del testo
     * @throws OscuramentoNonDisponibileException se il riconoscimento non risponde in tempo o in modo valido
     */
    List<FrammentoDescrizione> scomponi(String descrizione);

    /**
     * Dice se il riconoscimento può rispondere adesso, per esempio prima di mostrare il campo della descrizione.
     * L'invio resta comunque rifiutato se il servizio smette di rispondere dopo il controllo.
     *
     * @return {@code true} se un invio con descrizione può essere oscurato; i soli controlli sui formati, senza
     *         servizio esterno, lo sono sempre
     */
    default boolean disponibile() {
        return true;
    }
}
