package it.unina.picus.rendicontazioneremota.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.api.NotificheMonitoraggioApi;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.CambioTrimestre;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.FigureCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.Ignorato;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.RegoleCambiate;
import it.unina.picus.rendicontazioneremota.interno.applicazione.EventoRendicontazione.SchedaCambiata;
import it.unina.picus.rendicontazioneremota.interno.dominio.MessaggiRicevuti;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Elabora un evento del servizio in una sola transazione con il segno di messaggio ricevuto: una riconsegna dello
 * stesso messaggio non produce nulla, un errore lo lascia da elaborare e il broker lo ripresenta. Le schede e le
 * regole diventano gli stessi segnali che il modulo monitoraggio locale manda dopo un comando
 * ({@code SegnaliMonitoraggio}); i passaggi del trimestre diventano notifiche del Banco, solo se più recenti
 * dell'ultimo registrato.
 */
@Component
public class EventiRendicontazione {

    private static final Logger LOG = LoggerFactory.getLogger(EventiRendicontazione.class);
    private static final Destinatari BANCO = Destinatari.ruolo(RuoloUtente.BANCO);
    /** Il broker non riconsegna un messaggio dopo così tanto: il segno di ricevuto non serve più. */
    private static final Duration CONSERVAZIONE = Duration.ofDays(30);

    private final MessaggiRicevuti ricevuti;
    private final SegnalazioniApi segnalazioni;
    private final NotificheMonitoraggioApi notifiche;
    private final Clock clock;

    EventiRendicontazione(MessaggiRicevuti ricevuti, SegnalazioniApi segnalazioni,
            NotificheMonitoraggioApi notifiche, Clock clock) {
        this.ricevuti = ricevuti;
        this.segnalazioni = segnalazioni;
        this.notifiche = notifiche;
        this.clock = clock;
    }

    /**
     * @param idMessaggio identificativo della busta
     * @param evento evento letto dalla busta
     * @return {@code true} se il messaggio era nuovo ed è stato elaborato
     */
    @Transactional
    public boolean elabora(UUID idMessaggio, EventoRendicontazione evento) {
        if (!ricevuti.primaVolta(idMessaggio, clock.instant())) {
            LOG.debug("Messaggio {} della rendicontazione già elaborato", idMessaggio);
            return false;
        }
        switch (evento) {
            case SchedaCambiata scheda -> segnalazioni.segnala(Argomento.MONITORAGGIO, scheda.schedaId(),
                    BANCO.e(Destinatari.account(scheda.autoreId())));
            case RegoleCambiate regole -> {
                segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, BANCO);
                segnalazioni.segnala(Argomento.MONITORAGGIO, null, Destinatari.ruolo(regole.compilatori()));
            }
            case FigureCambiate figure -> {
                segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, BANCO);
                segnalazioni.segnala(Argomento.MONITORAGGIO, null,
                        BANCO.e(Destinatari.ruolo(RuoloUtente.OPERATORE)));
            }
            case CambioTrimestre cambio -> {
                if (!notifiche.notificaPassaggioTrimestre(cambio.passaggio(), cambio.anno(), cambio.trimestre(),
                        cambio.progressivo())) {
                    LOG.info("Passaggio {} del trimestre {}/{} superato: nessuna notifica", cambio.progressivo(),
                            cambio.trimestre(), cambio.anno());
                }
            }
            case Ignorato ignorato -> LOG.info("Evento {} della rendicontazione ignorato", ignorato.tipo());
        }
        return true;
    }

    /** Una volta al giorno dimentica i messaggi ricevuti da più di 30 giorni. */
    @Scheduled(initialDelayString = "PT10M", fixedDelayString = "P1D")
    @Transactional
    public void dimenticaVecchi() {
        int cancellati = ricevuti.dimenticaPrimaDi(clock.instant().minus(CONSERVAZIONE));
        if (cancellati > 0) {
            LOG.info("Dimenticati {} messaggi della rendicontazione ricevuti da più di 30 giorni", cancellati);
        }
    }
}
