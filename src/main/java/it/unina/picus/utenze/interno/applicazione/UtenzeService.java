package it.unina.picus.utenze.interno.applicazione;

import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.interno.dominio.FinestraRipristino;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.AccountRepository.ConservazioneAccount;
import it.unina.picus.utenze.interno.persistenza.AccountRepository.NomeAccount;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa;
import it.unina.picus.utenze.interno.persistenza.OperatoreComuneJpa;
import it.unina.picus.utenze.interno.persistenza.OperatoreComuneRepository;
import it.unina.picus.utenze.interno.persistenza.OperatoreMisuraJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/**
 * Consultazione degli account e dei profili per gli altri moduli. Accesso e amministrazione degli account hanno
 * servizi propri ({@link ServizioAutenticazioneUtenze}, {@link ServizioAmministrazioneUtenze}).
 */
@Service
@Transactional(readOnly = true)
class UtenzeService implements UtenzeApi, NomiAccountApi {

    private final AccountRepository accounts;
    private final ProfiloOptRepository profiliOpt;
    private final ProfiloOperatoreRepository profiliOperatore;
    private final OperatoreComuneRepository comuniOperatori;
    private final EntityManager em;
    private final ElencoAccountJpa elenco;
    private final FinestraRipristino finestra;
    private final RiferimentiCatalogo catalogo;

