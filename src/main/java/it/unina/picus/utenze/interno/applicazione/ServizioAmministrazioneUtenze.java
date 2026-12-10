package it.unina.picus.utenze.interno.applicazione;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaRevocata;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

/** Elenco e revoca degli account per il Banco, e anagrafica della propria organizzazione per le OPT. */
@Service
@Transactional
class ServizioAmministrazioneUtenze implements AmministrazioneUtenze {

    private final AccountRepository accounts;
    private final ProfiloOptRepository profiliOpt;
    private final ProfiloOperatoreRepository profiliOperatore;
    private final AccountBloccati bloccati;
    private final PasskeyRepository passkey;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    @Autowired
    ServizioAmministrazioneUtenze(AccountRepository accounts, ProfiloOptRepository profiliOpt,
            ProfiloOperatoreRepository profiliOperatore, AccountBloccati bloccati, PasskeyRepository passkey,
            ApplicationEventPublisher eventi) {
        this(accounts, profiliOpt, profiliOperatore, bloccati, passkey, eventi, Clock.systemUTC());
    }

    ServizioAmministrazioneUtenze(AccountRepository accounts, ProfiloOptRepository profiliOpt,
            ProfiloOperatoreRepository profiliOperatore, AccountBloccati bloccati, PasskeyRepository passkey,
            ApplicationEventPublisher eventi, Clock clock) {
        this.accounts = accounts;
        this.profiliOpt = profiliOpt;
        this.profiliOperatore = profiliOperatore;
        this.bloccati = bloccati;
        this.passkey = passkey;
        this.eventi = eventi;
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountAmministrativo> elencoAccountPerRuolo(RuoloUtente ruolo) {
        List<AccountJpa> lista = accounts.findByRuolo(ruolo);
        if (lista.isEmpty()) {
            return List.of();
        }
        Map<UUID, Riferimenti> riferimenti = riferimenti(ruolo, lista.stream().map(AccountJpa::getId).toList());
        return lista.stream().map(account -> {
            Riferimenti profilo = riferimenti.getOrDefault(account.getId(), Riferimenti.NESSUNO);
            return new AccountAmministrativo(account.getId(), account.getNome(), account.getEmail(),
                    profilo.riferimento(), profilo.comune(), account.getRuolo(),
                    account.getStato(), null, null, null, null);
        }).toList();
    }

    /** Codice struttura e comune per le OPT, tipologia e comune per gli Operatori, niente per il Banco. */
    private Map<UUID, Riferimenti> riferimenti(RuoloUtente ruolo, List<UUID> ids) {
        return switch (ruolo) {
            case OPT -> profiliOpt.findAllById(ids).stream().collect(Collectors.toMap(ProfiloOptJpa::getAccountId,
                    p -> new Riferimenti(p.getCodiceStruttura(), p.getComuneCodice())));
            case OPERATORE -> profiliOperatore.findAllById(ids).stream().collect(Collectors.toMap(
                    ProfiloOperatoreJpa::getAccountId, p -> new Riferimenti(p.getTipologia(), p.getComuneCodice())));
            case BANCO -> Map.of();
        };
    }

    private record Riferimenti(String riferimento, String comune) {
        static final Riferimenti NESSUNO = new Riferimenti(null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ProfiloOrganizzazione> consultaPropriaOpt(IdentitaAutenticata identita) {
        if (identita.ruolo() != RuoloUtente.OPT) {
            return Optional.empty();
        }
        UUID id = identita.accountId();
        return accounts.findById(id)
                .filter(AccountJpa::isAttivo)
                .filter(account -> account.haRuolo(RuoloUtente.OPT))
                .flatMap(account -> profiliOpt.findById(id).map(profilo ->
                        new ProfiloOrganizzazione(account.getEmail(), profilo.getCodiceStruttura(),
                                profilo.getComuneCodice(), profilo.referente().orElse(null),
                                profilo.getSedeIndirizzo())));
    }

    @Override
    public void revocaUtenzaOpt(IdentitaAutenticata attore, UUID optAccountId) {
        RegoleAccessoUtenze.verificaBanco(attore);
        revocaAccount(optAccountId, RuoloUtente.OPT,
                "La revoca manuale è consentita solo per account con ruolo OPT.");
    }

    @Override
    public void revocaUtenzaOperatore(IdentitaAutenticata attore, UUID operatoreAccountId) {
        RegoleAccessoUtenze.verificaBanco(attore);
        revocaAccount(operatoreAccountId, RuoloUtente.OPERATORE,
                "La revoca manuale è consentita solo per account con ruolo OPERATORE.");
    }

    private void revocaAccount(UUID accountId, RuoloUtente ruoloAtteso, String messaggioErroreRuolo) {
        // 1. Lock dell'account, poi ruolo e stato sotto lock (ordine: account -> token -> passkey)
        AccountJpa account = bloccati.perOperazione(accountId, ruoloAtteso, messaggioErroreRuolo,
                a -> !a.isRevocato(), "L'account è già stato revocato.");

        // 2. Revoca, poi chiusura dei link di attivazione e di recupero password ancora validi
        Instant ora = Instant.now(clock);
        account.revoca(ora);
        accounts.flush();
        bloccati.invalidaLink(accountId, ora);
        // Anche le passkey sono credenziali: si eliminano come i link, così un account riattivato in futuro non
        // ritrova passkey vecchie ancora valide. Resta solo lo user handle, casuale e senza dati personali.
        passkey.rimuoviTutteDellAccount(accountId);
        // 3. Chi ascolta registra qui il proprio lavoro e lo svolge dopo il commit,
        //    senza tenere il lock dell'account (BUG-001).
        eventi.publishEvent(new UtenzaRevocata(accountId, ruoloAtteso));
    }
}
