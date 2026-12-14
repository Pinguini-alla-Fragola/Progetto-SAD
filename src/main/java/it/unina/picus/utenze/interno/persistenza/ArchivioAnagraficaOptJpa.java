package it.unina.picus.utenze.interno.persistenza;

import java.util.List;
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
    public List<AnagraficaCsv> anagraficheEsportabili() {
        return profili.anagraficheEsportabili();
    }

    @Override
    public Optional<UUID> cercaAccountPerCodiceStruttura(String codiceStruttura) {
        return profili.cercaAccountPerCodiceStruttura(codiceStruttura);
    }

    @Override
    public boolean emailOccupata(String email) {
        return accounts.existsByEmailIgnoreCase(email);
    }

    @Override
    public Optional<AnagraficaAttuale> leggi(UUID accountId) {
        return accounts.findById(accountId).map(this::anagrafica);
    }

    @Override
    public Optional<AnagraficaAttuale> bloccaPerAggiornare(UUID accountId) {
        return accounts.findByIdForUpdate(accountId).map(this::anagrafica);
    }

    private AnagraficaAttuale anagrafica(AccountJpa account) {
        var profilo = profili.findById(account.getId());
        return new AnagraficaAttuale(account.getRuolo(), account.isRevocato(), account.getNome(),
                account.getEmail(), profilo.map(ProfiloOptJpa::getCodiceStruttura).orElse(null),
                profilo.map(ProfiloOptJpa::getComuneCodice).orElse(null),
                profilo.filter(ProfiloOptJpa::haSede)
                        .map(p -> new Sede(p.getSedeIndirizzo(), p.getSedeLatitudine(), p.getSedeLongitudine()))
                        .orElse(null));
    }

    @Override
    public boolean salva(UUID accountId, String nome, String comuneCodice) {
        accounts.findById(accountId).orElseThrow().rinomina(nome);
        boolean rimossa = profili.findById(accountId).orElseThrow().aggiornaComune(comuneCodice);
        profili.flush();
        return rimossa;
    }
}
