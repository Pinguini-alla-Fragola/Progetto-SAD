package it.unina.picus.comunicazioni.interno.applicazione;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.api.LettureComunicazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ComunicazioneSalvata;
import it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.GenereComunicazione;
import it.unina.picus.comunicazioni.interno.dominio.TestoComunicazione;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Espone agli altri moduli le stesse letture delle pagine delle comunicazioni e del centro notifiche, con gli stessi
 * controlli di accesso.
 */
@Service
@Transactional(readOnly = true)
class ServizioLettureComunicazioni implements LettureComunicazioniApi {

    private static final String DA_CONFERMARE = "da-confermare";

    private final ConsultazioneComunicazioni consultazione;
    private final ServizioNotifiche notifiche;

    ServizioLettureComunicazioni(ConsultazioneComunicazioni consultazione, ServizioNotifiche notifiche) {
        this.consultazione = consultazione;
        this.notifiche = notifiche;
    }

    @Override
    public Pagina<Notifica> notifiche(IdentitaAutenticata attore, CategoriaNotifica categoria, boolean soloNonLette,
            Paginazione pagina) {
        return notifiche.elenco(attore, new FiltroNotifiche(categoria, soloNonLette), pagina);
    }

    @Override
    public long notificheNonLette(IdentitaAutenticata attore) {
        return notifiche.nonLette(attore);
    }

    @Override
    public Pagina<SintesiComunicazione> inviate(IdentitaAutenticata attore, Paginazione pagina) {
        return consultazione.inviate(attore, elenco(null, pagina)).map(ServizioLettureComunicazioni::sintesi);
    }

    @Override
    public Pagina<SintesiComunicazione> ricevute(IdentitaAutenticata attore, boolean soloDaConfermare,
            Paginazione pagina) {
        return consultazione.ricevute(attore, elenco(soloDaConfermare ? DA_CONFERMARE : null, pagina))
                .map(ServizioLettureComunicazioni::sintesi);
    }

    @Override
    public SintesiComunicazione consulta(IdentitaAutenticata attore, UUID comunicazioneId) {
        return sintesi(consultazione.consulta(attore, comunicazioneId));
    }

    private static RichiestaElenco elenco(String ricezione, Paginazione pagina) {
        return new RichiestaElenco(null, null, null, ricezione, null, String.valueOf(pagina.pagina()),
                String.valueOf(pagina.dimensione()));
    }

    private static SintesiComunicazione sintesi(ComunicazioneSalvata comunicazione) {
        return new SintesiComunicazione(comunicazione.id(), comunicazione.titolo(),
                TestoComunicazione.anteprima(comunicazione.contenuto(), comunicazione.formato()),
                comunicazione.genere() == GenereComunicazione.PROMEMORIA, comunicazione.inviataIl(),
                comunicazione.allegati().size(), comunicazione.destinatari(), comunicazione.confermate(),
                comunicazione.confermataIl());
    }
}
