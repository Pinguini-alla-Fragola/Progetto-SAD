package it.unina.picus.catalogo.interno.applicazione;

import it.unina.picus.catalogo.api.CatalogoApi.AmbitoErogazione;
import it.unina.picus.catalogo.api.CatalogoApi.ErogatoreCompatibile;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.catalogo.api.RicercaErogatoriApi;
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
import java.util.NoSuchElementException;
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
        var misura = catalogo.cercaMisura(misuraId).orElseThrow(() -> new NoSuchElementException("Misura non trovata"));
        if (comuneCodice == null || comuneCodice.length() > LUNGHEZZA_MAX_CODICE_COMUNE
                || Testo.contieneCaratteriDiControllo(comuneCodice, Impaginazione.VIETATA)) {
            throw new NoSuchElementException("Comune non trovato");
        }
        String codiceCanonico = catalogo.cercaComune(comuneCodice)
                .orElseThrow(() -> new NoSuchElementException("Comune non trovato"))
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
                risultato.add(opzione(operatore, AmbitoErogazione.CENTRO_PICUS_A_DISTANZA));
            }
        }
        return List.copyOf(risultato);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean bloccaCompatibilita(long misuraId, String comune, UUID accountId, AmbitoErogazione ambito) {
        var misura = misure.bloccaInLettura(misuraId);
        if (misura.isEmpty() || !misura.get().attiva()) {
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
        return switch (ambito) {
            case STESSO_COMUNE -> codiceCanonico.equals(p.comuneCodice());
            case COMUNE_LIMITROFO -> offerta.bloccaAdiacenza(codiceCanonico, p.comuneCodice());
            case CENTRO_PICUS_A_DISTANZA -> p.centroPicus() && misura.get().erogabileADistanza();
        };
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean bloccaAbilitazioneADistanza(long misuraId) {
        return misure.bloccaInLettura(misuraId).filter(MisuraDiCatalogo::erogabileADistanza).isPresent();
    }

    private static void aggiungiLocale(List<ErogatoreCompatibile> risultato, ProfiloErogatore profilo,
            String comune, Set<String> limitrofi) {
        if (comune.equals(profilo.comuneCodice())) {
            risultato.add(opzione(profilo, AmbitoErogazione.STESSO_COMUNE));
        } else if (limitrofi.contains(profilo.comuneCodice())) {
            risultato.add(opzione(profilo, AmbitoErogazione.COMUNE_LIMITROFO));
        }
    }

    private static ErogatoreCompatibile opzione(ProfiloErogatore profilo, AmbitoErogazione ambito) {
        return new ErogatoreCompatibile(profilo.accountId(), profilo.nomeVisualizzato(),
                profilo.tipo(), profilo.comuneCodice(), ambito);
    }
}
