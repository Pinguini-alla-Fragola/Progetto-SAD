package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.util.UUID;

import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi.PassaggioTrimestre;
import it.unina.picus.utenze.api.RuoloUtente;

/** Eventi del servizio della rendicontazione che PICUS trasforma in segnali per i browser e notifiche del Banco. */
public sealed interface EventoRendicontazione {

    /**
     * Scheda inviata o rettificata: la rileggono il Banco e l'autore.
     *
     * @param schedaId scheda
     * @param autoreId account che l'ha inviata
     */
    record SchedaCambiata(UUID schedaId, UUID autoreId) implements EventoRendicontazione {}

    /**
     * Regole delle rettifiche cambiate per un tipo di scheda.
     *
     * @param compilatori ruolo che compila quel tipo di scheda: {@code OPT} oppure {@code OPERATORE}
     */
    record RegoleCambiate(RuoloUtente compilatori) implements EventoRendicontazione {}

    /** Elenco delle figure professionali cambiato dal Banco: lo rileggono il Banco e gli operatori. */
    record FigureCambiate() implements EventoRendicontazione {}

    /**
     * Trimestre diventato completo o di nuovo incompleto.
     *
     * @param passaggio completato o riaperto
     * @param anno anno del trimestre
     * @param trimestre numero del trimestre, da 1 a 4
     * @param progressivo numero del passaggio per quel trimestre
     */
    record CambioTrimestre(PassaggioTrimestre passaggio, int anno, int trimestre, int progressivo)
            implements EventoRendicontazione {}

    /**
     * Evento di un tipo che questa versione di PICUS non conosce: si conferma e si ignora.
     *
     * @param tipo tipo dichiarato nella busta
     */
    record Ignorato(String tipo) implements EventoRendicontazione {}
}
