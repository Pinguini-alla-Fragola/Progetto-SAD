package it.unina.picus.comunicazioni.interno.dominio;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi.RichiestaAnnullata;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Dove si registrano e si leggono gli avvisi operativi. Le scritture sono idempotenti e usano la transazione
 * aperta dal chiamante (vedi l'adattatore in {@code interno.persistenza}).
 */
public interface ArchivioAvvisi {

    /**
     * Registra l'avviso di disponibilità del contatto, una sola volta per contatto.
     *
     * @param richiestaId pratica associata
     * @param contattoId contatto da aprire per rispondere
     * @param destinatarioId account interpellato
     * @param istante istante di registrazione
     */
    void registraDisponibilita(UUID richiestaId, UUID contattoId, UUID destinatarioId, Instant istante);

    /**
     * Registra l'avviso di ritiro del contatto, una sola volta per contatto.
     *
     * @param richiestaId pratica associata
     * @param contattoId contatto ritirato
     * @param destinatarioId erogatore del contatto
     * @param istante istante di registrazione
     */
    void registraRitiro(UUID richiestaId, UUID contattoId, UUID destinatarioId, Instant istante);

    /**
     * Registra l'avviso della risposta arrivata dopo il ritiro, una sola volta per contatto.
     *
     * @param richiestaId pratica associata
     * @param contattoId contatto ritirato
     * @param destinatarioId erogatore del contatto
     * @param istante istante di registrazione
     */
    void registraRispostaTardiva(UUID richiestaId, UUID contattoId, UUID destinatarioId, Instant istante);

    /**
     * Registra l'avviso di annullamento per un destinatario, una sola volta per richiesta e destinatario.
     *
     * @param richiesta richiesta annullata con i riferimenti da mostrare nell'avviso
     * @param destinatarioId account coinvolto
     * @param istante istante di registrazione
     */
    void registraAnnullamento(RichiestaAnnullata richiesta, UUID destinatarioId, Instant istante);

    /**
     * Elenca gli avvisi di un account in ordine di registrazione.
     *
     * @param destinatarioId account destinatario
     * @return avvisi dell'account
     */
    List<AvvisoOperativo> elencoPer(UUID destinatarioId);
}
