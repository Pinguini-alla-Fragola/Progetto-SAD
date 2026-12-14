package it.unina.picus.utenze.interno.applicazione;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.AccountAggiornato;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RiferimentiCatalogo.LuogoComune;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.interno.applicazione.Geocodificatore.IndirizzoTrovato;
import it.unina.picus.utenze.interno.applicazione.SceltaIndirizzi.SedeScelta;
import it.unina.picus.utenze.interno.dominio.DatiProfiloOpt;
import it.unina.picus.utenze.interno.dominio.IndirizzoSede;
import it.unina.picus.utenze.interno.dominio.ProfiloNonValidoException;
import it.unina.picus.utenze.interno.dominio.SedeOptNonValidaException;
import it.unina.picus.utenze.interno.persistenza.AccountJpa;
import it.unina.picus.utenze.interno.persistenza.AccountRepository;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptJpa;
import it.unina.picus.utenze.interno.persistenza.ProfiloOptRepository;

/**
 * Profilo dell'OPT. I suggerimenti passano dalla rete: si cercano fuori dalla transazione, così una risposta lenta
 * del servizio non tiene aperta una connessione al database. Il salvataggio non usa la rete: la sede arriva già con
 * le coordinate, in una scelta firmata dal server. Prende il lock dell'account, come la revoca e l'importazione CSV:
 * un'OPT revocata nel frattempo non salva più nulla e un cambio di comune concorrente rende la scelta non valida.
 */
@Service
class ServizioProfiliOpt implements ProfiliOpt {

    static final String SCELTA_NON_VALIDA = "Scegli di nuovo l'indirizzo dall'elenco";
    private static final String SOLO_OPT_ATTIVA = "Il profilo lo gestisce l'organizzazione stessa";

    private final AccountRepository accounts;
    private final ProfiloOptRepository profili;
    private final RiferimentiCatalogo catalogo;
    private final Geocodificatore geocodificatore;
    private final SceltaIndirizzi scelte;
    private final TransactionTemplate scrittura;
    private final TransactionTemplate lettura;
    private final ApplicationEventPublisher eventi;

    ServizioProfiliOpt(AccountRepository accounts, ProfiloOptRepository profili, RiferimentiCatalogo catalogo,
            Geocodificatore geocodificatore, SceltaIndirizzi scelte, PlatformTransactionManager transazioni,
            ApplicationEventPublisher eventi) {
        this.accounts = accounts;
        this.profili = profili;
        this.catalogo = catalogo;
        this.geocodificatore = geocodificatore;
        this.scelte = scelte;
        this.scrittura = new TransactionTemplate(transazioni);
        this.lettura = new TransactionTemplate(transazioni);
        this.lettura.setReadOnly(true);
        this.eventi = eventi;
    }

    @Override
    public ProfiloOpt consulta(IdentitaAutenticata opt) {
        UUID id = idOpt(opt);
        return lettura.execute(stato -> {
            verificaAttiva(accounts.findById(id).orElse(null));
            return vista(profilo(id));
        });
    }

    @Override
    public List<IndirizzoSuggerito> suggerisciIndirizzi(IdentitaAutenticata opt, String testo) {
        UUID id = idOpt(opt);
        String comuneCodice = lettura.execute(stato -> {
            verificaAttiva(accounts.findById(id).orElse(null));
            return profilo(id).getComuneCodice();
        });
        var cercato = IndirizzoSede.testoDiRicerca(testo);
        if (cercato.isEmpty()) {
            return List.of();
        }
        LuogoComune luogo = catalogo.luogoComune(comuneCodice).orElseThrow(() ->
                new SedeOptNonValidaException(IndirizzoSede.CAMPO, "Il comune del profilo non è più nel catalogo"));
        List<IndirizzoSuggerito> suggeriti = new ArrayList<>();
        for (IndirizzoTrovato trovato : geocodificatore.suggerisci(cercato.get(), luogo.nome())) {
            suggeriti.add(new IndirizzoSuggerito(trovato.indirizzo(), dettaglio(trovato, luogo.nome()),
                    scelta(id, comuneCodice, trovato)));
        }
        return List.copyOf(suggeriti);
    }

    @Override
    public ProfiloOpt aggiorna(IdentitaAutenticata opt, ModificaProfiloOpt modifica) {
        UUID id = idOpt(opt);
        DatiProfiloOpt dati = DatiProfiloOpt.da(modifica.nome(), modifica.cognome(), modifica.telefono());
        return scrittura.execute(stato -> {
            verificaAttiva(accounts.findByIdForUpdate(id).orElse(null));
            ProfiloOptJpa profilo = profilo(id);
            if (modifica.sede() != null) {
                // La scelta vale per il comune di quando è stata suggerita: se il Banco l'ha cambiato, va ripetuta.
                SedeScelta sede = scelte.verifica(modifica.sede(), id, profilo.getComuneCodice())
                        .orElseThrow(() -> new ProfiloNonValidoException(Map.of(IndirizzoSede.CAMPO, SCELTA_NON_VALIDA)));
                profilo.aggiornaSede(sede.indirizzo(), sede.punto().latitudine(), sede.punto().longitudine());
            }
            profilo.aggiornaDati(dati);
            eventi.publishEvent(new AccountAggiornato(id));
            return vista(profilo);
        });
    }

    /** @return la scelta firmata, oppure {@code null} se l'indirizzo non ha il civico o non è ammesso come sede */
    private String scelta(UUID opt, String comuneCodice, IndirizzoTrovato trovato) {
        if (trovato.civico() == null) {
            return null;
        }
        try {
            String indirizzo = IndirizzoSede.normalizza(trovato.indirizzo());
            return scelte.firma(opt, comuneCodice, indirizzo, trovato.punto());
        } catch (SedeOptNonValidaException e) {
            return null;
        }
    }

    /** CAP e comune, poi il quartiere: "80134 Napoli · Montecalvario". */
    private static String dettaglio(IndirizzoTrovato trovato, String comune) {
        String luogo = trovato.cap() == null ? comune : trovato.cap() + " " + comune;
        return trovato.zona() == null || trovato.zona().equalsIgnoreCase(comune) ? luogo : luogo + " · " + trovato.zona();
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

    private static ProfiloOpt vista(ProfiloOptJpa profilo) {
        return new ProfiloOpt(profilo.getSedeIndirizzo(), profilo.referente().orElse(null));
    }
}
