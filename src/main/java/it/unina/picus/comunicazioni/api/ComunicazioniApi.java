package it.unina.picus.comunicazioni.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Tipi condivisi delle comunicazioni del Banco, dei riscontri e degli avvisi operativi. Non è un servizio: i casi
 * d'uso del modulo sono esposti dalle rotte HTTP di {@code it.unina.picus.comunicazioni.web} e, verso Richieste,
 * da {@link AvvisiOperativiApi} e {@link AvvisiAnnullamentoApi}.
 */
public final class ComunicazioniApi {

    private ComunicazioniApi() {
    }

    /**
     * Riscontro di un account destinatario, anche se ancora in attesa.
     *
     * @param destinatarioId account destinatario
     * @param nomeVisualizzato nome dell'organizzazione o dell'operatore
     * @param confermataIl istante della prima conferma, oppure {@code null} in assenza di riscontro
     */
    public record Riscontro(UUID destinatarioId, String nomeVisualizzato, Instant confermataIl) {}

    /**
     * Avviso di un evento operativo con i riferimenti da usare nel modulo Richieste.
     *
     * @param id identificativo dell'avviso
     * @param tipo evento che ha generato l'avviso
     * @param richiestaId riferimento alla richiesta
     * @param contattoId riferimento al contatto per gli avvisi di disponibilità, altrimenti {@code null}
     * @param registratoIl istante di registrazione dell'avviso
     * @param nomeMisura misura della richiesta annullata, {@code null} per gli altri avvisi
     * @param comuneCodice comune della richiesta annullata, {@code null} per gli altri avvisi
     */
    public record AvvisoOperativo(UUID id, TipoAvviso tipo, UUID richiestaId, UUID contattoId, Instant registratoIl,
            String nomeMisura, String comuneCodice) {}

    /** Selezioni previste per una comunicazione del Banco. */
    public enum TipoDestinatari {
        /** Tutti gli account organizzativi OPT attivi. */
        TUTTE_LE_OPT,
        /** Account organizzativi OPT selezionati dal Banco. */
        GRUPPO_OPT,
        /** Tutti gli account personali degli operatori attivi. */
        TUTTI_GLI_OPERATORI,
        /** Account personali degli operatori selezionati dal Banco. */
        GRUPPO_OPERATORI
    }

    /** Eventi operativi della pratica comunicati nell'app. */
    public enum TipoAvviso {
        /** Disponibilità da valutare per il contatto ricevuto. */
        RICHIESTA_DISPONIBILITA,
        /** Annullamento della richiesta. */
        RICHIESTA_ANNULLATA,
        /** Contatto di disponibilità ritirato dal Banco o chiuso dall'annullamento della richiesta. */
        CONTATTO_RITIRATO,
        /** Risposta del destinatario arrivata dopo il ritiro del contatto e respinta (#66). */
        RISPOSTA_TARDIVA,
        /** Avviso previsto quando una proposta di appuntamento è disponibile nella pratica. */
        PROPOSTA_APPUNTAMENTO
    }
}
