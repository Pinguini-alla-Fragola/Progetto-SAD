package it.unina.picus.utenze.interno.persistenza;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import it.unina.picus.utenze.interno.applicazione.ArchivioAnagraficaOpt;

/** Denominazione e comune delle OPT su PostgreSQL: tabelle {@code utenze_account} e {@code utenze_profili_opt}. */
@Repository
class ArchivioAnagraficaOptJpa implements ArchivioAnagraficaOpt {

    private final AccountRepository accounts;
    private final ProfiloOptRepository profili;

    ArchivioAnagraficaOptJpa(AccountRepository accounts, ProfiloOptRepository profili) {
        this.accounts = accounts;
        this.profili = profili;
    }

    @Override
    public Optional<AnagraficaAttuale> bloccaPerAggiornare(UUID accountId) {
        return accounts.findByIdForUpdate(accountId).map(account -> {
            Optional<ProfiloOptJpa> profilo = profili.findById(accountId);
            return new AnagraficaAttuale(account.getRuolo(), account.isRevocato(), account.getNome(),
                    account.getEmail(), profilo.map(ProfiloOptJpa::getCodiceStruttura).orElse(null),
                    profilo.map(ProfiloOptJpa::getComuneCodice).orElse(null));
        });
    }

    @Override
    public boolean salva(UUID accountId, String nome, String comuneCodice) {
        accounts.findById(accountId).orElseThrow().rinomina(nome);
        return profili.findById(accountId).orElseThrow().aggiornaComune(comuneCodice);
    }
}
