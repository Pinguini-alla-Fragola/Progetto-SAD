package it.unina.picus.agenti.web;

import java.time.Instant;
import java.util.List;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import it.unina.picus.agenti.interno.applicazione.ServizioCollegamenti;
import it.unina.picus.agenti.interno.dominio.Ambito;
import it.unina.picus.agenti.interno.dominio.Collegamento;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/** Gli assistenti collegati all'account: ognuno vede solo i propri e li può scollegare quando vuole. */
@RestController
@RequestMapping(value = "/api/assistenti/collegamenti", produces = MediaType.APPLICATION_JSON_VALUE)
class CollegamentiAssistentiController {

    private final ServizioCollegamenti collegamenti;

    CollegamentiAssistentiController(ServizioCollegamenti collegamenti) {
        this.collegamenti = collegamenti;
    }

    @GetMapping
    List<CollegamentoJson> miei(IdentitaAutenticata attore) {
        return collegamenti.miei(attore).stream().map(CollegamentoJson::da).toList();
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> scollega(@PathVariable String id, IdentitaAutenticata attore) {
        collegamenti.scollega(attore, id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Un assistente collegato.
     *
     * @param id identificativo del collegamento
     * @param nome nome che l'assistente dichiara
     * @param dominio dominio del documento che lo descrive
     * @param permessi permessi concessi
     * @param azioni se può preparare azioni
     * @param collegatoIl istante del consenso
     * @param ultimoUsoIl ultima chiamata, al minuto; {@code null} se non ha ancora chiamato
     * @param scadeIl scadenza se non lo usa più
     */
    record CollegamentoJson(String id, String nome, String dominio, List<String> permessi, boolean azioni,
            Instant collegatoIl, Instant ultimoUsoIl, Instant scadeIl) {

        static CollegamentoJson da(Collegamento collegamento) {
            return new CollegamentoJson(collegamento.id(), collegamento.clientNome(), collegamento.clientHost(),
                    collegamento.ambiti().stream().sorted().map(Ambito::descrizione).toList(),
                    collegamento.ambiti().contains(Ambito.AZIONI), collegamento.creatoIl(), collegamento.ultimoUsoIl(), collegamento.scadeIl());
        }
    }
}
