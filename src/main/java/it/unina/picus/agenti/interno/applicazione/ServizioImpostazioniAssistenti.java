package it.unina.picus.agenti.interno.applicazione;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.net.URI;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import it.unina.picus.aggiornamenti.api.Argomento;
import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.aggiornamenti.api.SegnalazioniApi;
import it.unina.picus.agenti.interno.dominio.DominiAmmessi;
import it.unina.picus.agenti.interno.dominio.DominioAmmesso;
import it.unina.picus.agenti.interno.dominio.ImpostazioneConferma;
import it.unina.picus.agenti.interno.dominio.ImpostazioneRuolo;
import it.unina.picus.agenti.interno.dominio.ModalitaConferma;
import it.unina.picus.agenti.interno.dominio.TentativoCollegamento;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Impostazioni del Banco sugli assistenti AI: un interruttore per ruolo, spento finché il Banco non lo accende, gli
 * assistenti ammessi (un dominio con nome e levetta), i tentativi di collegamento da assistenti non ancora ammessi e dove
 * si confermano le azioni. Le chiamate degli assistenti le leggono a ogni richiesta da una copia che dura al più due
 * secondi: uno spegnimento vale entro due secondi (QS-8E), subito su questo processo.
 */
@Service
public class ServizioImpostazioniAssistenti {

    private static final Logger LOG = LoggerFactory.getLogger(ServizioImpostazioniAssistenti.class);
    private static final Duration VALIDITA_COPIA = Duration.ofSeconds(2);
    /** Tentativi in sospeso mostrati al Banco. */
    private static final int TENTATIVI_MOSTRATI = 50;
    /** Tentativi in sospeso di un account: gli altri aspettano che il Banco decida i primi. */
    public static final int TENTATIVI_PER_ACCOUNT = 5;
    private static final int NOME_MASSIMO = 120;

