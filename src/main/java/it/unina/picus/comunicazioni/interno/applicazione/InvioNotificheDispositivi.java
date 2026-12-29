package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.comunicazioni.interno.dominio.AvvisoDispositivo;
import it.unina.picus.comunicazioni.interno.dominio.CodaNotificheDispositivi;
import it.unina.picus.comunicazioni.interno.dominio.NotificaDaInviare;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche;
import it.unina.picus.comunicazioni.interno.dominio.PostinoNotifiche.EsitoInvio;
import it.unina.picus.shared.LavoroSvegliabile;
import it.unina.picus.utenze.api.DispositiviNotificheApi;
import it.unina.picus.utenze.api.DispositiviNotificheApi.Destinatario;
import jakarta.annotation.PreDestroy;

/**
 * Invia le notifiche nuove del centro notifiche ai dispositivi dei destinatari, dopo il commit e fuori dalla
 * richiesta: l'app Android le mostra anche quando è chiusa.
 *
 * <p>A ogni giro prende dalla coda le notifiche da inviare e, per ciascuna ancora da leggere e recente, manda
 * l'avviso a ogni dispositivo del destinatario. Gli avvisi che non sono notifiche, quelle già lette e quelle più
 * vecchie della validità (per esempio dopo un fermo) escono dalla coda senza partire. L'invio è "al più una volta":
 * un errore di Firebase non si riprova, perché la notifica resta comunque nella campanella. Un token che Firebase non
 * riconosce più si dimentica.</p>
 *
 * <p>I nomi dei comuni delle pratiche si leggono dal catalogo una volta per giro. Le notifiche sono già uscite dalla
 * coda: se il catalogo non risponde, gli avvisi partono lo stesso, senza il comune.</p>
 */
@Component
class InvioNotificheDispositivi {

    private static final Logger LOG = LoggerFactory.getLogger(InvioNotificheDispositivi.class);

    /** Notifiche prese dalla coda in un giro. */
    static final int NOTIFICHE_PER_GIRO = 50;

    private final CodaNotificheDispositivi coda;
    private final DispositiviNotificheApi dispositivi;
    private final PostinoNotifiche postino;
    private final ConsultazioneCatalogoApi catalogo;
    private final Clock clock;
    private final Duration validita;
    private final LavoroSvegliabile giri = new LavoroSvegliabile("notifiche-dispositivi", this::inviaNuove);

    InvioNotificheDispositivi(CodaNotificheDispositivi coda, DispositiviNotificheApi dispositivi,
            PostinoNotifiche postino, ConsultazioneCatalogoApi catalogo, Clock clock,
            @Value("${picus.comunicazioni.notifiche-dispositivi.validita:PT1H}") Duration validita) {
        this.coda = coda;
        this.dispositivi = dispositivi;
        this.postino = postino;
        this.catalogo = catalogo;
        this.clock = clock;
        this.validita = validita;
    }

    /**
     * Fa partire un giro dopo il commit della transazione che ha registrato notifiche.
     *
     * @param registrate notifiche appena confermate
     */
    @TransactionalEventListener(fallbackExecution = true)
    void dopoLaRegistrazione(NotificheRegistrate registrate) {
        giri.sveglia();
    }

    @Scheduled(fixedDelayString = "${picus.comunicazioni.notifiche-dispositivi.intervallo:PT60S}",
            initialDelayString = "${picus.comunicazioni.notifiche-dispositivi.intervallo:PT60S}")
    void controlloPeriodico() {
        giri.sveglia();
    }

    @PreDestroy
    void chiudi() {
        giri.chiudi();
    }

    /**
     * Un giro sulla coda.
     *
     * @return vero se la coda può avere altre notifiche da inviare
     */
    boolean inviaNuove() {
        List<NotificaDaInviare> prese = coda.prendi(NOTIFICHE_PER_GIRO);
        Instant limite = clock.instant().minus(validita);
        List<NotificaDaInviare> daInviare = prese.stream()
                .filter(notifica -> notifica.tipo().categoria().isPresent() && !notifica.letta()
                        && notifica.registrataIl().isAfter(limite))
                .toList();
        Map<String, String> comuni = nomiDeiComuni(daInviare);
        for (NotificaDaInviare notifica : daInviare) {
            String codice = notifica.dettagli().comuneCodice();
            try {
                invia(notifica, codice == null ? null : comuni.get(codice));
            } catch (RuntimeException e) {
                // Le altre notifiche del giro sono già uscite dalla coda: un errore su questa non deve perderle.
                LOG.warn("Avviso sui dispositivi non inviato (destinatarioId={}, causa={})",
                        notifica.destinatarioId(), e.getClass().getSimpleName());
            }
        }
        return prese.size() == NOTIFICHE_PER_GIRO;
    }

    /**
     * {@return nomi dei comuni delle pratiche per codice; un codice che il catalogo non conosce resta fuori, e senza
     * catalogo restano fuori tutti}
     */
    private Map<String, String> nomiDeiComuni(List<NotificaDaInviare> notifiche) {
        List<String> codici = notifiche.stream().map(notifica -> notifica.dettagli().comuneCodice())
                .filter(Objects::nonNull).distinct().toList();
        if (codici.isEmpty()) {
            return Map.of();
        }
        try {
            return catalogo.cercaComuni(codici).entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, voce -> voce.getValue().nome()));
        } catch (RuntimeException e) {
            LOG.warn("Catalogo dei comuni non disponibile: avvisi sui dispositivi senza il comune (causa={})",
                    e.getClass().getSimpleName());
            return Map.of();
        }
    }

    private void invia(NotificaDaInviare notifica, String comune) {
        Optional<Destinatario> destinatario = dispositivi.destinatario(notifica.destinatarioId());
        if (destinatario.isEmpty()) {
            return;
        }
        AvvisoDispositivo avviso = AvvisoDispositivo.di(notifica, destinatario.get().ruolo(), validita, comune);
        for (String token : destinatario.get().token()) {
            EsitoInvio esito = postino.invia(token, avviso);
            if (esito == EsitoInvio.TOKEN_NON_VALIDO) {
                dispositivi.dimenticaToken(token);
                LOG.info("Token di un dispositivo non più valido, dimenticato (destinatarioId={})",
                        notifica.destinatarioId());
            }
        }
    }
}
