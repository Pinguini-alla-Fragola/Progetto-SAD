package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.EnumSet;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Le proposte di appuntamento di una richiesta tra il Banco e l'erogatore assegnato: chi propone, giorno, ora,
 * modalità e assensi. Luogo e preferenze restano in PICUS.
 */
@Component
class StrumentoProposteAppuntamento extends StrumentoDiLettura {

    private final ProposteAppuntamentoApi proposte;
    private final Riferimenti riferimenti;

    StrumentoProposteAppuntamento(ProposteAppuntamentoApi proposte, Riferimenti riferimenti) {
        super("proposte_appuntamento", "Proposte di appuntamento",
                "Restituisce le proposte di appuntamento di una richiesta assegnata a te: la proposta corrente e le "
                        + "precedenti, chi le ha fatte (BANCO o EROGATORE), giorno, ora, modalità, se sono state "
                        + "accettate e cosa puoi fare ora (PROPONI, ASSENTI). Luogo e preferenze si leggono in PICUS.",
                SchemaArgomenti.oggetto().identificativo("richiesta", "Identificativo della richiesta.", true),
                EnumSet.of(RuoloUtente.OPT, RuoloUtente.OPERATORE));
        this.proposte = proposte;
        this.riferimenti = riferimenti;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo("richiesta");
        var trattativa = ProiezioniRichieste.trattativa(proposte.consulta(chiamata.identita(), id));
        return new ProposteDellaRichiesta(id, trattativa, riferimenti.pagina("/richieste/" + id));
    }

    /**
     * @param richiesta identificativo della richiesta
     * @param proposte proposte della richiesta
     * @param pagina pagina della richiesta in PICUS
     */
    record ProposteDellaRichiesta(UUID richiesta, ProiezioniRichieste.Trattativa proposte, String pagina) {
    }
}
