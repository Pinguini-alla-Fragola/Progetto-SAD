package it.unina.picus.catalogo.interno.applicazione;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.CatalogoApi.Misura;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.utenze.api.RiferimentiCatalogo;

/**
 * Fornisce a Utenze la verifica di comuni e misure e i comuni da mostrare nelle sue pagine. Usa solo la consultazione del catalogo: il servizio di
 * ricerca degli erogatori dipende da {@code UtenzeApi} e qui creerebbe un ciclo tra i bean.
 */
@Component
class VerificaRiferimentiCatalogo implements RiferimentiCatalogo {

    private final ConsultazioneCatalogoApi catalogo;

    VerificaRiferimentiCatalogo(ConsultazioneCatalogoApi catalogo) {
        this.catalogo = catalogo;
    }

    @Override
    public boolean comuneEsiste(String codice) {
        return catalogo.cercaComune(codice).isPresent();
    }

    @Override
    public Optional<String> codiceComuneCanonico(String codice) {
        return catalogo.cercaComune(codice).map(Comune::codice);
    }

    /** {@code cercaMisura} trova anche le misure disattivate, che restano per lo storico: conta solo se è attiva. */
    @Override
    public boolean misuraAttiva(long misuraId) {
        return catalogo.cercaMisura(misuraId).filter(Misura::attiva).isPresent();
    }

    @Override
    public Optional<LuogoComune> luogoComune(String codice) {
        return catalogo.cercaComune(codice).map(comune -> new LuogoComune(comune.nome(), comune.provincia()));
    }

    @Override
    public List<ComuneSelezionabile> comuniSelezionabili() {
        return catalogo.elencoComuni().stream()
                .map(comune -> new ComuneSelezionabile(comune.codice(), comune.nome(),
                        comune.descrizioneTerritoriale(), comune.etichettaCompleta()))
                .toList();
    }

    @Override
    public Map<String, String> nomiComuni(Collection<String> codici) {
        return catalogo.cercaComuni(codici).values().stream()
                .collect(Collectors.toMap(Comune::codice, Comune::nome, (primo, secondo) -> primo));
    }

    @Override
    public Map<String, String> codiciIstatComuni(Collection<String> codici) {
        return catalogo.cercaComuni(codici).values().stream()
                .filter(comune -> comune.codiceIstat() != null)
                .collect(Collectors.toUnmodifiableMap(Comune::codice, Comune::codiceIstat));
    }

    @Override
    public Set<String> cercaComuniPerNome(String parola) {
        return catalogo.cercaComuniPerNome(parola);
    }

    @Override
    public Optional<String> etichettaComune(String codice) {
        return catalogo.cercaComune(codice).map(Comune::etichettaCompleta);
    }
}
