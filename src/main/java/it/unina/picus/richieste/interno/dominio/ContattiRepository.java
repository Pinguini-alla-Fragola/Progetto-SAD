package it.unina.picus.richieste.interno.dominio;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;

/** Porta di persistenza dei contatti di disponibilità. */
public interface ContattiRepository {
    /**
     * Legge pratica e destinatario prima del lock. L'esito viene caricato dopo il lock.
     *
     * @param contattoId identificativo del contatto
     * @return riferimento al contatto, se presente
     */
    Optional<Riferimento> cercaRiferimento(UUID contattoId);

    /**
     * Carica la proiezione con i dati necessari a valutare la disponibilità.
     *
     * @param contattoId identificativo del contatto
     * @return dettaglio minimo del contatto, se presente
     */
    Optional<DettaglioContatto> cercaDettaglio(UUID contattoId);

    /**
     * Cerca il contatto ancora aperto dello specifico destinatario sulla pratica.
     * @param richiestaId pratica da consultare
     * @param erogatoreId account autenticato dell'erogatore
     * @return dettaglio minimo solo se la risposta è ancora ammessa
     */
    Optional<DettaglioContatto> cercaRispondibile(UUID richiestaId, UUID erogatoreId);

    /**
     * Carica in una sola lettura i dettagli di più contatti.
     *
     * @param contattoIds identificativi dei contatti
     * @return dettagli dei contatti trovati; gli identificativi sconosciuti sono ignorati
     */
    List<DettaglioContatto> cercaDettagli(Collection<UUID> contattoIds);

    /**
     * Persiste l'esito calcolato dal caso d'uso sotto il lock della pratica.
     *
     * @param contattoId identificativo del contatto
     * @param esito esito da salvare
     * @return contatto con l'esito registrato
     * @throws RisorsaRichiesteNonTrovataException se il contatto non esiste
     */
    ContattoDisponibilita registraEsito(UUID contattoId, EsitoContatto esito);

    /** Legge il contatto corrente. */
    Optional<ContattoDisponibilita> cerca(UUID contattoId);
    /** Ricostruisce i tentativi nel loro ordine persistente. */
    List<ContattoDisponibilita> storico(UUID richiestaId);
    /**
     * Contatti indirizzati all'erogatore che aspettano ancora la sua risposta.
     *
     * @param erogatoreId account destinatario
     * @return identificativi dei contatti in attesa
     */
    Set<UUID> inAttesaPer(UUID erogatoreId);

    /** Registra un tentativo e rende visibile la riga nella transazione chiamante. */
    ContattoDisponibilita registra(UUID richiestaId, UUID erogatoreId, AmbitoContatto ambito,
            String nomeMisura, Instant istante);

    /**
     * Identificativi immutabili utili per autorizzare il destinatario e bloccare la pratica.
     *
     * @param richiestaId pratica associata al contatto
     * @param erogatoreId account destinatario
     */
    record Riferimento(UUID richiestaId, UUID erogatoreId) {}

    /** Pagina dei contatti indirizzati all'erogatore, limitata ai rispondibili se richiesto. */
    Pagina<DettaglioContatto> ricevuti(UUID erogatore, boolean tutte, Paginazione pagina);
}
