package it.unina.picus.richieste.interno.persistenza;

import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.DettaglioContatto;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RisorsaRichiesteNonTrovataException;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import it.unina.picus.richieste.interno.dominio.StatiPratica;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;

/** Applica il pattern <em>Data Mapper</em> per condividere le proiezioni dei contatti. */
@Repository
public class ContattiRepositoryJpa implements ContattiRepository {
    private final ContattoDisponibilitaRepository contatti;
    private final EntityManager em;

    public ContattiRepositoryJpa(ContattoDisponibilitaRepository contatti, EntityManager em) {
        this.contatti = contatti;
        this.em = em;
    }

    @Override
    public Optional<Riferimento> cercaRiferimento(UUID id) {
        return contatti.cercaRiferimento(id).map(r -> new Riferimento(r.getRichiestaId(), r.getErogatoreId()));
    }

    @Override
    public Optional<DettaglioContatto> cercaDettaglio(UUID id) {
        return contatti.findOneById(id).map(ContattiRepositoryJpa::dettaglio);
    }

    @Override
    public List<DettaglioContatto> cercaDettagli(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return contatti.findAllByIdIn(Set.copyOf(ids)).stream().map(ContattiRepositoryJpa::dettaglio).toList();
    }

    private static DettaglioContatto dettaglio(ContattoDisponibilitaJpa contatto) {
        var richiesta = contatto.getRichiesta();
        boolean rispondibile = contatto.getEsito() == EsitoContatto.IN_ATTESA
                && StatiPratica.di(richiesta.getStato()).consenteRispostaAiContatti();
        boolean assegnato = contatto.getErogatoreId().equals(richiesta.getErogatoreId());
        return new DettaglioContatto(aDto(contatto), richiesta.getMisuraId(), contatto.getNomeMisura(),
                richiesta.getTipoDestinatario(), richiesta.getComuneCodice(), rispondibile, assegnato);
    }

    @Override
    public ContattoDisponibilita registraEsito(UUID id, EsitoContatto esito) {
        var contatto = contatti.findById(id).orElseThrow(RisorsaRichiesteNonTrovataException::new);
        contatto.aggiornaEsito(esito);
        return aDto(contatto);
    }

    @Override
    public Optional<ContattoDisponibilita> cerca(UUID id) {
        return contatti.findById(id).map(ContattiRepositoryJpa::aDto);
    }

    @Override
    public List<ContattoDisponibilita> storico(UUID richiestaId) {
        return contatti.findAllByRichiesta_IdOrderByOrdineInvioAsc(richiestaId).stream()
                .map(ContattiRepositoryJpa::aDto).toList();
    }

    @Override
    public boolean inAttesa(UUID richiestaId) {
        return contatti.existsByRichiesta_IdAndEsito(richiestaId, EsitoContatto.IN_ATTESA.name());
    }

    @Override
    public Set<UUID> inAttesaPer(UUID erogatoreId) {
        return Set.copyOf(contatti.idPerErogatoreEdEsito(erogatoreId, EsitoContatto.IN_ATTESA.name()));
    }

    @Override
    public ContattoDisponibilita registra(UUID richiestaId, UUID erogatoreId, AmbitoContatto ambito,
            String nomeMisura, Instant istante) {
        var richiesta = em.getReference(RichiestaJpa.class, richiestaId);
        return aDto(contatti.saveAndFlush(ContattoDisponibilitaJpa.crea(richiesta, erogatoreId, ambito, nomeMisura, istante)));
    }

    private static ContattoDisponibilita aDto(ContattoDisponibilitaJpa contatto) {
        return new ContattoDisponibilita(contatto.getId(), contatto.getRichiesta().getId(),
                contatto.getErogatoreId(), contatto.getAmbito(), contatto.getEsito(), contatto.getInviatoIl());
    }
}
