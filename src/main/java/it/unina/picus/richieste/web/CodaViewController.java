package it.unina.picus.richieste.web;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.catalogo.api.CatalogoApi.Comune;
import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.InvioRichiesteApi;
import it.unina.picus.richieste.api.InvioRichiesteApi.VoceCodaBanco;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.UtenzeApi.IdentitaAutenticata;
import it.unina.picus.utenze.api.UtenzeApi.RuoloUtente;

/** Proiezione di presentazione della coda, riservata al Banco. */
@RestController
class CodaViewController {
    private final InvioRichiesteApi richieste;
    private final NomiAccountApi utenze;
    private final ConsultazioneCatalogoApi catalogo;

    CodaViewController(InvioRichiesteApi richieste, NomiAccountApi utenze, ConsultazioneCatalogoApi catalogo) {
        this.richieste = richieste;
        this.utenze = utenze;
        this.catalogo = catalogo;
    }

    /**
     * Dati leggibili della coda senza estendere il DTO condiviso con gli erogatori.
     * Nomi delle OPT e dei comuni sono letti in blocco: il numero di query non cresce con la coda.
     */
    @GetMapping(value = "/banco/richieste/coda", produces = MediaType.APPLICATION_JSON_VALUE)
    List<RigaCoda> coda(IdentitaAutenticata attore) {
        ControlloAccesso.richiedi(attore.ruolo() == RuoloUtente.BANCO, "Coda riservata al Banco");
        List<VoceCodaBanco> voci = richieste.codaBancoConRiferimenti(attore);
        if (voci.isEmpty()) {
            return List.of();
        }
        Set<UUID> titolari = new HashSet<>();
        Set<String> codiciComuni = new HashSet<>();
        for (VoceCodaBanco voce : voci) {
            if (voce.titolareId() != null) {
                titolari.add(voce.titolareId());
            }
            if (voce.comuneCodice() != null) {
                codiciComuni.add(voce.comuneCodice());
            }
        }
        Map<UUID, String> nomi = utenze.nomiVisualizzati(titolari);
        Map<String, Comune> comuni = catalogo.cercaComuni(codiciComuni);
        return voci.stream().map(voce -> new RigaCoda(voce.richiesta(),
                nomi.getOrDefault(voce.titolareId(), "OPT non disponibile"),
                Optional.ofNullable(comuni.get(voce.comuneCodice())).map(Comune::nome).orElse(voce.comuneCodice())))
                .toList();
    }

    public record RigaCoda(RichiestaSintesi richiesta, String optRichiedente, String comune) {}
}
