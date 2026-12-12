package it.unina.picus.richieste.interno.applicazione;

import it.unina.picus.comunicazioni.api.DestinatariAvvisi;
import it.unina.picus.comunicazioni.api.RiferimentoPratica;
import it.unina.picus.richieste.interno.dominio.ContattiRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Fornisce a Comunicazioni i soli riferimenti necessari alla consegna e i contatti che aspettano una risposta. */
@Component
@Transactional(readOnly = true)
class DestinatariDisponibilita implements DestinatariAvvisi {
    private final ContattiRepository contatti;

    DestinatariDisponibilita(ContattiRepository contatti) {
        this.contatti = contatti;
    }

    @Override
    public Optional<RiferimentoPratica> riferimento(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        return contatti.cercaDettaglio(contattoId)
                .filter(d -> d.contatto().richiestaId().equals(richiestaId)
                        && d.contatto().erogatoreId().equals(destinatarioId))
                .map(d -> new RiferimentoPratica(richiestaId, d.nomeMisura(), d.comuneCodice()));
    }

    @Override
    public Set<UUID> contattiInAttesa(UUID destinatarioId) {
        return contatti.inAttesaPer(destinatarioId);
    }
}
