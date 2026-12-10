package it.unina.picus.shared;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.GestioneOffertaOptApi;
import it.unina.picus.catalogo.api.RicercaErogatoriApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.interno.applicazione.AvvisiEmailComunicazioni;
import it.unina.picus.monitoraggio.interno.applicazione.CompilazioneSchede;
import it.unina.picus.monitoraggio.interno.applicazione.ConsultazioneSchede;
import it.unina.picus.monitoraggio.interno.applicazione.RiepilogoTrimestri;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.interno.applicazione.ServizioAnnullamentoRichieste;
import it.unina.picus.utenze.api.UtenzeApi;

/**
 * Capacità pubbliche usate dalla suite #28, con la disponibilità attesa nell'incremento corrente.
 *
 * <p>Una capacità <b>consegnata</b> deve essere presente nel contesto Spring: se manca il test fallisce,
 * perché è una regressione. Una capacità <b>non ancora consegnata</b> sospende i soli casi che la usano.
 * Quando un caso d'uso viene integrato su {@code main} basta impostare qui {@code consegnata = true}:
 * da quel momento i suoi casi vengono eseguiti e un'eventuale assenza viene segnalata.</p>
 *
 * <p>Stato allineato a {@code main} dopo #106, #107, #117, #124, #189, #205 e #206.</p>
 */
public enum Capacita {

    /** Identità verificate e dati minimi degli account (#25). */
    UTENZE(UtenzeApi.class, true),
    /** Importazione delle OPT da CSV (#24), consegnata con la #202: solo rotta HTTP, dati riletti da Utenze. */
    IMPORTAZIONE_OPT(UtenzeApi.class, true),
    /** Invio della richiesta (#48). */
    INVIO_RICHIESTE(InvioRichiesteApi.class, true),
    /** Elenco proprio, coda del Banco e consultazione della richiesta (#48). */
    CONSULTAZIONE_RICHIESTE(ConsultazioneRichiesteApi.class, true),
    /** Presa in carico, ricerca, contatto, assegnazione, conferma e rifiuto definitivo (#49, #52). */
    COORDINAMENTO_RICHIESTE(CoordinamentoRichiesteApi.class, true),
    /** Misure e comuni del catalogo. */
    CONSULTAZIONE_CATALOGO(ConsultazioneCatalogoApi.class, true),
    /** Erogatori compatibili con misura e comune. */
    RICERCA_EROGATORI(RicercaErogatoriApi.class, true),
    /** Avvisi operativi dell'account autenticato. */
    AVVISI_OPERATIVI(AvvisiOperativiApi.class, true),
    /** Annullamento della richiesta da parte degli account coinvolti (#54). */
    ANNULLAMENTO_RICHIESTE(ServizioAnnullamentoRichieste.class, true),
    /** Offerta delle OPT (#47). */
    OFFERTA_OPT(GestioneOffertaOptApi.class, true),
    /** Invio e rettifica della scheda trimestrale di operatori e OPT sul modello del committente (#363-#366). */
    SCHEDE_TRIMESTRALI(CompilazioneSchede.class, true),
    /** Lettura di una scheda inviata: il Banco tutte, operatori e OPT le proprie. */
    CONSULTAZIONE_SCHEDE(ConsultazioneSchede.class, true),
    /** Quadro di un trimestre per il Banco: totali e chi ha inviato la scheda. */
    RIEPILOGO_TRIMESTRI(RiepilogoTrimestri.class, true),
    /** Avvisi email delle comunicazioni del Banco: stato per destinatario e ripetizione dei non riusciti (#261). */
    AVVISI_EMAIL_COMUNICAZIONI(AvvisiEmailComunicazioni.class, true);

    private final Class<?> contratto;
    private final boolean consegnata;

    Capacita(Class<?> contratto, boolean consegnata) {
        this.contratto = contratto;
        this.consegnata = consegnata;
    }

    /**
     * Contratto pubblico che espone la capacità.
     *
     * @return interfaccia {@code *Api} del modulo, oppure il servizio che implementa il caso d'uso
     */
    public Class<?> contratto() {
        return contratto;
    }

    /**
     * Indica se la capacità è già integrata nell'incremento corrente.
     *
     * @return {@code true} se la sua assenza è una regressione
     */
    public boolean consegnata() {
        return consegnata;
    }
}