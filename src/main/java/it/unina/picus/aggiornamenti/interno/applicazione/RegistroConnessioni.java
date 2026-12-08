package it.unina.picus.aggiornamenti.interno.applicazione;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import it.unina.picus.aggiornamenti.api.Destinatari;
import it.unina.picus.shared.ControlloSessione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpSession;

/**
 * Connessioni aperte in questo processo, indicizzate per account e per ruolo (ADR-001: un solo processo). Ogni
 * sessione tiene al massimo {@code picus.aggiornamenti.massimo-per-sessione} flussi e ogni account
 * {@code massimo-per-account}: oltre, il più vecchio riceve {@code sostituito} e si chiude senza che il browser lo
 * riapra. Oltre {@code massimo-connessioni} un nuovo flusso si rifiuta.
 *
 * <p>Gli invii partono da thread virtuali dedicati. Alla chiusura dell'applicazione i flussi si chiudono prima dello
 * spegnimento ordinato del server, che altrimenti li aspetterebbe: i browser si ricollegano al riavvio. Fermato e
 * riavviato, per esempio quando i test mettono in pausa un contesto in cache, il registro torna ad accettare flussi:
 * gli invii si spengono solo con la distruzione del bean.</p>
 */
@Component
public class RegistroConnessioni implements SmartLifecycle {

