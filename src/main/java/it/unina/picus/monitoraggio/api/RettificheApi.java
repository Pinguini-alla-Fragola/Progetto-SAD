package it.unina.picus.monitoraggio.api;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaSintesi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Finestre di rettifica e correzione delle schede personali.
 */
public interface RettificheApi {

    /**
     * Elenca le configurazioni per schede e conteggi.
     * L'elenco è riservato al Banco. Le rettifiche sono disabilitate per impostazione iniziale.
     *
     * @param attore identità verificata del Banco
     * @return configurazioni di rettifica per schede e conteggi
     * @throws SecurityException se l'attore non è il Banco
     */
    List<FinestraRettifica> elenco(IdentitaAutenticata attore);

    /**
     * Aggiorna l'abilitazione delle rettifiche del tipo indicato, con eventuale scadenza.
     *
     * @param attore identità verificata del Banco
     * @param tipoInvio tipo di rendicontazione da configurare
     * @param dati abilitazione e scadenza della finestra
     * @return configurazione aggiornata
     * @throws SecurityException se l'attore non è il Banco
     * @throws IllegalArgumentException se il tipo di invio o la configurazione non sono validi
     */
    FinestraRettifica aggiorna(IdentitaAutenticata attore, TipoInvio tipoInvio, ConfigurazioneRettifica dati);

    /**
     * Verifica se è aperta la finestra per le schede dell'Operatore o per i conteggi della OPT.
     * La rettifica è consentita se abilitata
     * e la scadenza, quando presente, non è trascorsa.
     *
     * @param attore identità verificata dalla sessione
     * @param tipoInvio tipo di rendicontazione da verificare
     * @return stato della finestra per il tipo richiesto
     * @throws SecurityException se il ruolo dell'attore non può rendicontare per il tipo richiesto
     * @throws IllegalArgumentException se il tipo di invio è assente
     */
    StatoRettifica stato(IdentitaAutenticata attore, TipoInvio tipoInvio);

    /**
     * Corregge la scheda dell'Operatore titolare durante la finestra di rettifica.
     * Se fornito, il trimestre deve coincidere con il periodo registrato. L'implementazione
     * delle rettifiche dovrà rendere disponibile la versione corrente letta dall'archivio
     * nel dettaglio restituito da
     * {@link SchedeOperatoreApi#consultaSchedaOperatore(IdentitaAutenticata, UUID)}.
     * Il chiamante usa quella versione per inviare la rettifica.
     * Il controllo della versione e l'aggiornamento sono atomici. Tra due rettifiche concorrenti
     * della stessa versione, solo una può essere accettata. I dati accettati sostituiscono i
     * precedenti nel riepilogo.
     *
     * @param attore identità verificata dell’Operatore titolare
     * @param id identificativo della scheda
     * @param trimestre periodo della scheda, se fornito
     * @param dati dati dichiarati con la rettifica
     * @param versioneAttesa versione della scheda su cui è stata preparata la rettifica
     * @return scheda aggiornata con versione e istante della rettifica
     * @throws SecurityException se l'attore non è un Operatore titolare o la scheda non esiste
     * @throws IllegalArgumentException se il periodo, la versione attesa o i dati non sono validi
     * @throws IllegalStateException se la finestra è chiusa o la versione attesa non coincide con quella corrente
     */
    SchedaRettificata rettificaScheda(IdentitaAutenticata attore, UUID id, Trimestre trimestre,
                                    DatiSchedaOperatore dati, int versioneAttesa);

    /** Tipo di rendicontazione a cui si applica la finestra. */
    enum TipoInvio {
        /** Schede trimestrali personali degli Operatori. */
        SCHEDE,
        /** Conteggi trimestrali delle OPT. */
        CONTEGGI
    }

    /**
     * Dati di aggiornamento della finestra di rettifica.
     *
     * @param abilitate indica se il Banco consente le rettifiche
     * @param scadenza eventuale termine della finestra
     */
    record ConfigurazioneRettifica(boolean abilitate, Instant scadenza) {}

    /**
     * Configurazione di rettifica per un tipo di invio.
     *
     * @param tipoInvio tipo di rendicontazione configurato
     * @param abilitate indica se il Banco ha abilitato le rettifiche
     * @param scadenza termine della finestra, se presente
     */
    record FinestraRettifica(TipoInvio tipoInvio, boolean abilitate, Instant scadenza) {}

    /**
     * Esito corrente del controllo sulla finestra.
     *
     * @param consentite indica se le rettifiche sono attualmente consentite
     * @param scadenza termine della finestra, se presente
     */
    record StatoRettifica(boolean consentite, Instant scadenza) {}

    /**
     * Scheda personale dopo l’accettazione della rettifica.
     *
     * @param sintesi riferimento al primo invio della scheda
     * @param dati dati risultanti dalla rettifica
     * @param versione numero della versione accettata
     * @param rettificataIl istante di accettazione della rettifica
     */
    record SchedaRettificata(SchedaSintesi sintesi, DatiSchedaOperatore dati, int versione, Instant rettificataIl) {}
}
