package it.unina.picus.monitoraggio.api;

import it.unina.picus.monitoraggio.api.MonitoraggioApi.DatiSchedaOperatore;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.SchedaSintesi;
import it.unina.picus.monitoraggio.api.MonitoraggioApi.Trimestre;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Finestre di rettifica e correzione delle schede personali. Le scritture richiedono CSRF.
 * Le API rispondono con 401 per una sessione assente e 403 per accessi non consentiti.
 */
public interface RettificheApi {

    /**
     * {@code GET /api/monitoraggio/rettifiche} risponde con 200 e le configurazioni SCHEDE e CONTEGGI.
     * L'elenco è riservato al Banco. Le rettifiche sono disabilitate per impostazione iniziale.
     *
     * @param attore identità verificata del Banco
     * @return configurazioni di rettifica per schede e conteggi
     */
    List<FinestraRettifica> elenco(IdentitaAutenticata attore);

    /**
     * {@code PUT /api/monitoraggio/rettifiche/{tipoInvio}} è riservata al Banco.
     * Il corpo riceve {@code abilitate} obbligatorio e {@code scadenza} facoltativa in ISO 8601.
     * Risponde con 200 e la configurazione aggiornata, o 400 per dati non validi.
     *
     * @param attore identità verificata del Banco
     * @param tipoInvio tipo di rendicontazione da configurare
     * @param dati abilitazione e scadenza della finestra
     * @return configurazione aggiornata
     */
    FinestraRettifica aggiorna(IdentitaAutenticata attore, TipoInvio tipoInvio, ConfigurazioneRettifica dati);

    /**
     * {@code GET /api/monitoraggio/rettifiche/{tipoInvio}/stato} risponde con 200 e lo stato.
     * Solo Operatore per SCHEDE e OPT per CONTEGGI. La rettifica è consentita se abilitata
     * e la scadenza, quando presente, non è trascorsa.
     *
     * @param attore identità verificata dalla sessione
     * @param tipoInvio tipo di rendicontazione da verificare
     * @return stato della finestra per il tipo richiesto
     */
    StatoRettifica stato(IdentitaAutenticata attore, TipoInvio tipoInvio);

    /**
     * {@code PUT /api/monitoraggio/schede-operatore/{id}} è riservata all'Operatore titolare.
     * Usa il corpo del primo invio e il periodo della scheda. Se sono indicati {@code anno}
     * e {@code trimestre}, devono coincidere con il periodo registrato.
     * Risponde con 200, versione e istante della rettifica. Il dato accettato sostituisce il
     * precedente nel riepilogo. Una finestra chiusa dà 409. Dati non validi danno 400.
     *
     * @param attore identità verificata dell’Operatore titolare
     * @param id identificativo della scheda
     * @param trimestre periodo della scheda, se fornito
     * @param dati dati dichiarati con la rettifica
     * @return scheda aggiornata con versione e istante della rettifica
     */
    SchedaRettificata rettificaScheda(IdentitaAutenticata attore, UUID id, Trimestre trimestre,
                                    DatiSchedaOperatore dati);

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
