package it.unina.picus.utenze.interno.applicazione;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import it.unina.picus.shared.Pagina;
import it.unina.picus.utenze.api.RiferimentiCatalogo;
import it.unina.picus.utenze.api.RuoloUtente;
import it.unina.picus.utenze.api.UtenzeApi.StatoUtenza;
import it.unina.picus.utenze.interno.applicazione.AmministrazioneUtenze.AccountAmministrativo;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa.FiltroAccount;
import it.unina.picus.utenze.interno.persistenza.ElencoAccountJpa.RigaAccount;

/** Legge l'elenco degli account del Banco una pagina alla volta; il nome del comune si cerca nel Catalogo. */
@Service
@Transactional(readOnly = true)
class ServizioElencoAccountBanco implements ElencoAccountBanco {

    /** Gli account del Banco non compaiono nell'elenco. */
    private static final Set<RuoloUtente> RUOLI_ELENCATI = EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE);

    private final ElencoAccountJpa elenco;
    private final RiferimentiCatalogo catalogo;

    ServizioElencoAccountBanco(ElencoAccountJpa elenco, RiferimentiCatalogo catalogo) {
        this.elenco = elenco;
        this.catalogo = catalogo;
    }

    @Override
    public Pagina<AccountAmministrativo> cerca(RicercaAccount ricerca) {
        Set<RuoloUtente> ruoli = ricerca.ruolo() == null ? RUOLI_ELENCATI : Set.of(ricerca.ruolo());
        FiltroAccount filtro = new FiltroAccount(ruoli, ricerca.stato(), ricerca.testo(),
                ricerca.testo().isEmpty() ? Set.of() : catalogo.cercaComuniPerNome(ricerca.testo()));
        return Pagina.letta(elenco.cerca(filtro, ricerca.pagina()), ricerca.pagina(), () -> elenco.conta(filtro))
                .map(ServizioElencoAccountBanco::account);
    }

    @Override
    public Map<StatoUtenza, Long> contaPerStato() {
        return Map.copyOf(elenco.contaPerStato(RUOLI_ELENCATI));
    }

    private static AccountAmministrativo account(RigaAccount riga) {
        return new AccountAmministrativo(riga.id(), riga.nome(), riga.email(), riga.riferimento(),
                riga.comuneCodice(), riga.ruolo(), riga.stato());
    }
}
