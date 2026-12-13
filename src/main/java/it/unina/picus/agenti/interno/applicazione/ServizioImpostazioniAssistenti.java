package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Impostazioni del Banco sugli assistenti AI: un interruttore per ruolo, spento finché il Banco non lo accende, e i
 * domini dei client ammessi. Le chiamate degli assistenti le leggono a ogni richiesta da una copia che dura al più due
 * secondi: uno spegnimento vale entro due secondi (QS-19), subito su questo processo.
 */
@Service
public class ServizioImpostazioniAssistenti {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioImpostazioniAssistenti.class);
    private static final Duration VALIDITA_COPIA = Duration.ofSeconds(2);

    private final ArchivioAssistenti archivio;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;
    private volatile Copia copia;

    ServizioImpostazioniAssistenti(ArchivioAssistenti archivio, SegnalazioniApi segnalazioni, Clock clock) {
        this.archivio = archivio;
        this.segnalazioni = segnalazioni;
        this.clock = clock;
    }

    /**
     * Interruttori dei tre ruoli, per il Banco.
     *
     * @param attore identità verificata
     * @return interruttori con la revisione da indicare per cambiarli
     */
    @Transactional(readOnly = true)
    public List<ImpostazioneRuolo> ruoli(IdentitaAutenticata attore) {
        verificaBanco(attore);
        return archivio.ruoli();
    }

    /**
     * Accende o spegne gli assistenti di un ruolo. Spegnere non chiude i collegamenti: restano fermi e ripartono se il
     * Banco riaccende, finché il loro token di rinnovo vale.
     *
     * @param attore identità verificata del Banco
     * @param ruolo ruolo da cambiare
     * @param attivi nuovo stato
     * @param versioneRecord revisione letta
     * @return interruttore aggiornato
     * @throws ImpostazioneAssistentiCambiataException se un altro utente l'ha cambiato dopo la lettura
     */
    @Transactional
    public ImpostazioneRuolo aggiornaRuolo(IdentitaAutenticata attore, RuoloUtente ruolo, boolean attivi,
            long versioneRecord) {
        verificaBanco(attore);
        if (!archivio.aggiornaRuolo(ruolo, attivi, versioneRecord, attore.accountId(), clock.instant())) {
            throw new ImpostazioneAssistentiCambiataException();
        }
        copia = null;
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
        LOG.info("Assistenti AI {} per il ruolo {} dall'account {}", attivi ? "accesi" : "spenti", ruolo,
                attore.accountId());
        return archivio.ruoli().stream().filter(r -> r.ruolo() == ruolo).findFirst().orElseThrow();
    }

    /**
     * Domini dei client ammessi, per il Banco.
     *
     * @param attore identità verificata
     * @return domini in ordine alfabetico
     */
    @Transactional(readOnly = true)
    public List<DominioAmmesso> domini(IdentitaAutenticata attore) {
        verificaBanco(attore);
        return archivio.domini();
    }

    /**
     * Ammette un dominio.
     *
     * @param attore identità verificata del Banco
     * @param scritto dominio come scritto dal Banco
     * @return elenco aggiornato
     * @throws IllegalArgumentException se non è un nome di dominio pubblico
     */
    @Transactional
    public List<DominioAmmesso> aggiungiDominio(IdentitaAutenticata attore, String scritto) {
        verificaBanco(attore);
        String host = DominiAmmessi.normalizza(scritto);
        if (archivio.aggiungiDominio(host, attore.accountId(), clock.instant())) {
            copia = null;
            segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
            LOG.info("Dominio {} ammesso per gli assistenti AI dall'account {}", host, attore.accountId());
        }
        return archivio.domini();
    }

    /**
     * Toglie un dominio: i client di quel dominio non si collegano più e i loro token non passano più.
     *
     * @param attore identità verificata del Banco
     * @param host dominio da togliere
     * @return elenco aggiornato
     */
    @Transactional
    public List<DominioAmmesso> togliDominio(IdentitaAutenticata attore, String host) {
        verificaBanco(attore);
        // Si toglie e si annota il dominio come è salvato, non il testo arrivato nel percorso.
        Optional<String> salvato = archivio.domini().stream().map(DominioAmmesso::host).filter(host::equals)
                .findFirst();
        if (salvato.isPresent() && archivio.togliDominio(salvato.get())) {
            copia = null;
            segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
            LOG.info("Dominio {} tolto dagli assistenti AI dall'account {}", salvato.get(), attore.accountId());
        }
        return archivio.domini();
    }

    /**
     * Se gli account del ruolo possono usare un assistente in questo momento.
     *
     * @param ruolo ruolo dell'account
     * @return stato dell'interruttore, letto al più due secondi fa
     */
    public boolean attivi(RuoloUtente ruolo) {
        return copiaRecente().attivi().getOrDefault(ruolo, false);
    }

    /** {@return i domini ammessi, letti al più due secondi fa} */
    public DominiAmmessi dominiAmmessi() {
        return copiaRecente().domini();
    }

    private Copia copiaRecente() {
        Instant adesso = clock.instant();
        Copia attuale = copia;
        if (attuale == null || !adesso.isBefore(attuale.letta().plus(VALIDITA_COPIA))) {
            Map<RuoloUtente, Boolean> attivi = new EnumMap<>(RuoloUtente.class);
            archivio.ruoli().forEach(r -> attivi.put(r.ruolo(), r.attivi()));
            DominiAmmessi domini = new DominiAmmessi(
                    archivio.domini().stream().map(DominioAmmesso::host).collect(Collectors.toSet()));
            attuale = new Copia(adesso, Map.copyOf(attivi), domini);
            copia = attuale;
        }
        return attuale;
    }

    private static void verificaBanco(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore != null && attore.ruolo() == RuoloUtente.BANCO,
                "Impostazioni degli assistenti riservate al Banco");
    }

    private record Copia(Instant letta, Map<RuoloUtente, Boolean> attivi, DominiAmmessi domini) {}
}
