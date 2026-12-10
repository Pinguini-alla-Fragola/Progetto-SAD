package it.unina.picus.utenze.interno.applicazione;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze.AccessoVerificato;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.PasskeyJpa;
import it.unina.picus.utenze.interno.persistenza.PasskeyRepository;

/**
 * Accesso con passkey senza sessione. Un accesso fallito ha sempre lo stesso esito, qualunque ne sia la causa,
 * compreso un account revocato.
 */
@Service
class ServizioAccessoPasskey implements AccessoPasskey {

    private static final String ESITO_ACCESSO = "Accesso con passkey non riuscito";

    private final CerimonieWebAuthn cerimonie;
    private final RegolePasskey regole;
    private final AccountRepository accounts;
    private final PasskeyRepository passkey;

    ServizioAccessoPasskey(CerimonieWebAuthn cerimonie, RegolePasskey regole, AccountRepository accounts,
            PasskeyRepository passkey) {
        this.cerimonie = cerimonie;
        this.regole = regole;
        this.accounts = accounts;
        this.passkey = passkey;
    }

    @Override
    public SfidaPasskey avviaAccesso() {
        return cerimonie.sfidaAccesso();
    }

    @Override
    @Transactional
    public AccessoVerificato concludiAccesso(SfidaPasskey sfida, String risposta) {
        if (!cerimonie.valida(sfida, null)) {
            throw CerimonieWebAuthn.nonRiuscito();
        }
        UsoVerificato uso = cerimonie.verificaUso(sfida, risposta, ESITO_ACCESSO);
        PasskeyJpa usata = passkey.findByCredentialId(uso.credentialId())
                .orElseThrow(CerimonieWebAuthn::nonRiuscito);
        // Solo dopo la verifica: un account non attivo, revocato compreso, ha lo stesso esito di una passkey non valida.
        AccountJpa account = accounts.findById(usata.getAccountId()).filter(AccountJpa::isAttivo)
                .orElseThrow(CerimonieWebAuthn::nonRiuscito);
        regole.registraUso(uso, ESITO_ACCESSO);
        return new AccessoVerificato(new IdentitaAutenticata(account.getId(), account.getRuolo()),
                account.getVersioneCredenziali());
    }
}
