package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAperture;
import it.unina.picus.comunicazioni.interno.dominio.ImpostazioneMisurazione;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Interruttore e riepilogo della misurazione delle aperture per il Banco (#262). Lo spegnimento elimina, nella stessa
 * transazione, tutti gli invii misurati con i loro codici: le immagini delle email già spedite non contano più, anche
 * dopo una riaccensione.
 */
@Service
class ServizioMisurazioneAperture implements MisurazioneAperture {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioMisurazioneAperture.class);

    private final ArchivioAperture archivio;
    private final ConsensiMisurazioneApi consensi;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;

    ServizioMisurazioneAperture(ArchivioAperture archivio, ConsensiMisurazioneApi consensi,
            SegnalazioniApi segnalazioni, Clock clock) {
        this.archivio = archivio;
        this.consensi = consensi;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    @Override
    public StatoMisurazione impostazione(IdentitaAutenticata attore) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        return stato(archivio.impostazione());
    }

    @Override
    @Transactional
    public StatoMisurazione aggiorna(IdentitaAutenticata attore, boolean attiva, long versioneRecord) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        if (!archivio.aggiornaImpostazione(attiva, versioneRecord, attore.accountId(), clock.instant())) {
            throw new ImpostazioneModificataException();
        }
        if (!attiva) {
            int eliminati = archivio.eliminaTuttiGliInvii();
            LOG.info("Misurazione delle aperture spenta dall'account {}: {} invii non più misurati",
                    attore.accountId(), eliminati);
        } else {
            LOG.info("Misurazione delle aperture accesa dall'account {}", attore.accountId());
        }
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
        return stato(archivio.impostazione());
    }

    @Override
    public RiepilogoMisurazione riepilogo(IdentitaAutenticata attore) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        Instant ora = clock.instant();
        List<RiepilogoAperture> gruppi = archivio.conteggi().stream()
                .map(conteggi -> RiepilogoAperture.di(conteggi, ora))
                .toList();
        return new RiepilogoMisurazione(archivio.impostazione().attiva(), gruppi);
    }

    private StatoMisurazione stato(ImpostazioneMisurazione impostazione) {
        return new StatoMisurazione(impostazione, consensi.testiDiProva());
    }
}
