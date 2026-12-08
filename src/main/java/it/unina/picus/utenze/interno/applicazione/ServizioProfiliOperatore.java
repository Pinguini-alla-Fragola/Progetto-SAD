package it.unina.picus.utenze.interno.applicazione;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.NomeOperatore;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository;

/**
 * Profilo dell'operatore. L'identificativo viene sempre dalla sessione; il salvataggio prende il lock dell'account,
 * come la revoca: un operatore revocato nel frattempo non salva più nulla.
 */
@Service
@Transactional
class ServizioProfiliOperatore implements ProfiliOperatore {

    private static final String SOLO_OPERATORE_ATTIVO = "Il profilo lo gestisce l'operatore stesso";

    private final AccountRepository accounts;
    private final ProfiloOperatoreRepository profili;

    ServizioProfiliOperatore(AccountRepository accounts, ProfiloOperatoreRepository profili) {
        this.accounts = accounts;
        this.profili = profili;
    }

    @Override
    @Transactional(readOnly = true)
    public ProfiloOperatore consulta(IdentitaAutenticata operatore) {
        AccountJpa account = attivo(accounts.findById(idOperatore(operatore)).orElse(null));
        NomeOperatore nome = profili.findById(account.getId())
                .map(profilo -> profilo.nome(account.getNome()))
                .orElseGet(() -> NomeOperatore.dividi(account.getNome()));
        return vista(account, nome);
    }

    @Override
    public ProfiloOperatore aggiorna(IdentitaAutenticata operatore, String nome, String cognome) {
        UUID id = idOperatore(operatore);
        NomeOperatore nuovo = NomeOperatore.da(nome, cognome);
        AccountJpa account = attivo(accounts.findByIdForUpdate(id).orElse(null));
        profili.findById(id).ifPresent(profilo -> profilo.rinomina(nuovo));
        account.rinomina(nuovo.nomeVisualizzato());
        return vista(account, nuovo);
    }

    private static UUID idOperatore(IdentitaAutenticata operatore) {
        ControlloAccesso.richiedi(operatore != null && operatore.accountId() != null
                && operatore.ruolo() == RuoloUtente.OPERATORE, SOLO_OPERATORE_ATTIVO);
        return operatore.accountId();
    }

    private static AccountJpa attivo(AccountJpa account) {
        boolean attivo = account != null && account.haRuolo(RuoloUtente.OPERATORE) && account.isAttivo();
        ControlloAccesso.richiedi(attivo, SOLO_OPERATORE_ATTIVO);
        return account;
    }

    private static ProfiloOperatore vista(AccountJpa account, NomeOperatore nome) {
        return new ProfiloOperatore(nome.nome(), nome.cognome(), account.getEmail());
    }
}
