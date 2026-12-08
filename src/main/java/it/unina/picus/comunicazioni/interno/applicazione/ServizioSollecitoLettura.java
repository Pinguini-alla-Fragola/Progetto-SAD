package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Notifica e avviso email del promemoria si registrano insieme: o arrivano entrambi, o nessuno dei due. Se qualcuno
 * riceve il promemoria, la consegna delle email parte al commit invece di aspettare il controllo periodico.
 */
@Service
class ServizioSollecitoLettura implements SollecitoLettura {

    private final ArchivioComunicazioni archivio;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    ServizioSollecitoLettura(ArchivioComunicazioni archivio, ApplicationEventPublisher eventi, Clock clock) {
        this.archivio = archivio;
        this.eventi = eventi;
        this.clock = clock;
    }

    @Override
    @Transactional
    public int sollecita(IdentitaAutenticata attore, UUID comunicazioneId) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        int sollecitati = archivio.sollecitaChiNonHaLetto(comunicazioneId, clock.instant())
                .orElseThrow(RisorsaComunicazioniNonTrovataException::new);
        if (sollecitati > 0) {
            eventi.publishEvent(new AvvisiEmailAccodati(comunicazioneId));
        }
        return sollecitati;
    }
}
