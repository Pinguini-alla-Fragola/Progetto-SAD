package it.unina.picus.rendicontazione.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import it.unina.picus.rendicontazione.applicazione.ModuloScheda;
import it.unina.picus.rendicontazione.applicazione.StoricoSchede;
import it.unina.picus.rendicontazione.dominio.DatiRicevuti;
import it.unina.picus.rendicontazione.dominio.Scheda;
import it.unina.picus.rendicontazione.dominio.SchedaSintesi;
import it.unina.picus.rendicontazione.dominio.TipoScheda;
import it.unina.picus.rendicontazione.dominio.Trimestre;
import it.unina.picus.rendicontazione.web.DatiSchedaJson.AnagraficaJson;
import it.unina.picus.rendicontazione.web.DatiSchedaJson.AttivitaJson;
import it.unina.picus.rendicontazione.web.DatiSchedaJson.FiguraDichiarataJson;
import it.unina.picus.rendicontazione.web.DatiSchedaJson.FiguraJson;
import it.unina.picus.rendicontazione.web.DatiSchedaJson.InquadramentoJson;
import it.unina.picus.rendicontazione.web.DatiSchedaJson.OreFiguraJson;
import it.unina.picus.rendicontazione.comune.FormatoJson;
import it.unina.picus.rendicontazione.comune.JsonRigoroso;

/** Corpi JSON delle schede trimestrali, in ingresso e in uscita. */
final class SchedeJson {

    private SchedeJson() {
    }

    /**
     * Dati della scheda inviati da operatori e OPT. Le OPT mandano solo l'attività. Un numero mancante arriva al caso
     * d'uso, che lo segnala sul suo campo insieme agli altri errori.
     *
     * @param inquadramento dati di nascita e inquadramento dell'operatore
     * @param figure figure professionali dell'operatore, ciascuna con le ore prestate nel trimestre
     * @param attivita numeri dell'attività del trimestre
     */
    @JsonRigoroso(campo = "scheda", messaggio = "Usa solo i campi inquadramento, figure e attivita.")
    record DatiJson(
            @FormatoJson("Controlla data di nascita e inquadramento.") InquadramentoJson inquadramento,
            @FormatoJson("Indica le figure professionali come elenco, ciascuna con figura e ore.")
            List<OreFiguraJson> figure,
            @FormatoJson("Usa numeri interi, anche 0.") AttivitaJson attivita) {

        DatiRicevuti dati() {
            return new DatiRicevuti(inquadramento == null ? null : inquadramento.ricevuto(),
                    OreFiguraJson.ricevute(figure), attivita == null ? null : attivita.ricevuta());
        }
    }

    /**
     * Scheda inviata, con i dati in vigore.
     *
     * @param id identificativo
     * @param tipo scheda di un operatore o di un'OPT
     * @param trimestre trimestre rendicontato
     * @param inviataIl istante del primo invio
     * @param versione numero della versione in vigore, da rimandare con una rettifica
     * @param rettificataIl istante dell'ultima rettifica; {@code null} se non è mai stata rettificata
     * @param anagrafica nome, cognome e codice fiscale all'invio; {@code null} per le OPT
     * @param inquadramento dati di nascita e inquadramento; {@code null} per le OPT
     * @param figure figure professionali con le loro ore, nell'ordine dell'elenco del Banco; vuoto per le OPT
     * @param ore ore del trimestre, somma delle ore delle figure; {@code null} per le OPT
     * @param attivita numeri dell'attività
     */
    record SchedaJson(UUID id, TipoScheda tipo, Trimestre trimestre, Instant inviataIl, int versione,
            Instant rettificataIl, AnagraficaJson anagrafica, InquadramentoJson inquadramento,
            List<FiguraDichiarataJson> figure, BigDecimal ore, AttivitaJson attivita) {

        static SchedaJson da(Scheda scheda) {
            if (scheda == null) {
                return null;
            }
            SchedaSintesi sintesi = scheda.sintesi();
            return new SchedaJson(sintesi.id(), sintesi.tipo(), sintesi.trimestre(), sintesi.inviataIl(),
                    sintesi.versione().numero(), sintesi.versione().rettificataIl(),
                    AnagraficaJson.da(scheda.anagrafica()), InquadramentoJson.da(scheda.dati().inquadramento()),
                    FiguraDichiarataJson.da(scheda.dati().figure()), scheda.dati().ore(),
                    AttivitaJson.da(scheda.dati().attivita()));
        }
    }

