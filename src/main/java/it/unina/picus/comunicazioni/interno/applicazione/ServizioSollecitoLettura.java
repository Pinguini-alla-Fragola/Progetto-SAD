package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Notifica e avviso email del promemoria si registrano insieme: o arrivano entrambi, o nessuno dei due. */
@Service
class ServizioSollecitoLettura implements SollecitoLettura {

    private final ArchivioComunicazioni archivio;
    private final Clock clock;

    ServizioSollecitoLettura(ArchivioComunicazioni archivio, Clock clock) {
        this.archivio = archivio;
        this.clock = clock;
    }

    @Override
    @Transactional
    public int sollecita(IdentitaAutenticata attore, UUID comunicazioneId) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        return archivio.sollecitaChiNonHaLetto(comunicazioneId, clock.instant())
                .orElseThrow(RisorsaComunicazioniNonTrovataException::new);
    }
}
