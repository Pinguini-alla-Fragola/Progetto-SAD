package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.EsitoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.EsitoSpedizione;
import it.unina.picus.comunicazioni.interno.dominio.StatoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.TentativiAvvisoEmail;
import it.unina.picus.shared.LavoroSvegliabile;
import it.unina.picus.utenze.api.RecapitiAccountApi;
import it.unina.picus.utenze.api.RecapitiAccountApi.Recapito;
import it.unina.picus.utenze.api.RuoloUtente;

import jakarta.annotation.PreDestroy;

/**
 * Spedisce gli avvisi email accodati con le comunicazioni del Banco (#261), dopo il commit e fuori dalla richiesta.
 *
 * <p>A ogni ciclo riserva un avviso alla volta, cerca l'indirizzo dell'account, spedisce e registra l'esito, senza
 * tenere aperta una transazione durante la spedizione. Un account non più attivo non riceve l'avviso. Al primo
 * errore del server di posta il ciclo si ferma: gli altri avvisi restano in coda per il ciclo successivo, così un
 * server guasto non tiene occupato il lavoro. La spedizione è "almeno una volta": se il processo si
 * ferma tra la spedizione e la registrazione dell'esito, l'avviso si riprova alla fine della riserva.</p>
 *
 * <p>Il ciclo parte dopo il commit di chi accoda ({@link AvvisiEmailAccodati}), su un thread suo. Il controllo
 * periodico, {@code picus.comunicazioni.avvisi-email.intervallo}, serve ai nuovi tentativi e a quanto accodato prima
 * di un riavvio.</p>
 */
@Component
@Profile("!skeleton")
class ConsegnaAvvisiEmail {

    private static final Logger LOG = LoggerFactory.getLogger(ConsegnaAvvisiEmail.class);

    /** Avvisi trattati al massimo in un ciclo: limita la durata di un ciclo prima del successivo. */
    static final int AVVISI_PER_CICLO = 50;

    private final CodaAvvisiEmail coda;
    private final RecapitiAccountApi recapiti;
    private final PostaAvvisi posta;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;
    private final LavoroSvegliabile cicli = new LavoroSvegliabile("avvisi-email", this::consegnaDovuti);

    ConsegnaAvvisiEmail(CodaAvvisiEmail coda, RecapitiAccountApi recapiti, PostaAvvisi posta,
            SegnalazioniApi segnalazioni, Clock clock) {
        this.coda = coda;
        this.recapiti = recapiti;
        this.posta = posta;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    /**
     * Fa partire un ciclo dopo il commit della transazione che ha accodato degli avvisi.
     *
     * @param accodati avvisi appena confermati
     */
    @TransactionalEventListener(fallbackExecution = true)
    void dopoLAccodamento(AvvisiEmailAccodati accodati) {
        cicli.sveglia();
    }

    @Scheduled(fixedDelayString = "${picus.comunicazioni.avvisi-email.intervallo:PT60S}",
            initialDelayString = "${picus.comunicazioni.avvisi-email.intervallo:PT60S}")
    void controlloPeriodico() {
        cicli.sveglia();
    }

    @PreDestroy
    void chiudi() {
        cicli.chiudi();
    }

    /**
     * Spedisce gli avvisi dovuti, fino a {@value #AVVISI_PER_CICLO} per ciclo.
     *
     * @return vero se si è fermato al limite e la coda può avere altri avvisi dovuti
     */
    boolean consegnaDovuti() {
        chiudiEsauriti();
        for (int trattati = 0; trattati < AVVISI_PER_CICLO; trattati++) {
            Instant ora = clock.instant();
            Optional<AvvisoPrenotato> avviso = coda.prenota(ora, ora.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE),
                    TentativiAvvisoEmail.MASSIMO_TENTATIVI);
            if (avviso.isEmpty() || !consegna(avviso.get())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tratta un avviso riservato.
     *
     * @return falso se il server di posta ha rifiutato o non ha risposto
     */
    boolean consegna(AvvisoPrenotato avviso) {
        Optional<Recapito> recapito = recapiti.recapitoAttivo(avviso.destinatarioId());
        if (recapito.isEmpty()) {
            registra(avviso, EsitoAvvisoEmail.definitivo(StatoAvvisoEmail.DESTINATARIO_NON_ATTIVO));
            return true;
        }
        EsitoSpedizione spedizione = posta.spedisci(recapito.get(), avviso);
        registra(avviso, TentativiAvvisoEmail.dopo(spedizione, avviso.tentativo(), clock.instant()));
        return spedizione != EsitoSpedizione.NON_RIUSCITA;
    }

    private void registra(AvvisoPrenotato avviso, EsitoAvvisoEmail esito) {
        if (!coda.registraEsito(avviso, esito, clock.instant())) {
            LOG.warn("Esito dell'avviso email non registrato perché la riserva è scaduta "
                    + "(comunicazioneId={}, destinatarioId={})", avviso.comunicazioneId(), avviso.destinatarioId());
            return;
        }
        if (esito.stato() == StatoAvvisoEmail.NON_RIUSCITO) {
            LOG.warn("Avviso email non riuscito dopo {} tentativi (comunicazioneId={}, destinatarioId={})",
                    avviso.tentativo(), avviso.comunicazioneId(), avviso.destinatarioId());
        }
        segnalaEsitiAlBanco(avviso.comunicazioneId());
    }

    private void chiudiEsauriti() {
        int chiusi = coda.chiudiEsauriti(clock.instant(), TentativiAvvisoEmail.MASSIMO_TENTATIVI);
        if (chiusi > 0) {
            LOG.warn("Avvisi email chiusi come non riusciti dopo un ultimo tentativo senza esito: {}", chiusi);
            segnalaEsitiAlBanco(null);
        }
    }

    /** Il Banco rilegge gli esiti degli avvisi della comunicazione, o di tutte se non è nota. Esito già salvato. */
    private void segnalaEsitiAlBanco(UUID comunicazioneId) {
        segnalazioni.segnalaSalvato(Argomento.COMUNICAZIONI, comunicazioneId, Destinatari.ruolo(RuoloUtente.BANCO));
    }
}
