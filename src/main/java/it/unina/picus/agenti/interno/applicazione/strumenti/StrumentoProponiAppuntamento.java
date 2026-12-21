package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.AzioneRespintaException;
import it.unina.picus.agenti.interno.applicazione.CampiAzioneNonValidiException;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.PreparazioneAzioni;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.StrumentoNonEseguibileException;
import it.unina.picus.agenti.interno.dominio.AzionePreparata;
import it.unina.picus.agenti.interno.dominio.TipoAzione;
import it.unina.picus.richieste.api.DatiRichiestaNonValidiException;
import it.unina.picus.richieste.api.OscuramentoNonDisponibileException;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.AzioneTrattativa;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Modalita;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.NuovaProposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.PropostaPronta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Proposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.StatoProposta;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi.Trattativa;
import it.unina.picus.shared.OraDiRoma;
import it.unina.picus.utenze.api.IdentitaAutenticata;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Il Banco o l'erogatore assegnato propongono giorno e ora dell'appuntamento. L'assistente indica solo giorno e ora:
 * luogo e preferenze, testi liberi che possono contenere dati personali, li scrive l'utente nella pagina di conferma.
 * Si salva la revisione dello scambio letta alla preparazione: se nel frattempo arriva un'altra proposta o un assenso,
 * la conferma non va a buon fine.
 */
@Component
class StrumentoProponiAppuntamento extends StrumentoDiAzione {

    /** Campo del luogo nella pagina di conferma, come nel modulo della richiesta. */
    static final String LUOGO = "luogo";
    /** Campo delle preferenze nella pagina di conferma, come nel modulo della richiesta. */
    static final String PREFERENZE = "preferenze";

    private static final String RICHIESTA = "richiesta";
    private static final String DATA_ORA = "data_ora";
    private static final String MODALITA = "modalita";
    private static final String REVISIONE = "revisione";
    private static final int LUNGHEZZA_MASSIMA = 500;

    private final ProposteAppuntamentoApi proposte;

    StrumentoProponiAppuntamento(ProposteAppuntamentoApi proposte, PreparazioneAzioni preparazione,
            Riferimenti riferimenti) {
        super(TipoAzione.PROPONI_APPUNTAMENTO, "Proporre un appuntamento",
                "Prepara una proposta di appuntamento per una richiesta in programmazione (vedi "
                        + "proposte_appuntamento o, per il Banco, dettaglio_richiesta: serve l'azione "
                        + "PROPONI). Sostituisce la proposta corrente. La "
                        + "modalità è quella dell'assegnazione; luogo e preferenze li scrive l'utente in PICUS.",
                SchemaArgomenti.oggetto()
                        .identificativo(RICHIESTA, "Identificativo della richiesta.", true)
                        .testo(DATA_ORA, "Giorno e ora proposti, ora di Roma, nel formato AAAA-MM-GGTHH:MM "
                                + "(per esempio 2027-01-15T10:30). Non ancora passati.", true),
                EnumSet.of(RuoloUtente.BANCO, RuoloUtente.OPT, RuoloUtente.OPERATORE), preparazione, riferimenti);
        this.proposte = proposte;
    }

    @Override
    Preparazione prepara(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo(RICHIESTA);
        Instant dataOra = dataOra(argomenti);
        if (!dataOra.isAfter(adesso())) {
            throw new StrumentoNonEseguibileException("Giorno e ora devono essere nel futuro.");
        }
        Trattativa trattativa = proposte.consulta(chiamata.identita(), id);
        if (!trattativa.azioni().contains(AzioneTrattativa.PROPONI) || trattativa.modalita() == null) {
            throw new StrumentoNonEseguibileException("Per questa richiesta ora non si può proporre un appuntamento.",
                    409);
        }
        return new Preparazione(Map.of(RICHIESTA, id.toString(), DATA_ORA, dataOra.toString(), MODALITA,
                trattativa.modalita().name(), REVISIONE, String.valueOf(trattativa.revisione())),
                "Proposta di appuntamento " + modalita(trattativa.modalita()) + " per "
                        + dataOra(dataOra) + ". Luogo e preferenze li scrive l'utente nella pagina di conferma.");
    }

