package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Dati della scheda così come arrivano da chi la compila, prima dei controlli di {@link RegoleScheda}: ogni valore può
 * mancare. Dopo i controlli diventano una {@link DatiScheda}.
 *
 * @param inquadramento dati di nascita e inquadramento; per le OPT deve mancare
 * @param figure figure professionali con le loro ore, nell'ordine in cui l'operatore le ha aggiunte; per le OPT
 *        devono mancare
 * @param attivita numeri dell'attività; se manca tutta, mancano tutti i suoi numeri
 */
public record DatiRicevuti(InquadramentoRicevuto inquadramento, List<OreRicevute> figure, AttivitaRicevuta attivita) {

    /** Nessun dato: ogni campo obbligatorio è da indicare. */
    public static final DatiRicevuti NESSUNO = new DatiRicevuti(null, null, null);

    public DatiRicevuti {
        attivita = attivita == null ? AttivitaRicevuta.NESSUNA : attivita;
    }

    /**
     * Inquadramento ricevuto, come {@link Inquadramento} ma con ogni valore facoltativo.
     *
     * @param luogoNascita comune o stato di nascita
     * @param dataNascita data di nascita
     * @param contratto tipologia contrattuale
     * @param livello livello di inquadramento
     * @param costoOrario costo orario lordo in euro
     */
    public record InquadramentoRicevuto(String luogoNascita, LocalDate dataNascita, TipologiaContratto contratto,
            Livello livello, BigDecimal costoOrario) {

        static final InquadramentoRicevuto NESSUNO = new InquadramentoRicevuto(null, null, null, null, null);
    }

    /**
     * Una figura professionale ricevuta, come {@link OreFigura} ma con ogni valore facoltativo.
     *
     * @param figura identificativo della figura scelta
     * @param ore ore del trimestre in questa figura
     */
    public record OreRicevute(UUID figura, BigDecimal ore) {}

    /**
     * Attività ricevuta: un gruppo che manca vale come un gruppo con tutti i numeri mancanti.
     *
     * @param nuclei nuclei familiari incontrati e accompagnati
     * @param destinatari destinatari finali per sesso
     * @param eta destinatari finali per fascia d'età
     * @param diCui destinatari finali con caratteristiche particolari
     */
    public record AttivitaRicevuta(NucleiRicevuti nuclei, DestinatariRicevuti destinatari, EtaRicevuta eta,
            DiCuiRicevuti diCui) {

        static final AttivitaRicevuta NESSUNA = new AttivitaRicevuta(null, null, null, null);

        public AttivitaRicevuta {
            nuclei = nuclei == null ? new NucleiRicevuti(null, null, null) : nuclei;
            destinatari = destinatari == null ? new DestinatariRicevuti(null, null) : destinatari;
            eta = eta == null ? new EtaRicevuta(null, null, null, null) : eta;
            diCui = diCui == null ? new DiCuiRicevuti(null, null, null, null) : diCui;
        }
    }

    /**
     * Nuclei ricevuti, come {@link Nuclei}.
     *
     * @param incontrati nuclei incontrati
     * @param serviziPubblici nuclei accompagnati ai servizi pubblici
     * @param serviziPrivati nuclei accompagnati ai servizi privati
     */
    public record NucleiRicevuti(Integer incontrati, Integer serviziPubblici, Integer serviziPrivati) {}

    /**
     * Destinatari ricevuti, come {@link Destinatari}.
     *
     * @param donne donne
     * @param uomini uomini
     */
    public record DestinatariRicevuti(Integer donne, Integer uomini) {}

    /**
     * Fasce d'età ricevute, come {@link FasceEta}.
     *
     * @param minori meno di 18 anni
     * @param da18a29 da 18 a 29 anni
     * @param da30a64 da 30 a 64 anni
     * @param da65 65 anni e più
     */
    public record EtaRicevuta(Integer minori, Integer da18a29, Integer da30a64, Integer da65) {}

    /**
     * «Di cui» ricevuti, come {@link DiCui}.
     *
     * @param disabilita persone con disabilità
     * @param paesiTerzi cittadini di paesi terzi
     * @param stranieriMinoranze stranieri e minoranze
     * @param senzaDimora persone senza dimora
     */
    public record DiCuiRicevuti(Integer disabilita, Integer paesiTerzi, Integer stranieriMinoranze,
            Integer senzaDimora) {}
}
