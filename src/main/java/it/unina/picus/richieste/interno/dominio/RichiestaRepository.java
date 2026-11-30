package it.unina.picus.richieste.interno.dominio;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;

/** Porta di persistenza del modulo Richieste. */
public interface RichiestaRepository {
    /** Registra atomicamente l'invio oppure restituisce quello già presente con la stessa chiave. */
    RichiestaDiMisura registra(RichiestaDiMisura richiesta);

    /** Cerca una pratica senza modificarla. */
    Optional<RichiestaDiMisura> cercaPerId(UUID id);

    /**
     * Verifica l'esistenza di una pratica senza caricarne i dettagli.
     *
     * @param id identificativo della pratica
     * @return se la pratica esiste
     */
    boolean esiste(UUID id);

    /** Rilegge e blocca la pratica fino alla fine della transazione chiamante. */
    Optional<RichiestaDiMisura> cercaPerAggiornamento(UUID id);

    /** Salva la transizione della pratica già bloccata nella stessa transazione. */
    void aggiorna(RichiestaDiMisura richiesta);

    /** Conta gli appuntamenti confermati futuri per erogatore con una query aggregata. */
    Map<UUID, Integer> carichiConfermati(Instant da);

    /** Cerca un invio nel solo perimetro della OPT titolare. */
    Optional<RichiestaDiMisura> cercaPerInvio(UUID titolareId, UUID riferimentoInvio);

    /** Elenca le pratiche della OPT in ordine cronologico stabile. */
    List<RichiestaDiMisura> cercaPerTitolare(UUID titolareId);

    /** Elenca solo le pratiche aperte in ordine cronologico stabile. */
    List<RichiestaDiMisura> codaBanco();

    /** Elenca le richieste assegnate allo stesso account. */
    List<RichiestaDiMisura> cercaPerErogatore(UUID erogatoreId);

    /** Registra la data della transizione con esito sulla pratica già bloccata. */
    void registraDataEsito(UUID richiestaId, Instant istante);

    List<Long> misureInArchivio();

    PaginaEsiti cercaEsiti(FiltroEsiti filtro, int offset, int limite);

    record FiltroEsiti(Set<StatoRichiesta> stati, Instant da, Instant primaDi,
                      Set<Long> misure, Set<UUID> organizzazioni) {}

    record Esito(RichiestaDiMisura richiesta, Instant dataEsito) {}

    record PaginaEsiti(List<Esito> elementi, long totale) {}
}
