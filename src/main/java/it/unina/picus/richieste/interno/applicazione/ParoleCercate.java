package it.unina.picus.richieste.interno.applicazione;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.RichiesteApi.StatoRichiesta;
import it.unina.picus.richieste.interno.dominio.FiltroRichieste.Corrispondenze;
import it.unina.picus.shared.RicercaTestuale;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Traduce le parole cercate negli elenchi delle richieste negli identificativi che le tabelle delle richieste
 * conoscono: misure e stati per tutti gli elenchi, OPT e comuni solo per gli elenchi del Banco, che li mostrano.
 * I nomi vivono nel Catalogo e in Utenze, così la ricerca usa gli stessi indici dell'elenco senza filtro.
 */
final class ParoleCercate {
    /** Etichette degli stati scritte negli elenchi delle richieste: la ricerca libera trova anche queste. */
    private static final Map<StatoRichiesta, String> ETICHETTE_STATO = Map.of(
            StatoRichiesta.CREATA, "Creata", StatoRichiesta.PRESA_IN_CARICO, "Presa in carico",
            StatoRichiesta.IN_PROGRAMMAZIONE, "In programmazione", StatoRichiesta.CONFERMATA, "Confermata",
            StatoRichiesta.RIFIUTATA, "Rifiutata", StatoRichiesta.ANNULLATA, "Annullata");

    private final ConsultazioneCatalogoApi catalogo;
    private final NomiAccountApi nomiAccount;

    ParoleCercate(ConsultazioneCatalogoApi catalogo, NomiAccountApi nomiAccount) {
        this.catalogo = catalogo;
        this.nomiAccount = nomiAccount;
    }

    /**
     * Corrispondenze di ogni parola del testo. Dopo una parola senza corrispondenze le altre non servono: l'elenco è
     * comunque vuoto.
     *
     * @param testo testo cercato, vuoto per non filtrare
     * @param conOptEComuni se cercare anche nei nomi delle OPT e dei comuni, mostrati solo al Banco
     * @return corrispondenze nell'ordine delle parole
     */
    List<Corrispondenze> corrispondenze(String testo, boolean conOptEComuni) {
        List<Corrispondenze> parole = new ArrayList<>();
        for (String parola : RicercaTestuale.termini(testo)) {
            Corrispondenze corrispondenze = new Corrispondenze(catalogo.cercaMisurePerNome(parola),
                    conOptEComuni ? nomiAccount.cercaPerNome(parola, RuoloUtente.OPT) : Set.of(),
                    conOptEComuni ? catalogo.cercaComuniPerNome(parola) : Set.of(), statiPerEtichetta(parola));
            parole.add(corrispondenze);
            if (corrispondenze.nessuna()) {
                break;
            }
        }
        return parole;
    }

    /** Stati la cui etichetta, scritta nella riga dell'elenco, contiene la parola cercata. */
    private static Set<StatoRichiesta> statiPerEtichetta(String parola) {
        return ETICHETTE_STATO.entrySet().stream()
                .filter(voce -> RicercaTestuale.contieneParola(voce.getValue(), parola))
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }
}