    /**
     * Riga dell'elenco delle schede di un account.
     *
     * @param id identificativo
     * @param trimestre trimestre rendicontato
     * @param inviataIl istante del primo invio
     * @param versione numero della versione in vigore
     * @param rettificataIl istante dell'ultima rettifica; {@code null} se non è mai stata rettificata
     */
    record SintesiJson(UUID id, Trimestre trimestre, Instant inviataIl, int versione, Instant rettificataIl) {

        static SintesiJson da(SchedaSintesi sintesi) {
            return new SintesiJson(sintesi.id(), sintesi.trimestre(), sintesi.inviataIl(), sintesi.versione().numero(),
                    sintesi.versione().rettificataIl());
        }
    }

    /**
     * Modulo della scheda di un trimestre.
     *
     * @param tipo scheda di un operatore o di un'OPT
     * @param trimestre trimestre della scheda
     * @param anagrafica nome, cognome e codice fiscale registrati dal Banco; {@code null} per le OPT e se Utenze non
     *        risponde
     * @param anagraficaDisponibile se l'anagrafica è arrivata da Utenze; sempre vero per le OPT
     * @param inquadramento inquadramento da proporre; {@code null} per le OPT e al primo invio
     * @param figure figure professionali da cui l'operatore sceglie, nell'ordine dell'elenco del Banco: le attive e
     *        quelle già dichiarate nella scheda inviata; vuoto per le OPT
     * @param inviata scheda già inviata; {@code null} se manca
     * @param rettifica se ora le schede inviate si possono rettificare
     * @param ultimoConcluso trimestre concluso più recente, il solo che si invia per la prima volta fuori dalle rettifiche
     * @param primo primo trimestre rendicontabile: con le rettifiche aperte si recuperano i trimestri da qui in poi
     * @param inviati trimestri di cui l'account ha già inviato la scheda, dal più recente
     */
    record ModuloJson(TipoScheda tipo, Trimestre trimestre, AnagraficaJson anagrafica, boolean anagraficaDisponibile,
            InquadramentoJson inquadramento, List<FiguraJson> figure,
            SchedaJson inviata, DisponibilitaRettificaJson rettifica, Trimestre ultimoConcluso, Trimestre primo,
            List<Trimestre> inviati) {

        static ModuloJson da(ModuloScheda modulo) {
            return new ModuloJson(modulo.tipo(), modulo.trimestre(), AnagraficaJson.da(modulo.anagrafica()),
                    modulo.anagraficaDisponibile(), InquadramentoJson.da(modulo.inquadramento()),
                    FiguraJson.da(modulo.figure()), SchedaJson.da(modulo.inviata()), DisponibilitaRettificaJson.da(modulo.rettifica()),
                    modulo.ultimoConcluso(), Trimestre.primo(), modulo.inviati());
        }
    }

    /**
     * Pagina delle schede di un account.
     *
     * @param elementi schede della pagina, dalla più recente
     * @param pagina numero della pagina, da zero
     * @param dimensione righe per pagina
     * @param totale schede che rispettano il filtro
     * @param anni anni con almeno una scheda
     * @param rettifica se ora le schede inviate si possono rettificare
     */
    record StoricoJson(List<SintesiJson> elementi, int pagina, int dimensione, long totale, List<Integer> anni,
            DisponibilitaRettificaJson rettifica) {

        static StoricoJson da(StoricoSchede storico) {
            return new StoricoJson(storico.schede().elementi().stream().map(SintesiJson::da).toList(),
                    storico.schede().pagina(), storico.schede().dimensione(), storico.schede().totale(), storico.anni(),
                    DisponibilitaRettificaJson.da(storico.rettifica()));
        }
    }
}
