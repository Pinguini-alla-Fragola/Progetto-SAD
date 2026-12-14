package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoNonEseguibileException;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi.Comando;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi.ComandiPratica;
import it.unina.picus.richieste.api.RichiesteApi.AzioneRichiesta;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/** Il Banco prende in carico una richiesta appena inviata, come con il pulsante della pagina della richiesta. */
@Component
class StrumentoPrendiInCarico extends StrumentoDiAzione {

    private static final String RICHIESTA = "richiesta";

    private final ConsultazioneRichiesteApi richieste;
    private final CoordinamentoRichiesteApi coordinamento;
    private final Riferimenti riferimenti;

    StrumentoPrendiInCarico(ConsultazioneRichiesteApi richieste, CoordinamentoRichiesteApi coordinamento,
            PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        super(TipoAzione.PRENDI_IN_CARICO, "Prendere in carico una richiesta",
                "Prepara la presa in carico di una richiesta appena inviata da una OPT (stato CREATA), come il "
                        + "pulsante «Prendi in carico» della pagina della richiesta.",
                SchemaArgomenti.oggetto().identificativo(RICHIESTA, "Identificativo della richiesta.", true),
                Set.of(RuoloUtente.BANCO), preparazione, riferimenti);
        this.richieste = richieste;
        this.coordinamento = coordinamento;
        this.riferimenti = riferimenti;
    }

    @Override
    Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo(RICHIESTA);
        ComandiPratica comandi = coordinamento.comandi(chiamata.identita(), id);
        Comando presa = comandi.azioni().stream().filter(c -> c.azione() == AzioneRichiesta.PRENDI_IN_CARICO)
                .findFirst().orElseThrow(() -> new StrumentoNonEseguibileException(
                        "La richiesta non si può prendere in carico: è «" + comandi.etichettaStato() + "».", 409));
        if (presa.motivoBlocco() != null) {
            throw new StrumentoNonEseguibileException("La richiesta non si può ancora prendere in carico: "
                    + presa.motivoBlocco(), 409);
        }
        RichiestaDettaglio dettaglio = richieste.consultaRichiesta(chiamata.identita(), id);
        return new Preparazione(Map.of(RICHIESTA, id.toString()), "Presa in carico della richiesta «"
                + dettaglio.richiesta().nomeMisura() + "» a " + riferimenti.comune(dettaglio.comuneCodice()) + ".");
    }

    @Override
    public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
        UUID id = id(azione, RICHIESTA);
        RichiestaDettaglio dettaglio = richieste.consultaRichiesta(attore, id);
        return new DescrizioneAzione("Prendere in carico la richiesta?", List.of(
                new Dato("Misura", dettaglio.richiesta().nomeMisura()),
                new Dato("Comune", riferimenti.comune(dettaglio.comuneCodice())),
                new Dato("Stato", dettaglio.richiesta().etichettaStato()),
                new Dato("Inviata il", dataOra(dettaglio.richiesta().inviataIl()))),
                "/richieste/" + id, "Apri la richiesta", List.of(),
                "La richiesta passa a «Presa in carico», come con il pulsante della sua pagina.");
    }

    @Override
    public Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        coordinamento.prendiInCarico(attore, id(azione, RICHIESTA));
        return Esito.eseguita("Richiesta presa in carico.");
    }
}
