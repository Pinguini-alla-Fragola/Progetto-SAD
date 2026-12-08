package it.unina.picus.comunicazioni.interno.applicazione;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.CategoriaNotifica;
import it.unina.picus.comunicazioni.api.ComunicazioniApi.Notifica;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.FiltroNotifiche;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Pagina;
import it.unina.picus.shared.Paginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Centro notifiche dell'account autenticato (#383): elenco filtrabile, conteggio delle non lette e lettura. Lo stato di
 * lettura sta sul server, quindi vale su ogni dispositivo. Nessuna operazione raggiunge le notifiche di altri account.
 */
@Service
@Transactional(readOnly = true)
public class ServizioNotifiche {

    private static final FiltroNotifiche NON_LETTE = new FiltroNotifiche(null, true);

    private final ArchivioNotifiche archivio;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;

    ServizioNotifiche(ArchivioNotifiche archivio, SegnalazioniApi segnalazioni, Clock clock) {
        this.archivio = archivio;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    /**
     * Legge una pagina delle notifiche dell'account, dalla più recente.
     *
     * @param attore identità verificata
     * @param filtro categoria e stato di lettura cercati
     * @param pagina pagina da leggere
     * @return pagina delle notifiche, eventualmente vuota
     * @throws it.unina.picus.shared.AccessoNegatoException senza un'identità verificata
     */
    public Pagina<Notifica> elenco(IdentitaAutenticata attore, FiltroNotifiche filtro, Paginazione pagina) {
        UUID account = account(attore);
        return Pagina.letta(archivio.elenco(account, filtro, pagina), pagina, () -> archivio.conta(account, filtro));
    }

    /**
     * Conta le notifiche non lette dell'account, per il contatore accanto al pulsante.
     *
     * @param attore identità verificata
     * @return numero di notifiche non lette
     * @throws it.unina.picus.shared.AccessoNegatoException senza un'identità verificata
     */
    public long nonLette(IdentitaAutenticata attore) {
        return archivio.conta(account(attore), NON_LETTE);
    }

    /**
     * Segna come letta una notifica dell'account. Ripetere il comando non cambia l'istante della prima lettura.
     *
     * @param attore identità verificata
     * @param notificaId notifica aperta
     * @return {@code false} se la notifica non esiste o è di un altro account
     * @throws it.unina.picus.shared.AccessoNegatoException senza un'identità verificata
     */
    @Transactional
    public boolean segnaLetta(IdentitaAutenticata attore, UUID notificaId) {
        UUID account = account(attore);
        boolean letta = archivio.segnaLetta(account, notificaId, clock.instant());
        if (letta) {
            segnalaAlleAltreSchede(account);
        }
        return letta;
    }

    /**
     * Segna come lette le notifiche non lette dell'account, di una categoria o di tutte. Con {@code fino} restano non
     * lette quelle arrivate dopo l'ultima lettura dell'elenco, che l'utente non ha ancora visto.
     *
     * @param attore identità verificata
     * @param categoria categoria da segnare, {@code null} per tutte
     * @param fino ultimo istante di registrazione incluso, {@code null} per arrivare a ora
     * @return numero di notifiche segnate
     * @throws it.unina.picus.shared.AccessoNegatoException senza un'identità verificata
     */
    @Transactional
    public int segnaTutteLette(IdentitaAutenticata attore, CategoriaNotifica categoria, Instant fino) {
        UUID account = account(attore);
        Instant ora = clock.instant();
        Instant limite = fino == null || fino.isAfter(ora) ? ora : fino;
        int segnate = archivio.segnaTutteLette(account, new FiltroNotifiche(categoria, true), limite, ora);
        if (segnate > 0) {
            segnalaAlleAltreSchede(account);
        }
        return segnate;
    }

    /** Le altre schede dell'account aggiornano la campanella; quella che ha letto la rilegge senza danni. */
    private void segnalaAlleAltreSchede(UUID account) {
        segnalazioni.segnala(Argomento.NOTIFICHE, null, Destinatari.account(account));
    }

    private static UUID account(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore != null && attore.accountId() != null && attore.ruolo() != null,
                "Identità verificata obbligatoria");
        return attore.accountId();
    }
}
