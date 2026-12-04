package it.unina.picus.utenze.interno.applicazione;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;

/**
 * Accesso con email e password e verifica dell'account a ogni richiesta di una sessione aperta.
 *
 * <p>Un indirizzo sconosciuto, un account senza password o una password troppo lunga costano quanto una password
 * sbagliata, con un confronto su un hash fittizio: il tempo di risposta non dice quali indirizzi sono registrati.</p>
 */
@Service
@Profile("!skeleton")
@Transactional
class ServizioAutenticazioneUtenze implements AutenticazioneUtenze {

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final String hashFittizio;

    ServizioAutenticazioneUtenze(AccountRepository accounts, PasswordEncoder encoder) {
        this.accounts = accounts;
        this.encoder = encoder;
        this.hashFittizio = encoder.encode(UUID.randomUUID().toString());
    }

    @Override
    public Optional<AccessoVerificato> verificaAccesso(String email, String password) {
        String chiave = FormatoEmail.chiave(email);
        if (chiave == null || password == null || password.isEmpty()
                || password.getBytes(StandardCharsets.UTF_8).length > PoliticaPassword.LUNGHEZZA_MAX_BYTE) {
            confrontoFittizio();
            return Optional.empty();
        }

        Optional<AccountJpa> trovato = accounts.findByEmailIgnoreCase(chiave);
        String passwordHash = trovato.map(AccountJpa::getPasswordHash).orElse(null);
        if (passwordHash == null) {
            confrontoFittizio();
            return Optional.empty();
        }

        AccountJpa account = trovato.get();
        if (!encoder.matches(password, passwordHash) || !account.isAttivo()) {
            return Optional.empty();
        }

        if (encoder.upgradeEncoding(passwordHash)) {
            // Solo se l'hash è ancora quello verificato: un cambio password concorrente non va annullato.
            accounts.aggiornaHashSeInvariato(account.getId(), passwordHash, encoder.encode(password));
        }
        return Optional.of(new AccessoVerificato(identita(account), account.getVersioneCredenziali()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IdentitaAutenticata> verificaAccountAttivo(UUID accountId) {
        if (accountId == null) {
            return Optional.empty();
        }
        return accounts.findById(accountId).filter(AccountJpa::isAttivo).map(ServizioAutenticazioneUtenze::identita);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IdentitaAutenticata> verificaAccountSessione(UUID accountId, long versioneCredenziali) {
        if (accountId == null) {
            return Optional.empty();
        }
        // Una password cambiata dopo l'accesso chiude la sessione, come una revoca.
        return accounts.findById(accountId).filter(AccountJpa::isAttivo)
                .filter(account -> account.getVersioneCredenziali() == versioneCredenziali)
                .map(ServizioAutenticazioneUtenze::identita);
    }

    private void confrontoFittizio() {
        encoder.matches(UUID.randomUUID().toString(), hashFittizio);
    }

    private static IdentitaAutenticata identita(AccountJpa account) {
        return new IdentitaAutenticata(account.getId(), RuoloUtente.valueOf(account.getRuolo()));
    }
}
