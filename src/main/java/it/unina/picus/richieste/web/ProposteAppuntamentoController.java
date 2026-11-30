package it.unina.picus.richieste.web;

import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import jakarta.servlet.http.HttpServletRequest;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.DatiProposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.PropostaAppuntamento;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping(value = "/api/richieste/{id}/proposte", produces = MediaType.APPLICATION_JSON_VALUE)
class ProposteAppuntamentoController {
    private static final Set<String> CAMPI = Set.of("modalita", "dataOra", "luogo", "link", "note");
    private final ProposteAppuntamentoApi proposte;
    private final ConfigurazioneJsonRichieste json;

    ProposteAppuntamentoController(ProposteAppuntamentoApi proposte, ConfigurazioneJsonRichieste json) {
        this.proposte = proposte;
        this.json = json;
    }

    @GetMapping
    List<PropostaAppuntamento> elenco(IdentitaAutenticata attore, @PathVariable UUID id) {
        return proposte.elenco(attore, id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<PropostaAppuntamento> proponi(IdentitaAutenticata attore, @PathVariable UUID id,
            HttpServletRequest richiesta) {
        proposte.verificaAccesso(attore, id);
        var proposta = proposte.proponi(attore, id, leggi(json.leggiFacoltativo(richiesta)));
        return ResponseEntity.created(URI.create("/api/richieste/" + id + "/proposte")).body(proposta);
    }

    @PostMapping("/{propostaId}/assenso")
    PropostaAppuntamento daiAssenso(IdentitaAutenticata attore, @PathVariable UUID id,
            @PathVariable UUID propostaId) {
        return proposte.daiAssenso(attore, id, propostaId);
    }

    private static DatiProposta leggi(CorpoJson corpo) {
        if (corpo == null || corpo.campi() == null || !CAMPI.containsAll(corpo.campi().keySet())) {
            throw new DatiRichiestaNonValidiException(Map.of("proposta", "Indica i soli campi della proposta"));
        }
        var valori = corpo.campi();
        Map<String, String> errori = new LinkedHashMap<>();
        Modalita modalita = null;
        if (valori.get("modalita") instanceof String testo) {
            try {
                modalita = Modalita.valueOf(testo);
            } catch (IllegalArgumentException ex) {
                errori.put("modalita", "Seleziona IN_PRESENZA o A_DISTANZA");
            }
        } else {
            errori.put("modalita", "Seleziona IN_PRESENZA o A_DISTANZA");
        }
        var dati = new DatiProposta(modalita, AccordoJson.dataOra(valori, errori),
                AccordoJson.testo(valori, "luogo", errori), AccordoJson.testo(valori, "link", errori),
                AccordoJson.testo(valori, "note", errori));
        if (!errori.isEmpty()) {
            throw new DatiRichiestaNonValidiException(errori);
        }
        return dati;
    }
}
