package it.unina.picus.utenze.interno.applicazione;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.GestionePasskey.PasskeyRegistrata;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyRepository;

/** Regole comuni a gestione, accesso e conferma con passkey: account attivo, user handle, nome, uso registrato. */
@Component
class RegolePasskey {

    private static final int LUNGHEZZA_USER_HANDLE = 32;
    private static final Logger LOG = LoggerFactory.getLogger(RegolePasskey.class);
    private static final SecureRandom CASUALE = new SecureRandom();

    private final AccountRepository accounts;
    private final PasskeyRepository passkey;
    private final UserHandlePasskeyRepository handles;
    private final Clock clock;

    RegolePasskey(AccountRepository accounts, PasskeyRepository passkey, UserHandlePasskeyRepository handles,
            Clock clock) {
        this.accounts = accounts;
        this.passkey = passkey;
        this.handles = handles;
        this.clock = clock;
    }

    AccountJpa accountAttivo(IdentitaAutenticata identita) {
        UUID id = identita == null ? null : identita.accountId();
        AccountJpa account = id == null ? null : accounts.findById(id).orElse(null);
        ControlloAccesso.richiedi(account != null && account.isAttivo(),
                "Gestione delle passkey riservata a un account attivo");
        return account;
    }

    /**
     * La libreria ha controllato il contatore letto all'inizio: l'aggiornamento è condizionato, così un uso
     * concorrente della stessa passkey non può far arretrare il valore (e il secondo viene respinto).
     */
    void registraUso(UsoVerificato uso, String esitoNegativo) {
        if (passkey.registraUso(uso.credentialId(), uso.contatore(), Instant.now(clock), uso.backupIdoneo(),
                uso.backupAttivo()) != 1) {
            LOG.info("{} (causa=contatore)", esitoNegativo);
            throw CerimonieWebAuthn.nonRiuscito();
        }
    }

    /** Lo user handle è uno per account: assegnato in modo atomico la prima volta, poi sempre riletto. */
    String userHandle(UUID accountId) {
        byte[] valore = new byte[LUNGHEZZA_USER_HANDLE];
        CASUALE.nextBytes(valore);
        handles.creaSeAssente(accountId, Base64.getUrlEncoder().withoutPadding().encodeToString(valore));
        return handles.findById(accountId).map(UserHandlePasskeyJpa::getUserHandle)
                .orElseThrow(() -> new IllegalStateException("User handle WebAuthn non disponibile"));
    }

    static String etichetta(String valore) {
        if (valore == null || valore.isBlank()) {
            throw new PasskeyException(Motivo.ETICHETTA_MANCANTE);
        }
        String nome = valore.strip();
        // La colonna conta caratteri, non unità UTF-16: un emoji vale 1.
        if (nome.codePointCount(0, nome.length()) > GestionePasskey.LUNGHEZZA_MAX_ETICHETTA
                || Testo.contieneCaratteriDiControllo(nome, Impaginazione.VIETATA)) {
            throw new PasskeyException(Motivo.ETICHETTA_NON_VALIDA);
        }
        return nome;
    }

    static PasskeyRegistrata vista(PasskeyJpa p) {
        return new PasskeyRegistrata(p.getId(), p.getEtichetta(), p.getCreataIl(), p.getUltimoUsoIl());
    }
}
