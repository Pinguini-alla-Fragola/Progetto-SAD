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
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.OperazioneUtenzaNonConsentitaException;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.api.UtenzaRevocata;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.dominio.RegoleAccessoUtenze;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneJpa;
import it.unina.picus.utenze.interno.persistenza.TokenAttivazioneRepository;
import it.unina.picus.utenze.interno.persistenza.TokenRecuperoPasswordRepository;

/** Elenco e revoca degli account per il Banco, e anagrafica della propria organizzazione per le OPT. */
@Service
@Profile("!skeleton")
@Transactional
class ServizioAmministrazioneUtenze implements AmministrazioneUtenze {

    private final AccountRepository accounts;
    private final ProfiloOptRepository profiliOpt;
    private final ProfiloOperatoreRepository profiliOperatore;
    private final TokenAttivazioneRepository tokensAttivazione;
    private final TokenRecuperoPasswordRepository tokensRecupero;
    private final ApplicationEventPublisher eventi;
    private final Clock clock;

    @Autowired
    ServizioAmministrazioneUtenze(AccountRepository accounts, ProfiloOptRepository profiliOpt,
            ProfiloOperatoreRepository profiliOperatore, TokenAttivazioneRepository tokensAttivazione,
            TokenRecuperoPasswordRepository tokensRecupero, ApplicationEventPublisher eventi) {
        this(accounts, profiliOpt, profiliOperatore, tokensAttivazione, tokensRecupero, eventi, Clock.systemUTC());
    }

    ServizioAmministrazioneUtenze(AccountRepository accounts, ProfiloOptRepository profiliOpt,
            ProfiloOperatoreRepository profiliOperatore, TokenAttivazioneRepository tokensAttivazione,
            TokenRecuperoPasswordRepository tokensRecupero, ApplicationEventPublisher eventi, Clock clock) {
        this.accounts = accounts;
        this.profiliOpt = profiliOpt;
        this.profiliOperatore = profiliOperatore;
        this.tokensAttivazione = tokensAttivazione;
        this.tokensRecupero = tokensRecupero;
        this.eventi = eventi;
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccountAmministrativo> elencoAccountPerRuolo(RuoloUtente ruolo) {
        List<AccountJpa> lista = accounts.findByRuolo(ruolo.name());
        if (lista.isEmpty()) {
            return List.of();
        }
        Map<UUID, Riferimenti> riferimenti = riferimenti(ruolo, lista.stream().map(AccountJpa::getId).toList());
        return lista.stream().map(account -> {
            Riferimenti profilo = riferimenti.getOrDefault(account.getId(), Riferimenti.NESSUNO);
            return new AccountAmministrativo(account.getId(), account.getNome(), account.getEmail(),
                    profilo.riferimento(), profilo.comune(), RuoloUtente.valueOf(account.getRuolo()),
                    StatoUtenza.valueOf(account.getStato()));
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
                .filter(account -> RuoloUtente.OPT.name().equals(account.getRuolo()))
                .flatMap(account -> profiliOpt.findById(id).map(profilo ->
                        new ProfiloOrganizzazione(account.getEmail(), profilo.getCodiceStruttura(),
                                profilo.getComuneCodice(), profilo.getCodiceFiscale())));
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
        if (accountId == null) {
            throw new UtenzaNonTrovataException("Identificativo account obbligatorio.");
        }

        // 1. Punto unico di serializzazione: prima AccountJpa, poi TokenAttivazioneJpa
        AccountJpa account = accounts.findByIdForUpdate(accountId)
                .orElseThrow(() -> new UtenzaNonTrovataException("Account non trovato."));

        // 2. Verifica ruolo e stato sotto lock esclusivo dell'account
        if (!ruoloAtteso.name().equals(account.getRuolo())) {
            throw new OperazioneUtenzaNonConsentitaException(messaggioErroreRuolo);
        }

        if (StatoUtenza.REVOCATO.name().equals(account.getStato())) {
            throw new OperazioneUtenzaNonConsentitaException("L'account è già stato revocato.");
        }

        // 3. Blocca e invalida i token ancora attivi (ordine: account -> token)
        List<TokenAttivazioneJpa> tokenAttivi = tokensAttivazione.findAttiviByAccountIdForUpdate(accountId);
        Instant ora = Instant.now(clock);
        account.revoca();
        accounts.saveAndFlush(account);

        for (TokenAttivazioneJpa token : tokenAttivi) {
            if (!token.isUsato()) {
                token.segnaComeUsato(ora);
            }
        }
        if (!tokenAttivi.isEmpty()) {
            tokensAttivazione.saveAllAndFlush(tokenAttivi);
        }
        // Anche un eventuale link di recupero password ancora valido non deve sopravvivere alla revoca.
        tokensRecupero.invalidaTokenAttiviPerAccount(accountId, ora);
        // 4. Chi ascolta registra qui il proprio lavoro e lo svolge dopo il commit,
        //    senza tenere il lock dell'account (BUG-001).
        eventi.publishEvent(new UtenzaRevocata(accountId, ruoloAtteso));
    }
}
