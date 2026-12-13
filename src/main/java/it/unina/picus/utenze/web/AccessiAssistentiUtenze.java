package it.unina.picus.utenze.web;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.utenze.api.AccessiAssistentiApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.AutenticazioneUtenze;

/** Riconosce le sessioni di PICUS per il consenso agli assistenti AI e ne verifica l'account a ogni chiamata. */
@Component
class AccessiAssistentiUtenze implements AccessiAssistentiApi {

    private final AutenticazioneUtenze utenze;

    AccessiAssistentiUtenze(AutenticazioneUtenze utenze) {
        this.utenze = utenze;
    }

    @Override
    public Optional<TitolareSessione> titolare(Object principale) {
        if (principale instanceof PrincipalePicus picus) {
            return Optional.of(new TitolareSessione(new IdentitaAutenticata(picus.accountId(), picus.ruolo()),
                    picus.versioneCredenziali()));
        }
        return Optional.empty();
    }

    @Override
    public Optional<IdentitaAutenticata> verifica(UUID accountId, long versioneCredenziali) {
        return utenze.verificaAccountSessione(accountId, versioneCredenziali);
    }
}
