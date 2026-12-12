package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import it.unina.picus.utenze.api.ConsensoMisurazioneRevocato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.ArchivioConsensi;
import it.unina.picus.utenze.interno.dominio.SceltaConsenso;
import it.unina.picus.utenze.interno.dominio.TestoLegale;
import it.unina.picus.utenze.interno.dominio.TipoConsenso;

/**
 * Consensi di OPT e operatori sui testi (#262). La scelta sulla misurazione delle aperture si aggiunge alle precedenti;
 * una revoca pubblica {@link ConsensoMisurazioneRevocato} nella stessa transazione, dopo il lock dell'account, così chi
 * spedisce email misurate elimina subito le immagini già spedite.
 */
@Service
class ServizioConsensiAccount implements ConsensiAccount, ConsensiMisurazioneApi {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioConsensiAccount.class);

    private final ArchivioConsensi archivio;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    ServizioConsensiAccount(ArchivioConsensi archivio, ApplicationEventPublisher eventi, Clock clock) {
        this.archivio = archivio;
        this.eventi = eventi;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public StatoConsensi stato(IdentitaAutenticata account) {
        verificaDestinatario(account);
        return leggi(account.accountId());
    }

    @Override
    @Transactional
    public StatoConsensi scegliMisurazione(IdentitaAutenticata account, boolean consenso, String versioneLetta) {
        verificaDestinatario(account);
        String inVigore = TipoConsenso.MISURAZIONE_APERTURE.testo().versione();
        if (consenso && !inVigore.equals(versioneLetta)) {
            throw new TestiCambiatiException();
        }
        UUID accountId = account.accountId();
        archivio.bloccaAccount(accountId);
        archivio.registra(accountId, TipoConsenso.MISURAZIONE_APERTURE, consenso, inVigore, clock.instant());
        if (!consenso) {
            eventi.publishEvent(new ConsensoMisurazioneRevocato(accountId));
        }
        LOG.info("Misurazione delle aperture {} dall'account {}", consenso ? "consentita" : "revocata", accountId);
        return leggi(accountId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean misurazioneConsentita(UUID accountId) {
        return archivio.misurazioneDiUnDestinatario(accountId).filter(SceltaConsenso::valida).isPresent();
    }

    @Override
    public boolean testiDiProva() {
        return TestoLegale.TERMINI.diProva() || TestoLegale.INFORMATIVA.diProva();
    }

    private StatoConsensi leggi(UUID accountId) {
        return new StatoConsensi(archivio.ultima(accountId, TipoConsenso.TERMINI),
                archivio.ultima(accountId, TipoConsenso.MISURAZIONE_APERTURE));
    }

    /** Solo OPT e operatori ricevono le email misurate e scelgono dal profilo. */
    private static void verificaDestinatario(IdentitaAutenticata account) {
        boolean destinatario = account != null && account.accountId() != null
                && (account.ruolo() == RuoloUtente.OPT || account.ruolo() == RuoloUtente.OPERATORE);
        ControlloAccesso.richiedi(destinatario, "Scelte riservate alle OPT e agli operatori");
    }
}
