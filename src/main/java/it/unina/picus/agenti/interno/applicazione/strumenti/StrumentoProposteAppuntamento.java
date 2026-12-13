package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.utenze.api.IdentitaAutenticata;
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
        Trattativa trattativa = trattativa(proposte.consulta(chiamata.identita(), id));
        return new ProposteDellaRichiesta(id, trattativa, riferimenti.pagina("/richieste/" + id));
    }

    /**
     * @param proposte API delle proposte
     * @param attore chi chiama
     * @param richiestaId richiesta
     * @return le proposte, oppure {@code null} se l'account non le può vedere
     */
    static Trattativa proposteVisibili(ProposteAppuntamentoApi proposte, IdentitaAutenticata attore,
            UUID richiestaId) {
        try {
            return trattativa(proposte.consulta(attore, richiestaId));
        } catch (SecurityException | NoSuchElementException e) {
            return null;
        }
    }

    private static Trattativa trattativa(ProposteAppuntamentoApi.Trattativa letta) {
        List<VoceProposta> voci = letta.proposte().stream().map(proposta -> new VoceProposta(proposta.numero(),
                proposta.autore().name(), proposta.modalita().name(), Riferimenti.roma(proposta.dataOra()),
                proposta.stato().name(), Riferimenti.roma(proposta.propostaIl()),
                Riferimenti.roma(proposta.accettataIl()))).toList();
        return new Trattativa(letta.parte() == null ? null : letta.parte().name(), letta.aperta(),
                letta.modalita() == null ? null : letta.modalita().name(), voci,
                letta.azioni().stream().map(Enum::name).sorted().toList());
    }

    /**
     * @param richiesta identificativo della richiesta
     * @param proposte proposte della richiesta
     * @param pagina pagina della richiesta in PICUS
     */
    record ProposteDellaRichiesta(UUID richiesta, Trattativa proposte, String pagina) {
    }

    /**
     * @param parte chi sei nello scambio: {@code BANCO} o {@code EROGATORE}
     * @param aperta se si possono ancora fare proposte
     * @param modalita modalità dell'appuntamento
     * @param proposte proposte, dalla prima
     * @param azioni cosa puoi fare ora in PICUS
     */
    record Trattativa(String parte, boolean aperta, String modalita, List<VoceProposta> proposte,
            List<String> azioni) {
    }

    /**
     * @param numero numero della proposta
     * @param autore chi l'ha fatta: {@code BANCO} o {@code EROGATORE}
     * @param modalita {@code IN_PRESENZA} o {@code A_DISTANZA}
     * @param dataOra giorno e ora proposti, a Roma
     * @param stato {@code IN_ATTESA}, {@code ACCETTATA} o {@code SUPERATA}
     * @param propostaIl quando è stata fatta, a Roma
     * @param accettataIl quando è stata accettata, a Roma
     */
    record VoceProposta(int numero, String autore, String modalita, OffsetDateTime dataOra, String stato,
            OffsetDateTime propostaIl, OffsetDateTime accettataIl) {
    }
}
