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
     */
    List<FinestraRettifica> elenco(IdentitaAutenticata attore);

    /**
     * {@code PUT /api/monitoraggio/rettifiche/{tipoInvio}} è riservata al Banco.
     * Il corpo riceve {@code abilitate} obbligatorio e {@code scadenza} facoltativa in ISO 8601.
     * Risponde con 200 e la configurazione aggiornata, o 400 per dati non validi.
     */
    FinestraRettifica aggiorna(IdentitaAutenticata attore, TipoInvio tipoInvio, ConfigurazioneRettifica dati);

    /**
     * {@code GET /api/monitoraggio/rettifiche/{tipoInvio}/stato} risponde con 200 e lo stato.
     * Solo Operatore per SCHEDE e OPT per CONTEGGI. La rettifica è consentita se abilitata
     * e la scadenza, quando presente, non è trascorsa.
     */
    StatoRettifica stato(IdentitaAutenticata attore, TipoInvio tipoInvio);

    /**
     * {@code PUT /api/monitoraggio/schede-operatore/{id}} è riservata all'Operatore titolare.
     * Usa il corpo del primo invio e il periodo della scheda. Se sono indicati {@code anno}
     * e {@code trimestre}, devono coincidere con il periodo registrato.
     * Risponde con 200, versione e istante della rettifica. Il dato accettato sostituisce il
     * precedente nel riepilogo. Una finestra chiusa dà 409. Dati non validi danno 400.
     */
    SchedaRettificata rettificaScheda(IdentitaAutenticata attore, UUID id, Trimestre trimestre,
                                    DatiSchedaOperatore dati);

    enum TipoInvio { SCHEDE, CONTEGGI }

    record ConfigurazioneRettifica(boolean abilitate, Instant scadenza) {}

    record FinestraRettifica(TipoInvio tipoInvio, boolean abilitate, Instant scadenza) {}

    record StatoRettifica(boolean consentite, Instant scadenza) {}

    record SchedaRettificata(SchedaSintesi sintesi, DatiSchedaOperatore dati, int versione, Instant rettificataIl) {}
}
