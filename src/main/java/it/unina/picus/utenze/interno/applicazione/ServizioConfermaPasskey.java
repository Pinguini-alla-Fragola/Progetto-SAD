package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.PasskeyException.Motivo;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.UserHandlePasskeyRepository;

/** Conferma d'identità di un account già autenticato, che accetta solo una sua passkey (sblocco del Banco). */
@Service
class ServizioConfermaPasskey implements ConfermaPasskey {

    private static final String ESITO_CONFERMA = "Conferma con passkey non riuscita";
    private static final Logger LOG = LoggerFactory.getLogger(ServizioConfermaPasskey.class);

    private final CerimonieWebAuthn cerimonie;
    private final RegolePasskey regole;
    private final AccountRepository accounts;
    private final PasskeyRepository passkey;
    private final UserHandlePasskeyRepository handles;

    ServizioConfermaPasskey(CerimonieWebAuthn cerimonie, RegolePasskey regole, AccountRepository accounts,
            PasskeyRepository passkey, UserHandlePasskeyRepository handles) {
        this.cerimonie = cerimonie;
        this.regole = regole;
        this.accounts = accounts;
        this.passkey = passkey;
        this.handles = handles;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean disponibile(UUID accountId) {
        return accountId != null && passkey.countByAccountId(accountId) > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public SfidaPasskey avviaConferma(IdentitaAutenticata identita) {
        UUID accountId = regole.accountAttivo(identita).getId();
        String userHandle = handles.findById(accountId).map(UserHandlePasskeyJpa::getUserHandle).orElse(null);
        if (userHandle == null || passkey.countByAccountId(accountId) == 0) {
            throw new PasskeyException(Motivo.NON_TROVATA);
        }
        return cerimonie.sfidaConferma(accountId, userHandle);
    }

    @Override
    @Transactional
    public void concludiConferma(IdentitaAutenticata identita, SfidaPasskey sfida, String risposta) {
        UUID accountId = identita == null ? null : identita.accountId();
        if (accountId == null || !cerimonie.valida(sfida, accountId)) {
            throw CerimonieWebAuthn.nonRiuscito();
        }
        UsoVerificato uso = cerimonie.verificaUso(sfida, risposta, ESITO_CONFERMA);
        // La libreria ha già legato la risposta allo user handle della sfida: qui si ricontrolla l'account.
        boolean dellAccount = passkey.findByCredentialId(uso.credentialId())
                .filter(p -> accountId.equals(p.getAccountId())).isPresent();
        boolean attivo = accounts.findById(accountId).filter(AccountJpa::isAttivo).isPresent();
        if (!dellAccount || !attivo) {
            LOG.info("{} (causa=account)", ESITO_CONFERMA);
            throw CerimonieWebAuthn.nonRiuscito();
        }
        regole.registraUso(uso, ESITO_CONFERMA);
    }
}
