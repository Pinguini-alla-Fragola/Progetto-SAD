package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni;
import it.unina.picus.comunicazioni.interno.dominio.ArchivioComunicazioni.NonConfermati;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.RegolaDestinatari;
import it.unina.picus.comunicazioni.interno.dominio.RegoleAccessoComunicazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Notifica e avviso email del promemoria si registrano insieme: o arrivano entrambi, o nessuno dei due. Se qualcuno
 * riceve il promemoria, la consegna delle email parte al commit invece di aspettare il controllo periodico.
 *
 * <p>Chi ha già ricevuto un promemoria della stessa comunicazione nelle ultime {@link #INTERVALLO_MINIMO} non ne
 * riceve un altro: un doppio clic o un nuovo tentativo non moltiplicano le email.</p>
 */
@Service
class ServizioSollecitoLettura implements SollecitoLettura {

    static final String MESSAGGIO_TROPPI = "Il promemoria può andare al massimo a " + RegolaDestinatari.MASSIMO_GRUPPO
            + " account";
    static final String MESSAGGIO_ILLEGGIBILE = "Il promemoria contiene un account non riconosciuto";
    static final String MESSAGGIO_RAVVICINATO =
            "Hanno già ricevuto un promemoria nelle ultime 24 ore: potrai mandarne un altro più tardi.";

    /** Tempo minimo tra due promemoria della stessa comunicazione allo stesso destinatario. */
    static final Duration INTERVALLO_MINIMO = Duration.ofHours(24);

    private final ArchivioComunicazioni archivio;
    private final ArchivioAvvisi notifiche;
    private final CodaAvvisiEmail codaEmail;
    private final ApplicationEventPublisher eventi;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;

    ServizioSollecitoLettura(ArchivioComunicazioni archivio, ArchivioAvvisi notifiche, CodaAvvisiEmail codaEmail,
            ApplicationEventPublisher eventi, SegnalazioniApi segnalazioni, Clock clock) {
        this.archivio = archivio;
        this.notifiche = notifiche;
        this.codaEmail = codaEmail;
        this.eventi = eventi;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    @Override
    @Transactional
    public int sollecita(IdentitaAutenticata attore, UUID comunicazioneId, List<String> destinatari) {
        RegoleAccessoComunicazione.verificaBanco(attore);
        Set<UUID> scelti = destinatari == null ? null : leggi(destinatari);
        Instant istante = clock.instant();
        NonConfermati daSollecitare = archivio.bloccaChiNonHaLetto(comunicazioneId, scelti)
                .orElseThrow(RisorsaComunicazioniNonTrovataException::new);
        if (daSollecitare.destinatari().isEmpty()) {
            return 0;
        }
        // Le righe dei destinatari restano bloccate fino al commit: una conferma o un promemoria concorrenti aspettano.
        Set<UUID> giaSollecitati = notifiche.sollecitatiDal(comunicazioneId, daSollecitare.destinatari(),
                istante.minus(INTERVALLO_MINIMO));
        Set<UUID> destinatariOra = new HashSet<>(daSollecitare.destinatari());
        destinatariOra.removeAll(giaSollecitati);
        if (destinatariOra.isEmpty()) {
            throw new PromemoriaRavvicinatoException();
        }
        int sollecitati = notifiche.sollecitaComunicazione(comunicazioneId, destinatariOra,
                daSollecitare.genere().tipoNotifica(), istante);
        codaEmail.rimettiInCodaNonConfermati(comunicazioneId, destinatariOra, istante);
        if (sollecitati > 0) {
            eventi.publishEvent(new AvvisiEmailAccodati(comunicazioneId));
            eventi.publishEvent(NotificheRegistrate.EVENTO);
            // La notifica torna da leggere: chi ha PICUS aperto rilegge la campanella.
            segnalazioni.segnala(Argomento.NOTIFICHE, null, Destinatari.account(destinatariOra));
        }
        return sollecitati;
    }

    /** Gli elementi si contano prima di convertirli: oltre il limite non se ne converte nessuno. */
    private static Set<UUID> leggi(List<String> valori) {
        if (valori.size() > RegolaDestinatari.MASSIMO_GRUPPO) {
            throw new DatiComunicazioneNonValidiException(Map.of(CAMPO_DESTINATARI, MESSAGGIO_TROPPI));
        }
        Set<UUID> account = new HashSet<>();
        for (String valore : valori) {
            account.add(identificativo(valore));
        }
        return Set.copyOf(account);
    }

    private static UUID identificativo(String valore) {
        try {
            if (valore != null) {
                return UUID.fromString(valore.strip());
            }
        } catch (IllegalArgumentException e) {
            // Stesso messaggio di un valore mancante: l'errore non ripete ciò che è arrivato.
        }
        throw new DatiComunicazioneNonValidiException(Map.of(CAMPO_DESTINATARI, MESSAGGIO_ILLEGGIBILE));
    }
}
