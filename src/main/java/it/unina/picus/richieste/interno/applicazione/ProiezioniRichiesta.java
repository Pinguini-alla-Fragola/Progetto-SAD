package it.unina.picus.richieste.interno.applicazione;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import it.unina.picus.catalogo.api.ConsultazioneCatalogoApi;
import it.unina.picus.richieste.api.ArchivioEsitiApi.VoceArchivio;
import it.unina.picus.richieste.api.ConsultazioneRichiesteApi.VoceCodaBanco;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaDettaglio;
import it.unina.picus.richieste.api.RichiesteApi.RichiestaSintesi;
import it.unina.picus.richieste.interno.dominio.EsitoArchiviato;
import it.unina.picus.richieste.interno.dominio.RegoleAccessoRichiesta;
import it.unina.picus.richieste.interno.dominio.RichiestaDiMisura;
import it.unina.picus.utenze.api.IdentitaAutenticata;

/**
 * Compone sintesi e dettagli delle pratiche: risolve i nomi delle misure in blocco e nasconde all'attore
 * i dati riservati al titolare e al Banco.
 */
@Component
class ProiezioniRichiesta {
    private static final Logger LOG = LoggerFactory.getLogger(ProiezioniRichiesta.class);

    /** Etichetta della riga quando il catalogo non risolve più la misura: l'elenco resta consultabile. */
    static final String MISURA_NON_DISPONIBILE = "Misura non disponibile";

    private final ConsultazioneCatalogoApi catalogo;

    ProiezioniRichiesta(ConsultazioneCatalogoApi catalogo) {
        this.catalogo = catalogo;
    }

    RichiestaSintesi sintesi(RichiestaDiMisura richiesta) {
        return sintesi(richiesta, nomeMisura(richiesta));
    }

    List<RichiestaSintesi> sintesi(List<RichiestaDiMisura> richieste) {
        Map<Long, String> nomiMisure = nomiMisure(richieste);
        return richieste.stream().map(r -> sintesi(r, nomiMisure)).toList();
    }

    List<VoceCodaBanco> vociCoda(IdentitaAutenticata banco, List<RichiestaDiMisura> coda) {
        Map<Long, String> nomiMisure = nomiMisure(coda);
        return coda.stream()
                .map(r -> new VoceCodaBanco(sintesi(r, nomiMisure), r.titolareId(), r.comuneCodice(),
                        AzioniConsentite.per(banco, r)))
                .toList();
    }

    /** Voci dell'archivio degli esiti, con i nomi delle misure letti in blocco. */
    List<VoceArchivio> vociArchivio(List<EsitoArchiviato> esiti) {
        Map<Long, String> nomiMisure = nomiMisure(esiti.stream().map(EsitoArchiviato::richiesta).toList());
        return esiti.stream().map(esito -> {
            RichiestaDiMisura richiesta = esito.richiesta();
            return new VoceArchivio(sintesi(richiesta, nomiMisure), richiesta.titolareId(), richiesta.comuneCodice(),
                    esito.esitoIl(), richiesta.statoPrimaAnnullamento());
        }).toList();
    }

    /** Dettaglio di una pratica letta come lo vede l'attore, con l'istante dell'esito salvato sulla pratica. */
    RichiestaDettaglio dettaglio(IdentitaAutenticata attore, RichiestaDiMisura richiesta) {
        return dettaglio(attore, richiesta, richiesta.esitoIl());
    }

    /**
     * Dettaglio di una pratica appena cambiata da un comando, che conosce l'istante della transizione.
     *
     * @param esitoIl istante in cui la pratica ha raggiunto lo stato attuale, se noto; conta solo per un esito
     */
    RichiestaDettaglio dettaglio(IdentitaAutenticata attore, RichiestaDiMisura richiesta, Instant esitoIl) {
        return dettaglio(attore, richiesta, nomeMisura(richiesta), esitoIl);
    }

    /** Dettagli di più pratiche lette come le vede l'attore. */
    List<RichiestaDettaglio> dettagli(IdentitaAutenticata attore, List<RichiestaDiMisura> richieste) {
        Map<Long, String> nomiMisure = nomiMisure(richieste);
        return richieste.stream().map(r -> dettaglio(attore, r, nomiMisure, r.esitoIl())).toList();
    }

    private RichiestaDettaglio dettaglio(IdentitaAutenticata attore, RichiestaDiMisura richiesta,
            Map<Long, String> nomiMisure, Instant ingresso) {
        boolean riservati = RegoleAccessoRichiesta.vedeDatiDelTitolare(attore, richiesta.soggetti());
        return new RichiestaDettaglio(sintesi(richiesta, nomiMisure),
                riservati ? richiesta.titolareId() : null,
                richiesta.tipoDestinatario(), richiesta.comuneCodice(),
                riservati ? richiesta.description() : null,
                richiesta.erogatoreId(), richiesta.accordo(),
                riservati ? richiesta.motivoAnnullamento() : null, richiesta.statoPrimaAnnullamento(),
                riservati ? richiesta.personeNucleo() : null,
                richiesta.statoPratica().esito() ? ingresso : null);
    }

    /** Legge in blocco i nomi delle misure citate, invece di una lettura per ogni misura distinta. */
    private Map<Long, String> nomiMisure(List<RichiestaDiMisura> richieste) {
        Map<Long, String> nomi = new HashMap<>();
        catalogo.cercaMisure(richieste.stream().map(RichiestaDiMisura::misuraId).toList())
                .forEach((id, misura) -> nomi.put(id, misura.dati().nome()));
        return nomi;
    }

    /** Nome della misura di una sola pratica, con una lettura come per il dettaglio. */
    private Map<Long, String> nomeMisura(RichiestaDiMisura richiesta) {
        return catalogo.cercaMisura(richiesta.misuraId())
                .map(misura -> Map.of(richiesta.misuraId(), misura.dati().nome()))
                .orElseGet(Map::of);
    }

    private static RichiestaSintesi sintesi(RichiestaDiMisura richiesta, Map<Long, String> nomiMisure) {
        String nomeMisura = nomiMisure.get(richiesta.misuraId());
        if (nomeMisura == null) {
            LOG.warn("Misura {} della richiesta {} non risolta dal catalogo", richiesta.misuraId(), richiesta.id());
            nomeMisura = MISURA_NON_DISPONIBILE;
        }
        var tappa = richiesta.tappaRaggiunta();
        return new RichiestaSintesi(richiesta.id(), richiesta.inviataIl(), richiesta.misuraId(),
                nomeMisura, richiesta.stato(), EtichetteStato.di(richiesta.stato()), richiesta.statoPratica().esito(),
                tappa.isPresent() ? tappa.getAsInt() : null);
    }
}
