package it.unina.picus.utenze.interno.applicazione;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.utenze.api.UtenzaNonTrovataException;
import it.unina.picus.utenze.interno.dominio.AspettoInterfaccia;
import it.unina.picus.utenze.interno.dominio.TemaInterfaccia;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;

/** Legge la testata con una sola query per pagina e salva tema e aspetto con un solo aggiornamento. */
@Service
@Transactional(readOnly = true)
class ServizioPreferenzeAccount implements PreferenzeAccount {

    private final AccountRepository account;

    ServizioPreferenzeAccount(AccountRepository account) {
        this.account = account;
    }

    @Override
    public Optional<Intestazione> intestazione(UUID accountId) {
        return account.findIntestazioneById(accountId)
                .map(letta -> new Intestazione(accountId, letta.getNome(), letta.getRuolo(), letta.getTema(),
                        letta.getAspetto(), letta.getFotoVersione()));
    }

    @Override
    @Transactional
    public void scegliInterfaccia(UUID accountId, TemaInterfaccia tema, AspettoInterfaccia aspetto) {
        if (account.aggiornaInterfaccia(accountId, Objects.requireNonNull(tema, "tema obbligatorio"),
                Objects.requireNonNull(aspetto, "aspetto obbligatorio")) == 0) {
            throw new UtenzaNonTrovataException("Account non trovato.");
        }
    }
}
