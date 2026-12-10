package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.catalogo.api.CatalogoApi.ErogatoreCompatibile;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.RicercaErogatoriApi;
import it.unina.picus.catalogo.api.RiferimentoCatalogoNonTrovatoException;
import it.unina.picus.catalogo.interno.dominio.MisuraDiCatalogo;
import it.unina.picus.catalogo.interno.dominio.MisuraRepository;
import it.unina.picus.catalogo.interno.dominio.OffertaTerritoriale;
import it.unina.picus.shared.Testo;
import it.unina.picus.shared.Testo.Impaginazione;
import it.unina.picus.utenze.api.UtenzeApi;
import it.unina.picus.utenze.api.UtenzeApi.ProfiloErogatore;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Combina offerta OPT e profili personali attraverso i confini pubblici dei moduli. */
@Service
@Transactional(readOnly = true)
public class ServizioRicercaErogatori implements RicercaErogatoriApi {

    /** Come la colonna {@code codice} di {@code catalogo_comuni}: un codice più lungo non può esistere. */
    private static final int LUNGHEZZA_MAX_CODICE_COMUNE = 50;

    private final ConsultazioneCatalogoApi catalogo;
    private final OffertaTerritoriale offerta;
    private final MisuraRepository misure;
    private final UtenzeApi utenze;

    public ServizioRicercaErogatori(ConsultazioneCatalogoApi catalogo, OffertaTerritoriale offerta,
            MisuraRepository misure, UtenzeApi utenze) {
        this.catalogo = catalogo;
        this.offerta = offerta;
        this.misure = misure;
        this.utenze = utenze;
    }

    @Override
    public List<ErogatoreCompatibile> cercaErogatoriCompatibili(long misuraId, String comuneCodice) {
        var misura = catalogo.cercaMisura(misuraId)
                .orElseThrow(() -> new RiferimentoCatalogoNonTrovatoException("Misura non trovata"));
        if (comuneCodice == null || comuneCodice.length() > LUNGHEZZA_MAX_CODICE_COMUNE
                || Testo.contieneCaratteriDiControllo(comuneCodice, Impaginazione.VIETATA)) {
            throw new RiferimentoCatalogoNonTrovatoException("Comune non trovato");
        }
        String codiceCanonico = catalogo.cercaComune(comuneCodice)
                .orElseThrow(() -> new RiferimentoCatalogoNonTrovatoException("Comune non trovato"))
                .codice();
        Set<String> limitrofi = Set.copyOf(offerta.comuniLimitrofi(codiceCanonico));
        Set<String> territorio = new HashSet<>(limitrofi);
        territorio.add(codiceCanonico);
        boolean aDistanza = misura.dati().erogabileADistanza();
        List<ErogatoreCompatibile> risultato = new ArrayList<>();
        var optConOfferta = Set.copyOf(offerta.optAttivePerMisura(misuraId));
        for (var opt : utenze.elencoOptAttiveNeiComuni(optConOfferta, territorio)) {
            aggiungiLocale(risultato, opt, codiceCanonico, limitrofi);
        }
        for (var operatore : utenze.elencoOperatoriAttiviPerMisura(misuraId, territorio, aDistanza)) {
            aggiungiLocale(risultato, operatore, codiceCanonico, limitrofi);
            if (operatore.centroPicus() && aDistanza) {
                risultato.add(new ErogatoreCompatibile(operatore.accountId(), operatore.nomeVisualizzato(),
                        operatore.tipo(), operatore.comuneCodice(), AmbitoErogazione.CENTRO_PICUS_A_DISTANZA));
            }
        }
        return List.copyOf(risultato);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean bloccaCompatibilita(long misuraId, String comune, UUID accountId, AmbitoErogazione ambito) {
        // Come la ricerca, una misura disattivata non ferma le pratiche già aperte (Q-20): conta solo che esista.
        var misura = misure.bloccaInLettura(misuraId);
        if (misura.isEmpty()) {
            return false;
        }
        var profilo = utenze.bloccaProfiloPerMisura(accountId, misuraId);
        if (profilo.isEmpty()) {
            return false;
        }
        var p = profilo.get();
        if (p.tipo() == UtenzeApi.TipoErogatore.OPT && !offerta.bloccaOfferta(accountId, misuraId)) {
            return false;
        }
        String codiceCanonico = catalogo.cercaComune(comune).map(it.unina.picus.catalogo.api.CatalogoApi.Comune::codice)
                .orElse(comune);
        var comuni = p.comuni();
        return switch (ambito) {
            case STESSO_COMUNE -> comuni.contains(codiceCanonico);
            // Stessa precedenza della ricerca: chi lavora anche nel comune della pratica è un'opzione dello stesso comune.
            case COMUNE_LIMITROFO -> !comuni.contains(codiceCanonico)
                    && comuni.stream().anyMatch(c -> offerta.bloccaAdiacenza(codiceCanonico, c));
            case CENTRO_PICUS_A_DISTANZA -> p.centroPicus() && misura.get().erogabileADistanza();
        };
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean bloccaAbilitazioneADistanza(long misuraId) {
        return misure.bloccaInLettura(misuraId).filter(MisuraDiCatalogo::erogabileADistanza).isPresent();
    }

    /**
     * Un erogatore compare una volta sola anche se lavora in più comuni del territorio: è nello stesso comune se
     * lavora anche in quello della richiesta, altrimenti nel primo suo comune confinante, a partire da quello scelto
     * dal Banco. Gli altri suoi comuni del territorio servono alla mappa.
     */
    private static void aggiungiLocale(List<ErogatoreCompatibile> risultato, ProfiloErogatore profilo,
            String comune, Set<String> limitrofi) {
        var nelTerritorio = profilo.comuni().stream()
                .filter(codice -> codice.equals(comune) || limitrofi.contains(codice)).toList();
        if (nelTerritorio.isEmpty()) {
            return;
        }
        boolean stessoComune = nelTerritorio.contains(comune);
        String principale = stessoComune ? comune : nelTerritorio.getFirst();
        var altri = nelTerritorio.stream().filter(codice -> !codice.equals(principale)).toList();
        risultato.add(new ErogatoreCompatibile(profilo.accountId(), profilo.nomeVisualizzato(), profilo.tipo(),
                principale, stessoComune ? AmbitoErogazione.STESSO_COMUNE : AmbitoErogazione.COMUNE_LIMITROFO, altri));
    }
}
