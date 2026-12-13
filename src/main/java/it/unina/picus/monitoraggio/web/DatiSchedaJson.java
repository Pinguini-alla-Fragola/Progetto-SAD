package it.unina.picus.monitoraggio.web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import it.unina.picus.monitoraggio.interno.dominio.Anagrafica;
import it.unina.picus.monitoraggio.interno.dominio.Attivita;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.AttivitaRicevuta;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.DestinatariRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.DiCuiRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.EtaRicevuta;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.InquadramentoRicevuto;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.NucleiRicevuti;
import it.unina.picus.monitoraggio.interno.dominio.DatiRicevuti.OreRicevute;
import it.unina.picus.monitoraggio.interno.dominio.Destinatari;
import it.unina.picus.monitoraggio.interno.dominio.DiCui;
import it.unina.picus.monitoraggio.interno.dominio.FasceEta;
import it.unina.picus.monitoraggio.interno.dominio.FiguraProfessionale;
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.Livello;
import it.unina.picus.monitoraggio.interno.dominio.Nuclei;
import it.unina.picus.monitoraggio.interno.dominio.OreFigura;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaContratto;
import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

/**
 * Parti della scheda nel contratto JSON, uguali in ingresso e in uscita tranne le figure professionali, che in uscita
 * portano anche il nome. Sono separate dai record del dominio, così rinominare un componente del dominio non cambia il
 * contratto. In ingresso ogni valore può mancare: lo segnala il caso d'uso, insieme agli altri errori. Gli enum
 * viaggiano con il loro nome.
 */
final class DatiSchedaJson {

    private DatiSchedaJson() {
    }

    /**
     * Nome, cognome e codice fiscale dell'operatore, copiati dall'account all'invio.
     *
     * @param nome nome
     * @param cognome cognome
     * @param codiceFiscale codice fiscale
     */
    record AnagraficaJson(String nome, String cognome, String codiceFiscale) {

        static AnagraficaJson da(Anagrafica anagrafica) {
            return anagrafica == null ? null
                    : new AnagraficaJson(anagrafica.nome(), anagrafica.cognome(), anagrafica.codiceFiscale());
        }
    }

    /**
     * Dati di nascita e inquadramento dell'operatore.
     *
     * @param luogoNascita comune o stato di nascita
     * @param dataNascita data di nascita
     * @param contratto tipologia contrattuale
     * @param livello livello di inquadramento
     * @param costoOrario costo orario lordo in euro
     */
    record InquadramentoJson(String luogoNascita, LocalDate dataNascita, TipologiaContratto contratto,
            Livello livello, BigDecimal costoOrario) {

        static InquadramentoJson da(Inquadramento inquadramento) {
            return inquadramento == null ? null
                    : new InquadramentoJson(inquadramento.luogoNascita(), inquadramento.dataNascita(),
                            inquadramento.contratto(), inquadramento.livello(), inquadramento.costoOrario());
        }

        InquadramentoRicevuto ricevuto() {
            return new InquadramentoRicevuto(luogoNascita, dataNascita, contratto, livello, costoOrario);
        }
    }

    /**
     * Una figura professionale aggiunta dall'operatore, con le sue ore, come arriva nel corpo della scheda.
     *
     * @param figura identificativo della figura scelta dall'elenco del Banco
     * @param ore ore prestate nel trimestre in questa figura
     */
    @JsonRigoroso(campo = "figure", messaggio = "Per ogni figura indica solo figura e ore.")
    record OreFiguraJson(
            @FormatoJson("Scegli la figura professionale dall'elenco.") UUID figura,
            @FormatoJson("Indica le ore con un numero, al massimo con due decimali.") BigDecimal ore) {

        static List<OreRicevute> ricevute(List<OreFiguraJson> figure) {
            return figure == null ? null
                    : figure.stream().map(voce -> voce == null ? null : new OreRicevute(voce.figura, voce.ore))
                            .toList();
        }
    }

