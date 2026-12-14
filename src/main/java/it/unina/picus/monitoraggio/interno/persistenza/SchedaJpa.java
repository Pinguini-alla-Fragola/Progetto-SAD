package it.unina.picus.monitoraggio.interno.persistenza;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import it.unina.picus.monitoraggio.interno.dominio.Anagrafica;
import it.unina.picus.monitoraggio.interno.dominio.Attivita;
import it.unina.picus.monitoraggio.interno.dominio.DatiScheda;
import it.unina.picus.monitoraggio.interno.dominio.Destinatari;
import it.unina.picus.monitoraggio.interno.dominio.DiCui;
import it.unina.picus.monitoraggio.interno.dominio.FasceEta;
import it.unina.picus.monitoraggio.interno.dominio.Inquadramento;
import it.unina.picus.monitoraggio.interno.dominio.Livello;
import it.unina.picus.monitoraggio.interno.dominio.Nuclei;
import it.unina.picus.monitoraggio.interno.dominio.OreFigura;
import it.unina.picus.monitoraggio.interno.dominio.Scheda;
import it.unina.picus.monitoraggio.interno.dominio.SchedaSintesi;
import it.unina.picus.monitoraggio.interno.dominio.TipoScheda;
import it.unina.picus.monitoraggio.interno.dominio.TipologiaContratto;
import it.unina.picus.monitoraggio.interno.dominio.Trimestre;
import it.unina.picus.monitoraggio.interno.dominio.VersioneScheda;

/**
 * Riga di una scheda trimestrale: una colonna per ogni dato del modello. Le colonne dell'operatore restano vuote
 * nelle schede delle OPT, come impone il vincolo {@code ck_monitoraggio_schede_tipo} di V89. Le figure professionali
 * dell'operatore stanno in {@code monitoraggio_schede_figure}; qui restano le ore del trimestre, loro somma.
 */
@Entity
@Table(name = "monitoraggio_schede")
class SchedaJpa {

    @Id
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID autoreId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TipoScheda tipo;
    @Column(nullable = false, updatable = false)
    private int anno;
    @Column(nullable = false, updatable = false)
    private int trimestre;
    @Column(nullable = false, updatable = false)
    private Instant inviataIl;
    private int numeroVersione;
    private Instant rettificataIl;

    @Column(updatable = false)
    private String nome;
    @Column(updatable = false)
    private String cognome;
    @Column(updatable = false)
    private String codiceFiscale;
    private String luogoNascita;
    private LocalDate dataNascita;
    @Enumerated(EnumType.STRING)
    private TipologiaContratto tipologiaContratto;
    @Enumerated(EnumType.STRING)
    private Livello livello;
    private BigDecimal costoOrario;
    private BigDecimal ore;

    private int nucleiIncontrati;
    private int nucleiServiziPubblici;
    private int nucleiServiziPrivati;
    private int donne;
    private int uomini;
    private int etaMinori;
    @Column(name = "eta_18_29")
    private int eta18a29;
    @Column(name = "eta_30_64")
    private int eta30a64;
    @Column(name = "eta_da_65")
    private int etaDa65;
    private int disabilita;
    private int paesiTerzi;
    private int stranieriMinoranze;
    private int senzaDimora;

    /** Costruttore riservato a JPA. */
    protected SchedaJpa() {
    }

    /**
     * @param scheda scheda al primo invio, con dati già controllati
     */
    SchedaJpa(Scheda scheda) {
        SchedaSintesi sintesi = scheda.sintesi();
        this.id = sintesi.id();
        this.autoreId = sintesi.autoreId();
        this.tipo = sintesi.tipo();
        this.anno = sintesi.trimestre().anno();
        this.trimestre = sintesi.trimestre().numero();
        this.inviataIl = sintesi.inviataIl();
        this.numeroVersione = sintesi.versione().numero();
        this.rettificataIl = sintesi.versione().rettificataIl();
        if (scheda.anagrafica() != null) {
            this.nome = scheda.anagrafica().nome();
            this.cognome = scheda.anagrafica().cognome();
            this.codiceFiscale = scheda.anagrafica().codiceFiscale();
        }
        scrivi(scheda.dati());
    }

    /**
     * Sostituisce i dati con quelli rettificati; l'anagrafica resta quella del primo invio.
     *
     * @param dati dati rettificati, già controllati
     * @param istante istante della rettifica
     */
    void rettifica(DatiScheda dati, Instant istante) {
        scrivi(dati);
        numeroVersione++;
        rettificataIl = istante;
    }

    private void scrivi(DatiScheda dati) {
        Inquadramento inquadramento = dati.inquadramento();
        if (inquadramento != null) {
            luogoNascita = inquadramento.luogoNascita();
            dataNascita = inquadramento.dataNascita();
            tipologiaContratto = inquadramento.contratto();
            livello = inquadramento.livello();
            costoOrario = inquadramento.costoOrario();
        }
        ore = dati.ore();
        Attivita attivita = dati.attivita();
        nucleiIncontrati = attivita.nuclei().incontrati();
        nucleiServiziPubblici = attivita.nuclei().serviziPubblici();
        nucleiServiziPrivati = attivita.nuclei().serviziPrivati();
        donne = attivita.destinatari().donne();
        uomini = attivita.destinatari().uomini();
        etaMinori = attivita.eta().minori();
        eta18a29 = attivita.eta().da18a29();
        eta30a64 = attivita.eta().da30a64();
        etaDa65 = attivita.eta().da65();
        disabilita = attivita.diCui().disabilita();
        paesiTerzi = attivita.diCui().paesiTerzi();
        stranieriMinoranze = attivita.diCui().stranieriMinoranze();
        senzaDimora = attivita.diCui().senzaDimora();
    }

    UUID id() {
        return id;
    }

    SchedaSintesi aSintesi() {
        return new SchedaSintesi(id, autoreId, tipo, new Trimestre(anno, trimestre), inviataIl, versione());
    }

    /**
     * @param figure figure dichiarate con le loro ore, lette da {@code monitoraggio_schede_figure}; vuote per le OPT
     * @return la scheda con i dati in vigore
     */
    Scheda aScheda(List<OreFigura> figure) {
        Anagrafica anagrafica = tipo == TipoScheda.OPERATORE ? new Anagrafica(nome, cognome, codiceFiscale) : null;
        Inquadramento inquadramento = tipo == TipoScheda.OPERATORE
                ? new Inquadramento(luogoNascita, dataNascita, tipologiaContratto, livello, costoOrario)
                : null;
        Attivita attivita = new Attivita(
                new Nuclei(nucleiIncontrati, nucleiServiziPubblici, nucleiServiziPrivati),
                new Destinatari(donne, uomini),
                new FasceEta(etaMinori, eta18a29, eta30a64, etaDa65),
                new DiCui(disabilita, paesiTerzi, stranieriMinoranze, senzaDimora));
        return new Scheda(aSintesi(), anagrafica, new DatiScheda(inquadramento, figure, attivita));
    }

    private VersioneScheda versione() {
        return new VersioneScheda(numeroVersione, rettificataIl);
    }
}
