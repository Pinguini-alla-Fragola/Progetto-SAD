package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;
import java.util.UUID;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.dominio.FormatoEmail;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;

/**
 * Accesso con email e password e verifica dell'account a ogni richiesta di una sessione aperta.
 *
 * <p>Un indirizzo sconosciuto, un account senza password o una password troppo lunga costano quanto una password
 * sbagliata, con un confronto su un hash fittizio: il tempo di risposta non dice quali indirizzi sono registrati.</p>
 *
 * <p>BCrypt dura centinaia di millisecondi: il confronto avviene fuori da ogni transazione, senza tenere una
 * connessione del pool. Solo l'eventuale aggiornamento dell'hash ne apre una, breve.</p>
 */
@Service
class ServizioAutenticazioneUtenze implements AutenticazioneUtenze {

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final TransactionTemplate transazione;
    private final String hashFittizio;

    ServizioAutenticazioneUtenze(AccountRepository accounts, PasswordEncoder encoder,
            PlatformTransactionManager transazioni) {
        this.accounts = accounts;
        this.encoder = encoder;
        this.transazione = new TransactionTemplate(transazioni);
        this.hashFittizio = encoder.encode(UUID.randomUUID().toString());
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS)
    public Optional<AccessoVerificato> verificaAccesso(String email, String password) {
        String chiave = FormatoEmail.chiave(email);
        if (chiave == null || !PoliticaPassword.confrontabile(password)) {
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
            String aggiornato = encoder.encode(password);
            transazione.executeWithoutResult(
                    stato -> accounts.aggiornaHashSeInvariato(account.getId(), passwordHash, aggiornato));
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
        return new IdentitaAutenticata(account.getId(), account.getRuolo());
    }
}