    /**
     * Una figura professionale dichiarata in una scheda inviata, con il nome che ha ora nell'elenco del Banco.
     *
     * @param figura identificativo della figura
     * @param nome nome della figura
     * @param ore ore prestate nel trimestre in questa figura
     */
    record FiguraDichiarataJson(UUID figura, String nome, BigDecimal ore) {

        static List<FiguraDichiarataJson> da(List<OreFigura> figure) {
            return figure.stream().map(voce -> new FiguraDichiarataJson(voce.figura(), voce.nome(), voce.ore()))
                    .toList();
        }
    }

    /**
     * Figura professionale che l'operatore può aggiungere alla scheda.
     *
     * @param id identificativo, da rimandare nella scheda
     * @param nome nome della figura
     * @param attiva se si può ancora scegliere; una figura spenta compare solo se la scheda inviata la dichiara già
     */
    record FiguraJson(UUID id, String nome, boolean attiva) {

        static List<FiguraJson> da(List<FiguraProfessionale> figure) {
            return figure.stream().map(figura -> new FiguraJson(figura.id(), figura.nome(), figura.attiva()))
                    .toList();
        }
    }

    /**
     * Numeri dell'attività del trimestre.
     *
     * @param nuclei nuclei familiari
     * @param destinatari destinatari finali per sesso
     * @param eta destinatari finali per fascia d'età
     * @param diCui destinatari finali con caratteristiche particolari
     */
    record AttivitaJson(NucleiJson nuclei, DestinatariJson destinatari, EtaJson eta, DiCuiJson diCui) {

        static AttivitaJson da(Attivita attivita) {
            Nuclei n = attivita.nuclei();
            Destinatari d = attivita.destinatari();
            FasceEta e = attivita.eta();
            DiCui c = attivita.diCui();
            return new AttivitaJson(new NucleiJson(n.incontrati(), n.serviziPubblici(), n.serviziPrivati()),
                    new DestinatariJson(d.donne(), d.uomini()),
                    new EtaJson(e.minori(), e.da18a29(), e.da30a64(), e.da65()),
                    new DiCuiJson(c.disabilita(), c.paesiTerzi(), c.stranieriMinoranze(), c.senzaDimora()));
        }

        AttivitaRicevuta ricevuta() {
            return new AttivitaRicevuta(
                    nuclei == null ? null : new NucleiRicevuti(nuclei.incontrati(), nuclei.serviziPubblici(),
                            nuclei.serviziPrivati()),
                    destinatari == null ? null : new DestinatariRicevuti(destinatari.donne(), destinatari.uomini()),
                    eta == null ? null : new EtaRicevuta(eta.minori(), eta.da18a29(), eta.da30a64(), eta.da65()),
                    diCui == null ? null : new DiCuiRicevuti(diCui.disabilita(), diCui.paesiTerzi(),
                            diCui.stranieriMinoranze(), diCui.senzaDimora()));
        }
    }

    /**
     * Nuclei familiari incontrati e accompagnati.
     *
     * @param incontrati nuclei incontrati
     * @param serviziPubblici nuclei accompagnati ai servizi pubblici
     * @param serviziPrivati nuclei accompagnati ai servizi privati
     */
    record NucleiJson(Integer incontrati, Integer serviziPubblici, Integer serviziPrivati) {}

    /**
     * Destinatari finali per sesso.
     *
     * @param donne donne
     * @param uomini uomini
     */
    record DestinatariJson(Integer donne, Integer uomini) {}

    /**
     * Destinatari finali per fascia d'età.
     *
     * @param minori meno di 18 anni
     * @param da18a29 da 18 a 29 anni
     * @param da30a64 da 30 a 64 anni
     * @param da65 65 anni e più
     */
    record EtaJson(Integer minori, Integer da18a29, Integer da30a64, Integer da65) {}

    /**
     * Destinatari finali con caratteristiche particolari.
     *
     * @param disabilita persone con disabilità
     * @param paesiTerzi cittadini di paesi terzi
     * @param stranieriMinoranze stranieri e minoranze
     * @param senzaDimora persone senza dimora
     */
    record DiCuiJson(Integer disabilita, Integer paesiTerzi, Integer stranieriMinoranze, Integer senzaDimora) {}
}
