package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;

import it.unina.picus.comunicazioni.api.AzioniComunicazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.OrigineConferma;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Espone agli altri moduli la conferma di lettura, il promemoria del Banco e la lettura delle notifiche, con i casi
 * d'uso e i controlli delle pagine. I servizi delegati partecipano alla transazione aperta dalla conferma
 * dell'azione, così l'effetto e l'esito vengono registrati insieme.
 */
@Service
class ServizioAzioniComunicazioni implements AzioniComunicazioniApi {

    private final ServizioConfermaRicezione conferme;
    private final SollecitoLettura solleciti;
    private final ServizioNotifiche notifiche;

    ServizioAzioniComunicazioni(ServizioConfermaRicezione conferme, SollecitoLettura solleciti,
            ServizioNotifiche notifiche) {
        this.conferme = conferme;
        this.solleciti = solleciti;
        this.notifiche = notifiche;
    }

    @Override
    public Instant confermaLettura(IdentitaAutenticata attore, UUID comunicazioneId) {
        return conferme.confermaRicezione(attore, comunicazioneId, OrigineConferma.PULSANTE).confermataIl();
    }

    @Override
    public int ricordaLettura(IdentitaAutenticata attore, UUID comunicazioneId) {
        try {
            return solleciti.sollecita(attore, comunicazioneId, null);
        } catch (PromemoriaRavvicinatoException e) {
            throw new IllegalStateException(e.getMessage(), e);
        }
    }

    @Override
    public int segnaNotificheLette(IdentitaAutenticata attore, Instant fino) {
        return notifiche.segnaTutteLette(attore, null, fino);
    }
}
