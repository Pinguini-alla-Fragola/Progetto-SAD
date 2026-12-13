package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoNonEseguibileException;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.AzioneTrattativa;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Parte;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Proposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.StatoProposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Il Banco o l'erogatore assegnato danno l'assenso alla proposta di appuntamento corrente dell'altra parte, come con
 * il pulsante della pagina della richiesta. Si salva il numero della proposta: se nel frattempo ne arriva un'altra,
 * l'assenso non passa a quella nuova.
 */
@Component
class StrumentoDaiAssenso extends StrumentoDiAzione {

    private static final String RICHIESTA = "richiesta";
    private static final String NUMERO = "numero";

    private final ProposteAppuntamentoApi proposte;

    StrumentoDaiAssenso(ProposteAppuntamentoApi proposte, PreparazioneAzioni preparazione, Riferimenti riferimenti) {
        super(TipoAzione.DAI_ASSENSO, "Dare l'assenso a una proposta di appuntamento",
                "Prepara l'assenso alla proposta di appuntamento corrente dell'altra parte (vedi "
                        + "proposte_appuntamento: serve l'azione ASSENTI). L'assenso non conferma l'appuntamento: "
                        + "l'accordo lo conferma il Banco.",
                SchemaArgomenti.oggetto().identificativo(RICHIESTA, "Identificativo della richiesta.", true),
                EnumSet.of(RuoloUtente.BANCO, RuoloUtente.OPT, RuoloUtente.OPERATORE), preparazione, riferimenti);
        this.proposte = proposte;
    }

    @Override
    Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo(RICHIESTA);
        Trattativa trattativa = proposte.consulta(chiamata.identita(), id);
        if (!trattativa.azioni().contains(AzioneTrattativa.ASSENTI)) {
            throw new StrumentoNonEseguibileException("Non c'è una proposta dell'altra parte a cui dare l'assenso.",
                    409);
        }
        Proposta corrente = corrente(trattativa).orElseThrow(() -> new StrumentoNonEseguibileException(
                "Non c'è una proposta dell'altra parte a cui dare l'assenso.", 409));
        return new Preparazione(Map.of(RICHIESTA, id.toString(), NUMERO, String.valueOf(corrente.numero())),
                "Assenso alla proposta n. " + corrente.numero() + " (" + modalita(corrente.modalita()) + ", "
                        + dataOra(corrente.dataOra()) + ").");
    }

    @Override
    public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
        UUID id = id(azione, RICHIESTA);
        int numero = Integer.parseInt(azione.parametro(NUMERO));
        Proposta proposta = proposte.consulta(attore, id).proposte().stream().filter(p -> p.numero() == numero)
                .findFirst().orElseThrow(NoSuchElementException::new);
        List<Dato> dati = new ArrayList<>();
        dati.add(new Dato("Proposta", "n. " + numero + (proposta.autore() == Parte.BANCO ? ", del Banco"
                : ", dell'erogatore")));
        dati.add(new Dato("Giorno e ora", dataOra(proposta.dataOra())));
        dati.add(new Dato("Modalità", modalita(proposta.modalita())));
        if (proposta.luogo() != null) {
            dati.add(new Dato("Luogo", proposta.luogo()));
        }
        if (proposta.preferenze() != null) {
            dati.add(new Dato("Preferenze", proposta.preferenze()));
        }
        if (proposta.stato() != StatoProposta.IN_ATTESA) {
            dati.add(new Dato("Stato", proposta.stato() == StatoProposta.ACCETTATA ? "Già accettata"
                    : "Superata da una proposta più recente"));
        }
        return new DescrizioneAzione("Dare l'assenso a questa proposta?", dati, "/richieste/" + id,
                "Apri la richiesta", List.of(),
                "L'assenso non conferma l'appuntamento: la conferma dell'accordo resta al Banco.");
    }

    @Override
    public String esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        int numero = Integer.parseInt(azione.parametro(NUMERO));
        proposte.assenti(attore, id(azione, RICHIESTA), numero);
        return "Assenso dato alla proposta n. " + numero + ".";
    }

    private static Optional<Proposta> corrente(Trattativa trattativa) {
        return trattativa.proposte().stream().filter(p -> p.stato() == StatoProposta.IN_ATTESA)
                .filter(p -> p.autore() != trattativa.parte()).findFirst();
    }

    static String modalita(Modalita modalita) {
        return modalita == Modalita.A_DISTANZA ? "a distanza" : "in presenza";
    }
}
