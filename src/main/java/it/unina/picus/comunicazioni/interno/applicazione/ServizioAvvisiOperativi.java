package it.unina.picus.comunicazioni.interno.applicazione;

import it.unina.picus.comunicazioni.api.AvvisiAnnullamentoApi;
import it.unina.picus.comunicazioni.api.AvvisiOperativiApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.AvvisoOperativo;
import it.unina.picus.comunicazioni.api.DestinatariAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Consegna in-app atomica con il comando sulla richiesta, nella transazione del modulo Richieste. */
@Service
@Transactional(readOnly = true)
class ServizioAvvisiOperativi implements AvvisiOperativiApi, AvvisiAnnullamentoApi {
    private final ArchivioAvvisi archivio;
    private final Clock clock;
    private final DestinatariAvvisi destinatari;

    ServizioAvvisiOperativi(ArchivioAvvisi archivio, Clock clock, DestinatariAvvisi destinatari) {
        this.archivio = archivio;
        this.clock = clock;
        this.destinatari = destinatari;
    }

    @Override
    @Transactional
    public void avvisaDisponibilita(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        verificaRiferimenti(richiestaId, contattoId, destinatarioId);
        archivio.registraDisponibilita(richiestaId, contattoId, destinatarioId, clock.instant());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaRitiro(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        verificaRiferimenti(richiestaId, contattoId, destinatarioId);
        archivio.registraRitiro(richiestaId, contattoId, destinatarioId, clock.instant());
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaRispostaTardiva(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        verificaRiferimenti(richiestaId, contattoId, destinatarioId);
        archivio.registraRispostaTardiva(richiestaId, contattoId, destinatarioId, clock.instant());
    }

    /** Un avviso legato a un contatto va al solo destinatario di quel contatto. */
    private void verificaRiferimenti(UUID richiestaId, UUID contattoId, UUID destinatarioId) {
        if (richiestaId == null || contattoId == null || destinatarioId == null) {
            throw new IllegalArgumentException("Riferimenti dell'avviso obbligatori");
        }
        if (!destinatari.corrisponde(richiestaId, contattoId, destinatarioId)) {
            throw new IllegalArgumentException("Riferimenti dell'avviso non coerenti con il contatto");
        }
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void avvisaAnnullamento(RichiestaAnnullata richiesta, Set<UUID> destinatari) {
        var istante = clock.instant();
        for (UUID destinatarioId : destinatari) {
            archivio.registraAnnullamento(richiesta, destinatarioId, istante);
        }
    }

    @Override
    public List<AvvisoOperativo> elencoAvvisiOperativi(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null && attore.ruolo() != null,
                "Identità verificata obbligatoria");
        return archivio.elencoPer(attore.accountId());
    }
}
