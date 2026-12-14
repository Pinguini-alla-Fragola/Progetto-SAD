package it.unina.picus.comunicazioni.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.comunicazioni.interno.applicazione.ServizioApertureEmail.Passaggio;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail;
import it.unina.picus.comunicazioni.interno.dominio.CodaAvvisiEmail.AvvisoPrenotato;
import it.unina.picus.comunicazioni.interno.dominio.EsitoAvvisoEmail;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.EsitoSpedizione;
import it.unina.picus.comunicazioni.interno.dominio.PostaAvvisi.Spedizione;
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
 * <p>A ogni ciclo riserva un lotto di avvisi, cerca gli indirizzi degli account, spedisce il lotto su una sola
 * connessione (uno alla volta gli avvisi con l'immagine delle aperture) e registra l'esito di ciascun avviso, senza
 * tenere aperta una transazione durante la spedizione. Un account non più attivo non riceve l'avviso. Se il server di
 * posta rifiuta qualche avviso il ciclo si ferma: gli altri restano in coda per il ciclo successivo, così un server
 * guasto non tiene occupato il lavoro. La spedizione è "almeno una volta": se il processo si ferma tra la spedizione e
 * la registrazione dell'esito, l'avviso si riprova alla fine della riserva.</p>
 *
 * <p>Il ciclo parte dopo il commit di chi accoda ({@link AvvisiEmailAccodati}), su un thread suo. Il controllo
 * periodico, {@code picus.comunicazioni.avvisi-email.intervallo}, serve ai nuovi tentativi e a quanto accodato prima
 * di un riavvio.</p>
 */
@Component
class ConsegnaAvvisiEmail {

    private static final Logger LOG = LoggerFactory.getLogger(ConsegnaAvvisiEmail.class);

    /** Avvisi trattati al massimo in un ciclo: limita la durata di un ciclo prima del successivo. */
    static final int AVVISI_PER_CICLO = 50;

    /** Avvisi spediti su una sola connessione al server di posta. */
    static final int AVVISI_PER_LOTTO = 20;

    private final CodaAvvisiEmail coda;
    private final RecapitiAccountApi recapiti;
    private final PostaAvvisi posta;
    private final ServizioApertureEmail aperture;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;
    private final LavoroSvegliabile cicli = new LavoroSvegliabile("avvisi-email", this::consegnaDovuti);

    ConsegnaAvvisiEmail(CodaAvvisiEmail coda, RecapitiAccountApi recapiti, PostaAvvisi posta,
            ServizioApertureEmail aperture, SegnalazioniApi segnalazioni, Clock clock) {
        this.coda = coda;
        this.recapiti = recapiti;
        this.posta = posta;
        this.aperture = aperture;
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
     * Spedisce gli avvisi dovuti, a lotti di {@value #AVVISI_PER_LOTTO}, fino a {@value #AVVISI_PER_CICLO} per ciclo.
     *
     * @return vero se si è fermato al limite e la coda può avere altri avvisi dovuti
     */
    boolean consegnaDovuti() {
        chiudiEsauriti();
        for (int trattati = 0; trattati < AVVISI_PER_CICLO; trattati += AVVISI_PER_LOTTO) {
            int quanti = Math.min(AVVISI_PER_LOTTO, AVVISI_PER_CICLO - trattati);
            Instant ora = clock.instant();
            List<AvvisoPrenotato> lotto = coda.prenota(ora, ora.plus(TentativiAvvisoEmail.DURATA_PRENOTAZIONE),
                    TentativiAvvisoEmail.MASSIMO_TENTATIVI, quanti);
            if (!consegna(lotto) || lotto.size() < quanti) {
                return false;
            }
        }
        return true;
    }

    /**
     * Tratta un lotto di avvisi riservati: chi non ha più un account attivo non riceve l'avviso. Prima della
     * spedizione ogni avviso riceve, se si può misurare, il codice dell'immagine (#262). Gli avvisi senza immagine
     * partono insieme su una sola connessione; quelli con l'immagine partono dopo, uno alla volta, ciascuno subito dopo
     * una preparazione che in una sola transazione ricontrolla interruttore, esclusione e codice e rilegge il recapito
     * dell'account: un'esclusione o uno spegnimento arrivati durante il lotto tolgono l'immagine ai messaggi non ancora
     * passati al server di posta, un indirizzo cambiato vale già per questi messaggi e un account non più attivo non
     * li riceve. Un avviso spedito con l'immagine conta come invio misurato prima che se ne registri l'esito, così un
     * nuovo tentativo dopo un arresto non lo conta due volte.
     *
     * @return falso se il server di posta ha rifiutato qualche avviso o non ha risposto
     */
    boolean consegna(List<AvvisoPrenotato> lotto) {
        List<Spedizione> semplici = new ArrayList<>();
        List<Spedizione> misurate = new ArrayList<>();
        for (AvvisoPrenotato avviso : lotto) {
            Optional<Recapito> recapito = recapiti.recapitoAttivo(avviso.destinatarioId());
            if (recapito.isEmpty()) {
                registra(avviso, EsitoAvvisoEmail.definitivo(StatoAvvisoEmail.DESTINATARIO_NON_ATTIVO));
                continue;
            }
            Spedizione spedizione = new Spedizione(recapito.get(), avviso, codiceApertura(avviso));
            (spedizione.codiceApertura().isPresent() ? misurate : semplici).add(spedizione);
        }
        boolean riuscito = semplici.isEmpty() || registraEsiti(semplici, posta.spedisci(semplici));
        for (Spedizione misurata : misurate) {
            riuscito &= spedisciMisurata(misurata);
        }
        return riuscito;
    }

    /**
     * Spedisce da solo un avviso con il codice dell'immagine. Il codice resta solo se la preparazione del passaggio al
     * server di posta lo conferma insieme al recapito riletto, perché il lotto può essere partito prima di
     * un'esclusione, di uno spegnimento o di un cambio dell'account; altrimenti l'avviso parte senza immagine e senza
     * un account attivo non parte. Se la spedizione riesce, l'istante preso dalla preparazione fissa mese e finestra
     * della campagna; un tentativo rifiutato non li sposta.
     *
     * @return falso se il server di posta ha rifiutato l'avviso o non ha risposto
     */
    private boolean spedisciMisurata(Spedizione misurata) {
        AvvisoPrenotato avviso = misurata.avviso();
        String codice = misurata.codiceApertura().orElseThrow();
        Passaggio passaggio = preparaPassaggio(avviso, codice);
        if (passaggio.recapito().isEmpty()) {
            registra(avviso, EsitoAvvisoEmail.definitivo(StatoAvvisoEmail.DESTINATARIO_NON_ATTIVO));
            return true;
        }
        Recapito recapito = passaggio.recapito().get();
        Spedizione daSpedire = passaggio.istante().isPresent()
                ? new Spedizione(recapito, avviso, misurata.codiceApertura())
                : new Spedizione(recapito, avviso);
        List<EsitoSpedizione> esiti = posta.spedisci(List.of(daSpedire));
        if (esiti.getFirst() == EsitoSpedizione.INVIATA && passaggio.istante().isPresent()) {
            contaInvioMisurato(avviso, passaggio.istante().get());
        }
        return registraEsiti(List.of(daSpedire), esiti);
    }

    /** @return falso se il server di posta ha rifiutato qualche avviso o non ha risposto */
    private boolean registraEsiti(List<Spedizione> spedizioni, List<EsitoSpedizione> esiti) {
        Instant ora = clock.instant();
        boolean riuscito = true;
        for (int i = 0; i < spedizioni.size(); i++) {
            AvvisoPrenotato avviso = spedizioni.get(i).avviso();
            registra(avviso, TentativiAvvisoEmail.dopo(esiti.get(i), avviso.tentativo(), ora));
            riuscito &= esiti.get(i) != EsitoSpedizione.NON_RIUSCITA;
        }
        return riuscito;
    }

    /** Un errore nella verifica non ferma l'avviso: parte senza immagine. */
    private Optional<String> codiceApertura(AvvisoPrenotato avviso) {
        try {
            return aperture.prepara(avviso);
        } catch (RuntimeException e) {
            LOG.warn("Avviso email spedito senza misurazione dell'apertura per un errore nella verifica "
                    + "(comunicazioneId={}, causa={})", avviso.comunicazioneId(), e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Un errore nella preparazione toglie l'immagine, come un'esclusione: il recapito si rilegge da solo. */
    private Passaggio preparaPassaggio(AvvisoPrenotato avviso, String codice) {
        try {
            return aperture.preparaPassaggio(avviso, codice);
        } catch (RuntimeException e) {
            LOG.warn("Avviso email spedito senza misurazione dell'apertura per un errore nel controllo prima "
                    + "dell'invio (comunicazioneId={}, causa={})", avviso.comunicazioneId(),
                    e.getClass().getSimpleName());
            return new Passaggio(recapiti.recapitoAttivo(avviso.destinatarioId()), Optional.empty());
        }
    }

    /** Un errore nel conteggio non cambia l'esito dell'avviso, già spedito. */
    private void contaInvioMisurato(AvvisoPrenotato avviso, Instant istante) {
        try {
            aperture.riuscito(avviso, istante);
        } catch (RuntimeException e) {
            LOG.warn("Invio misurato non contato (comunicazioneId={}, causa={})", avviso.comunicazioneId(),
                    e.getClass().getSimpleName());
        }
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
