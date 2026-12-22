package it.unina.picus.richieste.web;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.richieste.api.ConsultazioneContattiApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.RichiesteApi.AmbitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.shared.ControlloAccesso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.NomiAccountApi;
import it.unina.picus.utenze.api.RuoloUtente;

/** Proiezione di presentazione dello storico dei contatti, riservata al Banco. */
@RestController
class StoricoContattiController {
    private final ConsultazioneRichiesteApi richieste;
    private final ConsultazioneContattiApi contatti;
    private final NomiAccountApi utenze;

    StoricoContattiController(ConsultazioneRichiesteApi richieste, ConsultazioneContattiApi contatti,
            NomiAccountApi utenze) {
        this.richieste = richieste;
        this.contatti = contatti;
        this.utenze = utenze;
    }

    /**
     * Storico leggibile dei contatti, con i nomi letti in blocco: il DTO condiviso con gli erogatori resta senza nomi.
     *
     * @param attore identità verificata del Banco
     * @param richiestaId identificativo della richiesta
     * @return misura richiesta e contatti in ordine di invio
     */
    @GetMapping(value = "/banco/richieste/{richiestaId}/storico-contatti", produces = MediaType.APPLICATION_JSON_VALUE)
    StoricoContatti storico(IdentitaAutenticata attore, @PathVariable UUID richiestaId) {
        ControlloAccesso.richiedi(attore.ruolo() == RuoloUtente.BANCO, "Storico riservato al Banco");
        var richiesta = richieste.consultaRichiesta(attore, richiestaId).richiesta();
        var elenco = contatti.elencoContatti(attore, richiestaId);
        var erogatori = elenco.stream().map(ContattoDisponibilita::erogatoreId).collect(Collectors.toSet());
        Map<UUID, String> nomi = erogatori.isEmpty() ? Map.of() : utenze.nomiVisualizzati(erogatori);
        return new StoricoContatti(richiesta.nomeMisura(), elenco.stream().map(contatto -> new VoceContatto(
                nomi.getOrDefault(contatto.erogatoreId(), StoricoContattiVista.EROGATORE_NON_RISOLTO),
                contatto.ambito(), contatto.esito(), contatto.inviatoIl())).toList());
    }

    /**
     * Storico dei contatti di una richiesta.
     *
     * @param nomeMisura misura richiesta
     * @param contatti contatti in ordine di invio
     */
    public record StoricoContatti(String nomeMisura, List<VoceContatto> contatti) {}

    /**
     * Un contatto con il nome di chi è stato interpellato.
     *
     * @param erogatore nome visualizzato dell'erogatore
     * @param ambito opzione per cui è stato interpellato
     * @param esito esito del contatto
     * @param inviatoIl istante dell'invio, per dire da quanto aspetta un contatto in attesa
     */
    public record VoceContatto(String erogatore, AmbitoContatto ambito, EsitoContatto esito, Instant inviatoIl) {}
}