    @SuppressWarnings("java:S107") // account, profili, comuni di lavoro, lock, elenco, conservazione e catalogo
    UtenzeService(AccountRepository accounts, ProfiloOptRepository profiliOpt,
                  ProfiloOperatoreRepository profiliOperatore, OperatoreComuneRepository comuniOperatori,
                  EntityManager em, ElencoAccountJpa elenco, FinestraRipristino finestra,
                  RiferimentiCatalogo catalogo) {
        this.accounts = accounts;
        this.profiliOpt = profiliOpt;
        this.profiliOperatore = profiliOperatore;
        this.comuniOperatori = comuniOperatori;
        this.em = em;
        this.elenco = elenco;
        this.finestra = finestra;
        this.catalogo = catalogo;
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, String> nomiVisualizzati(Set<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        return accounts.findNomiByIdIn(accountIds).stream()
                .collect(Collectors.toUnmodifiableMap(NomeAccount::getId, NomeAccount::getNome));
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, RuoloUtente> ruoli(Set<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        return accounts.findNomiByIdIn(accountIds).stream()
                .collect(Collectors.toUnmodifiableMap(NomeAccount::getId, NomeAccount::getRuolo));
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, NomeERuolo> nomiERuoli(Set<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        return accounts.findNomiByIdIn(accountIds).stream().collect(Collectors.toUnmodifiableMap(
                NomeAccount::getId, nome -> new NomeERuolo(nome.getNome(), nome.getRuolo())));
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, Nominativo> nominativi(Set<UUID> accountIds) {
        return accountIds.isEmpty() ? Map.of() : elenco.nominativi(accountIds);
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, String> comuni(Set<UUID> accountIds) {
        Map<UUID, String> codici = accountIds.isEmpty() ? Map.of() : elenco.codiciComune(accountIds);
        if (codici.isEmpty()) {
            return Map.of();
        }
        Map<String, String> nomi = catalogo.nomiComuni(Set.copyOf(codici.values()));
        Map<UUID, String> comuni = new HashMap<>();
        codici.forEach((account, codice) -> {
            String nome = nomi.get(codice);
            if (nome != null) {
                comuni.put(account, nome);
            }
        });
        return Map.copyOf(comuni);
    }

    /** {@inheritDoc} */
    @Override
    public Map<UUID, ProfiloAccount> profili(Set<UUID> accountIds) {
        if (accountIds.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> comuni = comuni(accountIds);
        return nomiERuoli(accountIds).entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey,
                voce -> new ProfiloAccount(voce.getValue().nome(), voce.getValue().ruolo(),
                        comuni.get(voce.getKey()))));
    }

    @Override
    public Set<UUID> cercaPerNome(String parola, RuoloUtente ruolo) {
        return new LinkedHashSet<>(elenco.idPerNome(parola, ruolo));
    }

    @Override
    public Optional<AccountSintetico> cercaAccount(UUID accountId) {
        if (accountId == null) {
            return Optional.empty();
        }
        return accounts.findById(accountId).map(UtenzeService::sintetico);
    }

    @Override
    public List<AccountSintetico> elencoAccountAttivi(RuoloUtente ruolo) {
        return accounts.findByRuoloAndStato(ruolo, StatoUtenza.ATTIVO).stream()
                .map(UtenzeService::sintetico).toList();
    }

    @Override
    public List<ProfiloErogatore> elencoOperatoriAttiviPerMisura(
            long misuraId, Set<String> comuni, boolean includiCentriPicus) {
        if (comuni.isEmpty() && !includiCentriPicus) {
            return List.of();
        }
        // Un insieme vuoto in "in ()" non e' portabile: un codice impossibile mantiene valida la query.
        var ammessi = comuni.isEmpty() ? Set.of("") : comuni;
        var profili = profiliOperatore.perMisuraNeiComuni(misuraId, ammessi, includiCentriPicus);
        var altri = altriComuni(profili.stream().map(ProfiloOperatoreRepository.ProfiloCompatibile::getAccountId)
                .collect(Collectors.toSet()));
        return profili.stream()
                .map(p -> new ProfiloErogatore(p.getAccountId(), p.getNome(),
                        p.getTipologia(), p.getComuneCodice(), p.isCentroPicus(),
                        List.copyOf(altri.getOrDefault(p.getAccountId(), Set.of()))))
                .toList();
    }

    /** Comuni di lavoro indicati nel profilo, per operatore e in ordine di codice. */
    private Map<UUID, Set<String>> altriComuni(Set<UUID> operatori) {
        if (operatori.isEmpty()) {
            return Map.of();
        }
        return comuniOperatori.diOperatori(operatori).stream().collect(Collectors.groupingBy(
                OperatoreComuneJpa::getAccountId,
                Collectors.mapping(OperatoreComuneJpa::getComuneCodice, Collectors.toCollection(TreeSet::new))));
    }

    @Override
    public List<ProfiloErogatore> elencoOptAttiveNeiComuni(Set<UUID> ids, Set<String> comuni) {
        if (ids.isEmpty() || comuni.isEmpty()) {
            return List.of();
        }
        return profiliOpt.attiveNeiComuni(ids, comuni).stream().map(p -> new ProfiloErogatore(
                p.getAccountId(), p.getNome(), TipoErogatore.OPT, p.getComuneCodice(), false)).toList();
    }

    @Override
    public Map<UUID, Instant> datiScadutiFinoA(Instant istante) {
        Map<UUID, Instant> scaduti = new HashMap<>();
        for (ConservazioneAccount account : accounts.findConservazioni()) {
            if (!finestra.datiConservati(account.getRevocatoIl(), istante)) {
                scaduti.put(account.getId(), istante);
            } else if (account.getDatiScadutiFinoA() != null) {
                scaduti.put(account.getId(), account.getDatiScadutiFinoA());
            }
        }
        return Map.copyOf(scaduti);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<ProfiloErogatore> bloccaProfiloPerMisura(UUID accountId, long misuraId) {
        if (accountId == null) {
            return Optional.empty();
        }
        var account = blocca(AccountJpa.class, accountId);
        if (account == null || !account.isAttivo()) {
            return Optional.empty();
        }
        return switch (account.getRuolo()) {
            case OPT -> Optional.ofNullable(blocca(ProfiloOptJpa.class, accountId))
                    .map(p -> new ProfiloErogatore(accountId, account.getNome(), TipoErogatore.OPT,
                            p.getComuneCodice(), false));
            case OPERATORE -> bloccaOperatorePerMisura(account, misuraId);
            case BANCO -> Optional.empty();
        };
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean bloccaAccountAttivo(UUID accountId) {
        if (accountId == null) {
            return false;
        }
        var account = blocca(AccountJpa.class, accountId);
        return account != null && account.isAttivo();
    }

    private Optional<ProfiloErogatore> bloccaOperatorePerMisura(AccountJpa account, long misuraId) {
        UUID accountId = account.getId();
        var profilo = blocca(ProfiloOperatoreJpa.class, accountId);
        var competenza = blocca(OperatoreMisuraJpa.class, new OperatoreMisuraJpa.Chiave(accountId, misuraId));
        if (profilo == null || competenza == null) {
            return Optional.empty();
        }
        // L'operatore cambia i comuni di lavoro sotto il lock dell'account, già preso qui: la lettura è stabile.
        var altri = altriComuni(Set.of(accountId)).getOrDefault(accountId, Set.of());
        return Optional.of(new ProfiloErogatore(accountId, account.getNome(),
                profilo.getTipologia(), profilo.getComuneCodice(), profilo.isCentroPicus(),
                List.copyOf(altri)));
    }

    private <T> T blocca(Class<T> tipo, Object id) {
        var entita = em.find(tipo, id, LockModeType.PESSIMISTIC_READ);
        if (entita != null) {
            em.refresh(entita, LockModeType.PESSIMISTIC_READ);
        }
        return entita;
    }

    private static AccountSintetico sintetico(AccountJpa a) {
        return new AccountSintetico(a.getId(), a.getNome(),
                a.getRuolo(), a.getStato());
    }
}