    private final ArchivioAssistenti archivio;
    private final SegnalazioniApi segnalazioni;
    private final Clock clock;
    private volatile Copia copia;
    /** Modifiche salvate da questo processo: una copia letta prima dell'ultima non vale più. */
    private final AtomicLong modifiche = new AtomicLong();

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
        cambiate();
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
        ammetti(attore, host, null);
        return archivio.domini();
    }

    /**
     * Accende o spegne un assistente ammesso. Spento, i suoi collegamenti restano ma non ricevono più risposte, entro
     * due secondi; riacceso, ripartono.
     *
     * @param attore identità verificata del Banco
     * @param host dominio dell'assistente
     * @param attivo nuovo stato
     * @return l'assistente aggiornato
     * @throws NoSuchElementException se il dominio non è tra gli ammessi
     */
    @Transactional
    public DominioAmmesso impostaAmmesso(IdentitaAutenticata attore, String host, boolean attivo) {
        verificaBanco(attore);
        DominioAmmesso salvato = salvato(host).orElseThrow(NoSuchElementException::new);
        if (salvato.attivo() != attivo && archivio.impostaAttivo(salvato.host(), attivo)) {
            cambiate();
            LOG.info("Assistente del dominio {} {} dall'account {}", salvato.host(), attivo ? "acceso" : "spento",
                    attore.accountId());
        }
        return salvato(salvato.host()).orElseThrow();
    }

    /**
     * Tentativi di collegamento da assistenti non ancora ammessi, dal più recente.
     *
     * @param attore identità verificata del Banco
     * @return tentativi in sospeso
     */
    @Transactional(readOnly = true)
    public List<TentativoCollegamento> tentativi(IdentitaAutenticata attore) {
        verificaBanco(attore);
        return archivio.tentativi(TENTATIVI_MOSTRATI);
    }

    /**
     * Ammette l'assistente di un tentativo, con il nome letto dal suo documento: chi ha provato può riprovare subito.
     * Chiude anche gli altri tentativi dallo stesso dominio.
     *
     * @param attore identità verificata del Banco
     * @param id tentativo
     * @throws NoSuchElementException se il tentativo non c'è o è già deciso
     */
    @Transactional
    public void ammettiTentativo(IdentitaAutenticata attore, UUID id) {
        verificaBanco(attore);
        TentativoCollegamento tentativo = archivio.tentativo(id).orElseThrow(NoSuchElementException::new);
        ammetti(attore, tentativo.host(), tentativo.clientNome());
    }

    /**
     * Ignora i tentativi dal dominio di un tentativo: l'assistente resta fuori e sparisce da «Da decidere» finché
     * qualcuno non prova di nuovo.
     *
     * @param attore identità verificata del Banco
     * @param id tentativo
     * @throws NoSuchElementException se il tentativo non c'è o è già deciso
     */
    @Transactional
    public void ignoraTentativo(IdentitaAutenticata attore, UUID id) {
        verificaBanco(attore);
        TentativoCollegamento tentativo = archivio.tentativo(id).orElseThrow(NoSuchElementException::new);
        archivio.decidiTentativi(tentativo.host(), clock.instant());
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
        LOG.info("Tentativi dal dominio {} ignorati dall'account {}", tentativo.host(), attore.accountId());
    }

    /**
     * Registra il tentativo di collegare un assistente il cui dominio non è ammesso, per il Banco. Un nuovo tentativo
     * dallo stesso account e dominio aggiorna quello in sospeso. Il limite dell'account si ricontrolla qui, una
     * registrazione alla volta: due richieste insieme possono aver superato entrambe {@link #troppiTentativi}.
     *
     * @param attore account che ha provato a collegarlo
     * @param host dominio normalizzato del documento del client
     * @param nome nome dichiarato dal documento; {@code null} se non letto
     * @return registrato, oppure limite raggiunto se il dominio è nuovo e l'account ne ha già troppi in sospeso
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EsitoTentativo registraTentativo(IdentitaAutenticata attore, String host, String nome) {
        String pulito = nome == null || nome.isBlank() ? null : nome.strip();
        if (pulito != null && pulito.length() > NOME_MASSIMO) {
            pulito = pulito.substring(0, NOME_MASSIMO);
        }
        // Prima il blocco, poi il conteggio: così la lettura vede anche i tentativi appena confermati dagli altri.
        archivio.bloccaTentativi(attore.accountId());
        if (limiteRaggiunto(attore, host)) {
            return EsitoTentativo.LIMITE_RAGGIUNTO;
        }
        if (archivio.registraTentativo(host, pulito, attore.accountId(), attore.ruolo(), clock.instant())) {
            segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
            LOG.info("Tentativo di collegare un assistente dal dominio non ammesso {} dall'account {}", host,
                    attore.accountId());
        }
        return EsitoTentativo.REGISTRATO;
    }

    /**
     * Se c'è già un tentativo in sospeso dal dominio: allora non serve leggere di nuovo il suo documento.
     *
     * @param host dominio normalizzato
     * @return vero se il Banco ha già un tentativo da decidere
     */
    @Transactional(readOnly = true)
    public boolean tentativoInSospeso(String host) {
        return archivio.tentativoInSospeso(host);
    }

    /**
     * Se l'account ha già troppi tentativi in sospeso per aggiungerne uno da un altro dominio: allora non si legge il
     * documento e non si avvisa il Banco, così un account non riempie «Da decidere» né fa partire letture a volontà.
     * È un controllo preliminare: decide quello di {@link #registraTentativo}.
     *
     * @param attore account che prova a collegare l'assistente
     * @param host dominio normalizzato
     * @return vero se il tentativo non va registrato
     */
    @Transactional(readOnly = true)
    public boolean troppiTentativi(IdentitaAutenticata attore, String host) {
        return limiteRaggiunto(attore, host);
    }

    /** Un dominio già in sospeso si aggiorna sempre: il limite ferma solo quelli nuovi. */
    private boolean limiteRaggiunto(IdentitaAutenticata attore, String host) {
        List<String> inSospeso = archivio.dominiInSospeso(attore.accountId());
        return inSospeso.size() >= TENTATIVI_PER_ACCOUNT && !inSospeso.contains(host);
    }

    /**
     * Dove si confermano le azioni, per il Banco.
     *
     * @param attore identità verificata
     * @return scelta con la revisione da indicare per cambiarla
     */
    @Transactional(readOnly = true)
    public ImpostazioneConferma conferma(IdentitaAutenticata attore) {
        verificaBanco(attore);
        return archivio.conferma();
    }

    /**
     * Cambia dove si confermano le azioni. Vale per le azioni preparate da quel momento.
     *
     * @param attore identità verificata del Banco
     * @param modalita nuova scelta
     * @param versioneRecord revisione letta
     * @return scelta aggiornata
     * @throws ImpostazioneAssistentiCambiataException se un altro utente l'ha cambiata dopo la lettura
     */
    @Transactional
    public ImpostazioneConferma aggiornaConferma(IdentitaAutenticata attore, ModalitaConferma modalita,
            long versioneRecord) {
        verificaBanco(attore);
        if (!archivio.aggiornaConferma(modalita, versioneRecord, attore.accountId(), clock.instant())) {
            throw new ImpostazioneAssistentiCambiataException();
        }
        cambiate();
        LOG.info("Conferma delle azioni degli assistenti impostata su {} dall'account {}", modalita,
                attore.accountId());
        return archivio.conferma();
    }

    /** {@return dove si confermano le azioni, letto al più due secondi fa} */
    public ModalitaConferma modalitaConferma() {
        return copiaRecente().conferma();
    }

    /**
     * Stato del dominio di un client per il collegamento.
     *
     * @param clientId indirizzo del documento del client
     * @return ammesso e acceso, ammesso ma spento dal Banco, oppure non ammesso (anche per un indirizzo non valido)
     */
    public StatoClient statoClient(URI clientId) {
        Copia attuale = copiaRecente();
        if (attuale.domini().contains(clientId)) {
            return StatoClient.AMMESSO;
        }
        if (DominiAmmessi.indirizzoDocumento(clientId)
                && attuale.spenti().contains(clientId.getHost().toLowerCase(Locale.ROOT))) {
            return StatoClient.SPENTO;
        }
        return StatoClient.NON_AMMESSO;
    }

    /** Ammette un dominio, o lo riaccende se c'era già, e chiude i suoi tentativi in sospeso. */
    private void ammetti(IdentitaAutenticata attore, String host, String nome) {
        Instant adesso = clock.instant();
        boolean nuovo = archivio.aggiungiDominio(host, nome, attore.accountId(), adesso);
        archivio.decidiTentativi(host, adesso);
        cambiate();
        LOG.info("Dominio {} {} per gli assistenti AI dall'account {}", host, nuovo ? "ammesso" : "riacceso",
                attore.accountId());
    }

    private Optional<DominioAmmesso> salvato(String host) {
        return archivio.domini().stream().filter(dominio -> dominio.host().equals(host)).findFirst();
    }

    private void cambiate() {
        invalidaDopoCommit();
        segnalazioni.segnala(Argomento.IMPOSTAZIONI, null, Destinatari.ruolo(RuoloUtente.BANCO));
    }

    /** La copia si scarta quando la modifica è visibile alle altre transazioni: prima si rileggerebbe quella vecchia. */
    private void invalidaDopoCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            modifiche.incrementAndGet();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                modifiche.incrementAndGet();
            }
        });
    }

    /** Stato di un client rispetto agli assistenti ammessi. */
    public enum StatoClient {
        /** Dominio ammesso e acceso. */
        AMMESSO,
        /** Dominio ammesso ma spento dal Banco. */
        SPENTO,
        /** Dominio non ammesso. */
        NON_AMMESSO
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
            cambiate();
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

    /** {@return i domini ammessi e accesi, letti al più due secondi fa} */
    public DominiAmmessi dominiAmmessi() {
        return copiaRecente().domini();
    }

    private Copia copiaRecente() {
        Instant adesso = clock.instant();
        long modifica = modifiche.get();
        Copia attuale = copia;
        if (attuale == null || attuale.modifica() != modifica
                || !adesso.isBefore(attuale.letta().plus(VALIDITA_COPIA))) {
            Map<RuoloUtente, Boolean> attivi = new EnumMap<>(RuoloUtente.class);
            archivio.ruoli().forEach(r -> attivi.put(r.ruolo(), r.attivi()));
            List<DominioAmmesso> ammessi = archivio.domini();
            DominiAmmessi domini = new DominiAmmessi(ammessi.stream().filter(DominioAmmesso::attivo)
                    .map(DominioAmmesso::host).collect(Collectors.toSet()));
            Set<String> spenti = ammessi.stream().filter(dominio -> !dominio.attivo()).map(DominioAmmesso::host)
                    .collect(Collectors.toUnmodifiableSet());
            attuale = new Copia(adesso, modifica, Map.copyOf(attivi), domini, spenti, archivio.conferma().modalita());
            copia = attuale;
        }
        return attuale;
    }

    private static void verificaBanco(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore != null && attore.ruolo() == RuoloUtente.BANCO,
                "Impostazioni degli assistenti riservate al Banco");
    }

    private record Copia(Instant letta, long modifica, Map<RuoloUtente, Boolean> attivi, DominiAmmessi domini,
            Set<String> spenti, ModalitaConferma conferma) {}
}
