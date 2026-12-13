package it.unina.picus.agenti.interno.applicazione.strumenti;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import it.unina.picus.agenti.interno.applicazione.ArgomentiStrumento;
import it.unina.picus.agenti.interno.applicazione.ChiamataAssistente;
import it.unina.picus.agenti.interno.applicazione.SchemaArgomenti;
import it.unina.picus.agenti.interno.applicazione.strumenti.ProiezioniRichieste.Appuntamento;
import it.unina.picus.richieste.api.ConsultazioneContattiApi;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi;
import it.unina.picus.richieste.api.CoordinamentoRichiesteApi;
import it.unina.picus.richieste.api.ProposteAppuntamentoApi;
import it.unina.picus.richieste.api.RichiesteApi.ContattoDisponibilita;
import it.unina.picus.richieste.api.RichiesteApi.EsitoContatto;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.utenze.api.RuoloUtente;

/**
 * Il dettaglio di una richiesta che l'account può aprire in PICUS: stato, date, appuntamento e, per il Banco, i
 * contatti di disponibilità e le azioni possibili. Gli erogatori compaiono con il nome dell'organizzazione o con lo
 * pseudonimo dell'operatore.
 */
@Component
class StrumentoDettaglioRichiesta extends StrumentoDiLettura {

    private final ConsultazioneRichiesteApi richieste;
    private final ConsultazioneContattiApi contatti;
    private final CoordinamentoRichiesteApi coordinamento;
    private final ProposteAppuntamentoApi proposte;
    private final Riferimenti riferimenti;
    private final Clock clock;

    StrumentoDettaglioRichiesta(ConsultazioneRichiesteApi richieste, ConsultazioneContattiApi contatti,
            CoordinamentoRichiesteApi coordinamento, ProposteAppuntamentoApi proposte, Riferimenti riferimenti,
            Clock clock) {
        super("dettaglio_richiesta", "Dettaglio di una richiesta",
                "Restituisce il dettaglio di una richiesta che puoi aprire in PICUS: misura, comune, persona o "
                        + "nucleo, stato, date di invio e di esito, appuntamento confermato (giorno, ora e modalità) e "
                        + "proposte di appuntamento. Per il Banco anche le richieste di disponibilità inviate agli "
                        + "erogatori, con l'esito e da quanto aspettano, e le azioni possibili ora. Descrizione, "
                        + "luogo, referente, link della videochiamata e motivi non sono mai inclusi: si leggono in PICUS.",
                SchemaArgomenti.oggetto().identificativo("richiesta", "Identificativo della richiesta.", true),
                EnumSet.allOf(RuoloUtente.class));
        this.richieste = richieste;
        this.contatti = contatti;
        this.coordinamento = coordinamento;
        this.proposte = proposte;
        this.riferimenti = riferimenti;
        this.clock = clock;
    }

    @Override
    public Object esegui(ChiamataAssistente chiamata, ArgomentiStrumento argomenti) {
        UUID id = argomenti.identificativo("richiesta");
        RichiestaDettaglio dettaglio = richieste.consultaRichiesta(chiamata.identita(), id);
        boolean banco = chiamata.identita().ruolo() == RuoloUtente.BANCO;
        List<ContattoDisponibilita> elencoContatti = banco ? contatti.elencoContatti(chiamata.identita(), id)
                : List.of();
        List<UUID> account = new ArrayList<>();
        account.add(dettaglio.titolareId());
        account.add(dettaglio.erogatoreAssegnatoId());
        elencoContatti.forEach(contatto -> account.add(contatto.erogatoreId()));
        Map<UUID, String> nomi = riferimenti.account(account);
        Map<UUID, RuoloUtente> ruoli = riferimenti.ruoli(account);
        Instant adesso = clock.instant();
        List<VoceContatto> voci = elencoContatti.stream().map(contatto -> new VoceContatto(
                nomi.get(contatto.erogatoreId()), nome(ruoli.get(contatto.erogatoreId())), contatto.ambito().name(),
                contatto.esito().name(), Riferimenti.roma(contatto.inviatoIl()),
                contatto.esito() == EsitoContatto.IN_ATTESA ? Riferimenti.giorni(contatto.inviatoIl(), adesso) : null))
                .toList();
        List<String> azioni = banco ? coordinamento.comandi(chiamata.identita(), id).azioni().stream()
                .filter(comando -> comando.motivoBlocco() == null).map(comando -> comando.azione().name()).toList()
                : List.of();
        return new Dettaglio(id, dettaglio.richiesta().nomeMisura(), riferimenti.comune(dettaglio.comuneCodice()),
                ProiezioniRichieste.destinatario(dettaglio), dettaglio.personeNucleo(),
                dettaglio.richiesta().stato().name(), dettaglio.richiesta().etichettaStato(),
                Riferimenti.roma(dettaglio.richiesta().inviataIl()), Riferimenti.roma(dettaglio.esitoIl()),
                nomi.get(dettaglio.titolareId()),
                dettaglio.erogatoreAssegnatoId() == null ? null : nomi.get(dettaglio.erogatoreAssegnatoId()),
                ProiezioniRichieste.descrizionePresente(dettaglio),
                ProiezioniRichieste.appuntamento(dettaglio.accordo()),
                StrumentoProposteAppuntamento.proposteVisibili(proposte, chiamata.identita(), id), voci, azioni,
                riferimenti.pagina("/richieste/" + id));
    }

    private static String nome(RuoloUtente ruolo) {
        return ruolo == null ? null : ruolo.name();
    }

    /**
     * @param id identificativo
     * @param misura nome della misura
     * @param comune nome del comune
     * @param destinatario {@code PERSONA} o {@code NUCLEO}
     * @param personeNucleo persone del nucleo, se indicate
     * @param stato stato
     * @param etichettaStato stato come lo mostra PICUS
     * @param inviataIl data e ora dell'invio, a Roma
     * @param esitoIl data e ora dell'esito, a Roma
     * @param opt organizzazione che ha inviato la richiesta
     * @param erogatore erogatore assegnato: nome dell'organizzazione o pseudonimo dell'operatore
     * @param descrizionePresente se la richiesta ha una descrizione, da leggere in PICUS
     * @param appuntamento appuntamento confermato
     * @param proposte proposte di appuntamento, se l'account le può vedere
     * @param contatti richieste di disponibilità inviate, solo per il Banco
     * @param azioni azioni che il Banco può fare ora in PICUS
     * @param pagina pagina della richiesta in PICUS
     */
    record Dettaglio(UUID id, String misura, String comune, String destinatario, Integer personeNucleo, String stato,
            String etichettaStato, OffsetDateTime inviataIl, OffsetDateTime esitoIl, String opt, String erogatore,
            Boolean descrizionePresente, Appuntamento appuntamento, StrumentoProposteAppuntamento.Trattativa proposte,
            List<VoceContatto> contatti, List<String> azioni, String pagina) {
    }

    /**
     * @param erogatore nome dell'organizzazione o pseudonimo dell'operatore
     * @param tipoErogatore {@code OPT} o {@code OPERATORE}
     * @param ambito stesso comune, comune limitrofo o a distanza
     * @param esito esito della richiesta di disponibilità
     * @param inviatoIl data e ora dell'invio, a Roma
     * @param giorniInAttesa giorni senza risposta, solo se ancora in attesa
     */
    record VoceContatto(String erogatore, String tipoErogatore, String ambito, String esito,
            OffsetDateTime inviatoIl, Long giorniInAttesa) {
    }
}