    @Override
    public DescrizioneAzione descrivi(IdentitaAutenticata attore, AzionePreparata azione) {
        UUID id = id(azione, RICHIESTA);
        Modalita modalita = Modalita.valueOf(azione.parametro(MODALITA));
        Trattativa trattativa = proposte.consulta(attore, id);
        List<Dato> dati = new ArrayList<>();
        dati.add(new Dato("Giorno e ora", dataOra(Instant.parse(azione.parametro(DATA_ORA)))));
        dati.add(new Dato("Modalità", modalita(modalita)));
        corrente(trattativa).ifPresent(proposta -> dati.add(new Dato("Sostituisce", "la proposta n. "
                + proposta.numero() + " per " + dataOra(proposta.dataOra()))));
        List<CampoAzione> campi = new ArrayList<>();
        if (modalita == Modalita.IN_PRESENZA) {
            campi.add(new CampoAzione(LUOGO, "Luogo", "Dove vi incontrate: sede o indirizzo.", true,
                    LUNGHEZZA_MASSIMA, 1));
        }
        campi.add(new CampoAzione(PREFERENZE, "Preferenze", "Facoltative: indicazioni per organizzarsi. Non "
                + "scrivere dati delle persone assistite.", false, LUNGHEZZA_MASSIMA, 3));
        String nota = trattativa.revisione() == Integer.parseInt(azione.parametro(REVISIONE))
                ? "La proposta arriva all'altra parte, che può dare l'assenso o rispondere con un'altra proposta."
                : "Dopo la preparazione è arrivata un'altra proposta o un assenso: la conferma non andrà a buon "
                        + "fine. Annulla e chiedi all'assistente di preparare di nuovo la proposta.";
        return new DescrizioneAzione("Inviare questa proposta di appuntamento?", dati, "/richieste/" + id,
                "Apri la richiesta", campi, nota);
    }

    @Override
    public Esito esegui(IdentitaAutenticata attore, AzionePreparata azione, Map<String, String> campi) {
        return predisponi(attore, azione, campi).get();
    }

    /** L'oscuramento delle preferenze avviene qui, prima della transazione della conferma. */
    @Override
    public Supplier<Esito> predisponi(IdentitaAutenticata attore, AzionePreparata azione,
            Map<String, String> campi) {
        Instant dataOra = Instant.parse(azione.parametro(DATA_ORA));
        NuovaProposta proposta = new NuovaProposta(Integer.parseInt(azione.parametro(REVISIONE)),
                Modalita.valueOf(azione.parametro(MODALITA)), dataOra, campi.get(LUOGO), campi.get(PREFERENZE));
        PropostaPronta pronta = conErroriTradotti(() -> proposte.prepara(attore, id(azione, RICHIESTA), proposta));
        return () -> {
            Trattativa trattativa = conErroriTradotti(pronta::registra);
            return Esito.eseguita(trattativa.proposte().isEmpty() ? "Proposta inviata."
                    : "Proposta n. " + trattativa.proposte().getFirst().numero() + " inviata per "
                            + dataOra(dataOra) + ".");
        };
    }

    private static <T> T conErroriTradotti(Supplier<T> passo) {
        try {
            return passo.get();
        } catch (DatiRichiestaNonValidiException e) {
            for (String campo : List.of(LUOGO, PREFERENZE)) {
                if (e.campi().containsKey(campo)) {
                    throw new CampiAzioneNonValidiException(campo, e.campi().get(campo) + ".");
                }
            }
            String motivo = e.campi().values().stream().findFirst().orElse("I dati non sono validi");
            throw new AzioneRespintaException(400, "Proposta non inviata. " + motivo + ".");
        } catch (OscuramentoNonDisponibileException e) {
            throw new CampiAzioneNonValidiException(PREFERENZE, "Il servizio che oscura i dati personali non "
                    + "risponde: riprova tra poco oppure lascia vuote le preferenze.");
        }
    }

    private static Instant dataOra(ArgomentiStrumento argomenti) {
        String testo = argomenti.testo(DATA_ORA).orElseThrow(
                () -> new StrumentoNonEseguibileException("Manca l'argomento " + DATA_ORA + "."));
        try {
            return LocalDateTime.parse(testo).truncatedTo(ChronoUnit.MINUTES).atZone(OraDiRoma.FUSO).toInstant();
        } catch (DateTimeParseException e) {
            throw new StrumentoNonEseguibileException("L'argomento " + DATA_ORA
                    + " deve essere nel formato AAAA-MM-GGTHH:MM, ora di Roma.");
        }
    }

    private static Optional<Proposta> corrente(Trattativa trattativa) {
        return trattativa.proposte().stream()
                .filter(p -> p.stato() == StatoProposta.IN_ATTESA || p.stato() == StatoProposta.ACCETTATA)
                .findFirst();
    }
}
