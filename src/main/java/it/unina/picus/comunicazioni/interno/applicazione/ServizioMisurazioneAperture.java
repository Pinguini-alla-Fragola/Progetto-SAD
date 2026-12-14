package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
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
import it.unina.picus.comunicazioni.interno.dominio.RegoleAperture;
import it.unina.picus.comunicazioni.interno.dominio.RiepilogoAperture;
import it.unina.picus.utenze.api.ConsensiMisurazioneApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Interruttore e riepilogo della misurazione delle aperture per il Banco (#262). Lo spegnimento chiude, nella stessa
 * transazione, tutte le campagne: le immagini delle email già spedite non contano più, anche dopo una riaccensione. Il
 * riepilogo legge i totali a ogni richiesta, senza attendere la fine del mese.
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
            int chiuse = archivio.chiudiTutteLeCampagne();
            LOG.info("Misurazione delle aperture spenta dall'account {}: {} campagne non più misurate",
                    attore.accountId(), chiuse);
        } else {
            LOG.info("Misurazione delle aperture accesa dall'account {}", attore.accountId());
        }
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
        return stato(archivio.impostazione());
    }

    @Override
    public RiepilogoMisurazione riepilogo(IdentitaAutenticata attore) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        List<RiepilogoAperture> gruppi = archivio.conteggi(RegoleAperture.SOGLIA_EMAIL).stream()
                .map(RiepilogoAperture::di)
                .toList();
        return new RiepilogoMisurazione(archivio.impostazione().attiva(), gruppi);
    }

    private StatoMisurazione stato(ImpostazioneMisurazione impostazione) {
        return new StatoMisurazione(impostazione, consensi.testiDiProva());
    }
}
