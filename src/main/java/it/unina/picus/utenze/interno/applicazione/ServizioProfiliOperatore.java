package it.unina.picus.utenze.interno.applicazione;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.dominio.ComuniDiLavoro;
import it.unina.picus.utenze.interno.dominio.NomeOperatore;
import it.unina.picus.utenze.interno.dominio.ProfiloNonValidoException;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.OperatoreComuneJpa;
import it.unina.picus.utenze.interno.persistenza.OperatoreComuneRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOperatoreRepository;

/**
 * Profilo dell'operatore. L'identificativo viene sempre dalla sessione; il salvataggio prende il lock dell'account,
 * come la revoca e come il controllo di compatibilità che il coordinamento ripete sotto lock prima di creare un
 * contatto e prima di assegnare la richiesta: un operatore revocato nel frattempo non salva più nulla, e contatto e
 * assegnazione non vedono i comuni a metà di un cambio.
 */
@Service
@Transactional
class ServizioProfiliOperatore implements ProfiliOperatore {

    private static final String SOLO_OPERATORE_ATTIVO = "Il profilo lo gestisce l'operatore stesso";

    private final AccountRepository accounts;
    private final ProfiloOperatoreRepository profili;
    private final OperatoreComuneRepository comuni;
    private final RiferimentiCatalogo catalogo;
    private final ApplicationEventPublisher eventi;

    ServizioProfiliOperatore(AccountRepository accounts, ProfiloOperatoreRepository profili,
            OperatoreComuneRepository comuni, RiferimentiCatalogo catalogo, ApplicationEventPublisher eventi) {
        this.accounts = accounts;
        this.profili = profili;
        this.comuni = comuni;
        this.catalogo = catalogo;
        this.eventi = eventi;
    }

    @Override
    @Transactional(readOnly = true)
    public ProfiloOperatore consulta(IdentitaAutenticata operatore) {
        AccountJpa account = attivo(accounts.findById(idOperatore(operatore)).orElse(null));
        var profilo = profili.findById(account.getId());
        NomeOperatore nome = profilo.map(p -> p.nome(account.getNome()))
                .orElseGet(() -> NomeOperatore.dividi(account.getNome()));
        return vista(account, nome, profilo.map(ProfiloOperatoreJpa::getComuneCodice).orElse(null),
                salvati(account.getId()));
    }

    @Override
    public ProfiloOperatore aggiorna(IdentitaAutenticata operatore, String nome, String cognome,
            List<String> nuoviComuni) {
        UUID id = idOperatore(operatore);
        NomeOperatore nuovo = NomeOperatore.da(nome, cognome);
        AccountJpa account = attivo(accounts.findByIdForUpdate(id).orElse(null));
        var profilo = profili.findById(id);
        String comuneBanco = profilo.map(ProfiloOperatoreJpa::getComuneCodice).orElse(null);
        List<String> codici = salvati(id);
        if (nuoviComuni != null) {
            if (comuneBanco == null) {
                throw new ProfiloNonValidoException(Map.of(ComuniDiLavoro.CAMPO,
                        "Il Banco non ha ancora indicato il tuo comune"));
            }
            codici = ComuniDiLavoro.da(nuoviComuni, comuneBanco, catalogo::codiceComuneCanonico).codici();
            sostituisci(id, codici);
        }
        profilo.ifPresent(p -> p.rinomina(nuovo));
        account.rinomina(nuovo.nomeVisualizzato());
        eventi.publishEvent(new AccountAggiornato(id));
        return vista(account, nuovo, comuneBanco, codici);
    }

    /** Toglie i comuni non più indicati e aggiunge i nuovi; quelli che restano non si toccano. */
    private void sostituisci(UUID id, List<String> codici) {
        var attuali = comuni.diOperatori(Set.of(id));
        comuni.deleteAll(attuali.stream().filter(c -> !codici.contains(c.getComuneCodice())).toList());
        Set<String> presenti = new HashSet<>(attuali.stream().map(OperatoreComuneJpa::getComuneCodice).toList());
        comuni.saveAll(codici.stream().filter(codice -> !presenti.contains(codice))
                .map(codice -> new OperatoreComuneJpa(id, codice)).toList());
    }

    private List<String> salvati(UUID id) {
        return comuni.diOperatori(Set.of(id)).stream().map(OperatoreComuneJpa::getComuneCodice).toList();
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

    private ProfiloOperatore vista(AccountJpa account, NomeOperatore nome, String comuneBanco, List<String> altri) {
        var codici = new ArrayList<>(altri);
        if (comuneBanco != null) {
            codici.add(comuneBanco);
        }
        Map<String, String> nomi = codici.isEmpty() ? Map.of() : catalogo.nomiComuni(codici);
        Collator ordine = Collator.getInstance(Locale.ITALIAN);
        var altriComuni = altri.stream().filter(codice -> !codice.equals(comuneBanco)).map(codice -> comune(codice, nomi))
                .sorted(Comparator.comparing(Comune::nome, ordine)).toList();
        return new ProfiloOperatore(nome.nome(), nome.cognome(), account.getEmail(),
                comuneBanco == null ? null : comune(comuneBanco, nomi), altriComuni);
    }

    private static Comune comune(String codice, Map<String, String> nomi) {
        return new Comune(codice, nomi.getOrDefault(codice, codice));
    }
}
