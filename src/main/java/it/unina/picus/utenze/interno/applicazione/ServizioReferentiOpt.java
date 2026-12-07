package it.unina.picus.utenze.interno.applicazione;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.ReferenteOpt;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

/**
 * Referente dell'OPT. L'identificativo dell'OPT viene sempre dalla sessione: un'OPT non può leggere né cambiare il
 * referente di un'altra. Il salvataggio prende il lock dell'account, come la revoca: un'OPT revocata nel frattempo
 * non salva più nulla.
 */
@Service
@Transactional
class ServizioReferentiOpt implements ReferentiOpt {

    private static final String SOLO_OPT_ATTIVA = "Il referente lo gestisce l'organizzazione stessa";

    private final AccountRepository accounts;
    private final ProfiloOptRepository profili;

    ServizioReferentiOpt(AccountRepository accounts, ProfiloOptRepository profili) {
        this.accounts = accounts;
        this.profili = profili;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ReferenteOpt> consulta(IdentitaAutenticata opt) {
        UUID id = idOpt(opt);
        verificaAttiva(accounts.findById(id).orElse(null));
        return profilo(id).referente();
    }

    @Override
    public ReferenteOpt aggiorna(IdentitaAutenticata opt, String nome, String cognome) {
        UUID id = idOpt(opt);
        ReferenteOpt referente = ReferenteOpt.da(nome, cognome);
        verificaAttiva(accounts.findByIdForUpdate(id).orElse(null));
        profilo(id).aggiornaReferente(referente);
        return referente;
    }

    private static UUID idOpt(IdentitaAutenticata opt) {
        ControlloAccesso.richiedi(opt != null && opt.accountId() != null && opt.ruolo() == RuoloUtente.OPT,
                SOLO_OPT_ATTIVA);
        return opt.accountId();
    }

    private static void verificaAttiva(AccountJpa account) {
        boolean attiva = account != null && account.haRuolo(RuoloUtente.OPT) && account.isAttivo();
        ControlloAccesso.richiedi(attiva, SOLO_OPT_ATTIVA);
    }

    private ProfiloOptJpa profilo(UUID id) {
        return profili.findById(id).orElseThrow(() -> new IllegalStateException("Profilo dell'OPT mancante"));
    }
}
