package it.unina.picus.utenze.web;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.interno.applicazione.CompletamentoAnagraficaOperatori;
import it.unina.picus.utenze.interno.applicazione.CompletamentoAnagraficaOperatori.RichiestaAnagrafica;
import it.unina.picus.utenze.interno.dominio.CampoOperatore;
import it.unina.picus.utenze.interno.dominio.LuogoNascita;

/** Catalogo dei luoghi di nascita e completamento dell'anagrafica degli Operatori esistenti, per il Banco. */
@RestController
@RequestMapping(produces = MediaType.APPLICATION_JSON_VALUE)
class AnagraficaOperatoriController {

    /**
     * Dati di nascita di un Operatore già creato, con i nomi dei campi del modulo di creazione.
     *
     * @param nome nome, per il confronto con il codice fiscale
     * @param cognome cognome, per il confronto con il codice fiscale
     * @param dataNascita data di nascita, nel formato {@code AAAA-MM-GG}
     * @param luogoNascitaCodice codice catastale del luogo, dal catalogo
     * @param sesso sesso anagrafico, {@code M} o {@code F}; serve solo al controllo e non si salva
     */
    @JsonRigoroso(campo = "anagrafica", messaggio = "Sono ammessi solo i campi del modulo")
    public record AnagraficaJson(
            @FormatoJson(MESSAGGIO_TESTO) String nome,
            @FormatoJson(MESSAGGIO_TESTO) String cognome,
            @FormatoJson(MESSAGGIO_TESTO) String dataNascita,
            @FormatoJson(value = MESSAGGIO_TESTO, campo = CampoOperatore.LUOGO_NASCITA) String luogoNascitaCodice,
            @FormatoJson(MESSAGGIO_TESTO) String sesso) {

        static final String MESSAGGIO_TESTO = "Il campo deve contenere un testo";

        RichiestaAnagrafica richiesta() {
            return new RichiestaAnagrafica(nome, cognome, dataNascita, luogoNascitaCodice, sesso);
        }
    }

    /** Luogo del catalogo, come lo mostra il selettore. */
    public record LuogoNascitaJson(String codice, String denominazione, boolean estero) {

        static LuogoNascitaJson da(LuogoNascita luogo) {
            return new LuogoNascitaJson(luogo.codice(), luogo.denominazione(), luogo.estero());
        }
    }

    private final CompletamentoAnagraficaOperatori anagrafica;

    AnagraficaOperatoriController(CompletamentoAnagraficaOperatori anagrafica) {
        this.anagrafica = anagrafica;
    }

    /** Cerca per nome tra comuni, anche soppressi, e Stati esteri. */
    @GetMapping("/api/utenze/luoghi-nascita")
    List<LuogoNascitaJson> cerca(IdentitaAutenticata attore, @RequestParam(name = "q", defaultValue = "") String testo) {
        return anagrafica.cercaLuoghi(attore, testo).stream().map(LuogoNascitaJson::da).toList();
    }

    /** Completa data e luogo di nascita di un profilo storico, dopo il controllo con il codice fiscale. */
    @PutMapping(value = "/api/utenze/operatori/{id}/anagrafica", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void completa(IdentitaAutenticata attore, @PathVariable UUID id, @RequestBody AnagraficaJson corpo) {
        anagrafica.completa(attore, id, corpo.richiesta());
    }
}