    private final ControlloSessione controlloSessione;
    private final int massimoPerSessione;
    private final int massimoPerAccount;
    private final int massimoConnessioni;
    private final ExecutorService invii = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("aggiornamenti-", 0).factory());

    private final Map<UUID, List<Connessione>> perAccount = new HashMap<>();
    private final Map<RuoloUtente, Set<Connessione>> perRuolo = new EnumMap<>(RuoloUtente.class);
    private int aperte;
    private boolean attivo;

    RegistroConnessioni(ControlloSessione controlloSessione,
            @Value("${picus.aggiornamenti.massimo-per-sessione}") int massimoPerSessione,
            @Value("${picus.aggiornamenti.massimo-per-account}") int massimoPerAccount,
            @Value("${picus.aggiornamenti.massimo-connessioni}") int massimoConnessioni) {
        this.controlloSessione = controlloSessione;
        this.massimoPerSessione = massimoPerSessione;
        this.massimoPerAccount = massimoPerAccount;
        this.massimoConnessioni = massimoConnessioni;
    }

    /**
     * Registra un flusso e gli accoda l'evento {@code pronto}: il browser rilegge una volta, così niente di quanto
     * cambiato prima della registrazione va perso.
     *
     * @param identita account e ruolo verificati della sessione
     * @param sessione sessione che apre il flusso
     * @param canale flusso verso il browser
     * @return la connessione; vuoto se si è raggiunto il numero massimo di connessioni o l'applicazione si ferma
     */
    public Optional<Connessione> apri(IdentitaAutenticata identita, HttpSession sessione, Canale canale) {
        Connessione nuova = new Connessione(canale, identita.accountId(), identita.ruolo(), sessione, invii,
                this::togli);
        List<Connessione> eccedenti;
        synchronized (this) {
            eccedenti = eccedenti(perAccount.getOrDefault(identita.accountId(), List.of()), nuova.sessioneId());
            if (!attivo || aperte - eccedenti.size() >= massimoConnessioni) {
                return Optional.empty();
            }
            eccedenti.forEach(this::togli);
            perAccount.computeIfAbsent(nuova.accountId(), account -> new ArrayList<>()).add(nuova);
            perRuolo.computeIfAbsent(nuova.ruolo(), ruolo -> new LinkedHashSet<>()).add(nuova);
            aperte++;
        }
        eccedenti.forEach(Connessione::congeda);
        nuova.accodaPronto();
        return Optional.of(nuova);
    }

    /**
     * Toglie la connessione dal registro e chiude il flusso; più chiamate non hanno effetti.
     *
     * @param connessione connessione da chiudere
     */
    public void chiudi(Connessione connessione) {
        togli(connessione);
        connessione.chiudi();
    }

    /**
     * Chiude i flussi di una sessione finita: uscita, scadenza o invalidazione.
     *
     * @param sessioneId identificativo della sessione
     */
    public void chiudiSessione(String sessioneId) {
        chiudiSe(connessione -> Objects.equals(connessione.sessioneId(), sessioneId));
    }

    /**
     * Chiude i flussi di un account revocato o con credenziali cambiate: il browser si ricollega e il controllo della
     * sessione decide se riaprirli.
     *
     * @param accountId account
     */
    public void chiudiAccount(UUID accountId) {
        chiudiSe(connessione -> connessione.accountId().equals(accountId));
    }

    /**
     * Accoda i segnali alle connessioni dei destinatari.
     *
     * @param segnalazioni segnali già confermati dal commit
     */
    void consegna(Collection<Segnalazione> segnalazioni) {
        for (Segnalazione segnalazione : segnalazioni) {
            destinazioni(segnalazione.destinatari())
                    .forEach(connessione -> connessione.accoda(segnalazione.argomento(), segnalazione.risorsaId()));
        }
    }

    /**
     * Battito di ogni flusso, senza query: chiude quelli la cui sessione è scaduta in memoria (inattività o durata
     * massima), così il browser si ricollega e riceve 401; agli altri accoda {@code battito}.
     */
    @Scheduled(fixedRateString = "${picus.aggiornamenti.battito}",
            initialDelayString = "${picus.aggiornamenti.battito}")
    void battito() {
        for (Connessione connessione : connessioni(connessione -> true)) {
            if (controlloSessione.scaduta(connessione.sessione())) {
                chiudi(connessione);
            } else {
                connessione.accodaBattito();
            }
        }
    }

    @Override
    public synchronized void start() {
        attivo = true;
    }

    @Override
    public void stop() {
        synchronized (this) {
            attivo = false;
        }
        chiudiSe(connessione -> true);
    }

    @Override
    public synchronized boolean isRunning() {
        return attivo;
    }

    @PreDestroy
    void spegniInvii() {
        invii.shutdownNow();
    }

    private void chiudiSe(Predicate<Connessione> condizione) {
        connessioni(condizione).forEach(this::chiudi);
    }

    private synchronized List<Connessione> connessioni(Predicate<Connessione> condizione) {
        return perAccount.values().stream().flatMap(List::stream).filter(condizione).toList();
    }

    private synchronized Set<Connessione> destinazioni(Destinatari destinatari) {
        Set<Connessione> scelte = new LinkedHashSet<>();
        destinatari.ruoli().forEach(ruolo -> scelte.addAll(perRuolo.getOrDefault(ruolo, Set.of())));
        destinatari.account().forEach(account -> scelte.addAll(perAccount.getOrDefault(account, List.of())));
        return scelte;
    }

    /** I più vecchi oltre il limite della sessione, poi i più vecchi oltre quello dell'account. */
    private List<Connessione> eccedenti(List<Connessione> dellAccount, String sessioneId) {
        List<Connessione> dellaSessione = dellAccount.stream()
                .filter(connessione -> Objects.equals(connessione.sessioneId(), sessioneId)).toList();
        List<Connessione> eccedenti = new ArrayList<>(
                dellaSessione.subList(0, Math.max(0, dellaSessione.size() - massimoPerSessione + 1)));
        List<Connessione> restanti = new ArrayList<>(dellAccount);
        restanti.removeAll(eccedenti);
        eccedenti.addAll(restanti.subList(0, Math.max(0, restanti.size() - massimoPerAccount + 1)));
        return eccedenti;
    }

    /** Toglie la connessione dal registro senza toccare il flusso. */
    private synchronized void togli(Connessione connessione) {
        List<Connessione> dellAccount = perAccount.get(connessione.accountId());
        if (dellAccount == null || !dellAccount.remove(connessione)) {
            return;
        }
        if (dellAccount.isEmpty()) {
            perAccount.remove(connessione.accountId());
        }
        perRuolo.get(connessione.ruolo()).remove(connessione);
        aperte--;
    }
}
