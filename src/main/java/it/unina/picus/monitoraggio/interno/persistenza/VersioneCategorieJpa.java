package it.unina.picus.monitoraggio.interno.persistenza;

import it.unina.picus.monitoraggio.interno.dominio.CodiceMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.ConflittoMonitoraggioException;
import it.unina.picus.monitoraggio.interno.dominio.LimitiCategorie;
import it.unina.picus.monitoraggio.interno.dominio.StatoVersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.TracciatoMonitoraggio;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorie;
import it.unina.picus.monitoraggio.interno.dominio.VersioneCategorieImmutabileException;
import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Versione delle categorie di un tracciato di monitoraggio (#41, #181, #172). */
@Entity
@Table(name = "monitoraggio_versioni_categorie")
public class VersioneCategorieJpa {

    @Id
    private UUID id;

    @Column(nullable = false, length = 32)
    private String tracciato;

    @Column(name = "codice_versione", nullable = false, length = CodiceMonitoraggio.LUNGHEZZA_MASSIMA)
    private String codiceVersione;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StatoVersioneCategorie stato;

    @Column(nullable = false, length = LimitiCategorie.MAX_DESCRIZIONE)
    private String descrizione;

    @Column(name = "creata_il", nullable = false)
    private Instant creataIl;

    @Column(name = "pubblicata_il")
    private Instant pubblicataIl;

    @Version
    @Column(name = "versione_record", nullable = false)
    private long versioneRecord;

    @OneToMany(mappedBy = "versione", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("ordine asc, codice asc")
    private List<VoceVersioneCategorieJpa> voci = new ArrayList<>();

    /** Costruttore riservato a JPA. */
    protected VersioneCategorieJpa() {}

    static VersioneCategorieJpa nuovaBozza(
        UUID id,
        TracciatoMonitoraggio tracciato,
        String codiceVersione,
        String descrizione,
        Instant creataIl,
        List<VoceCategoriaVersione> vociDominio) {
        VersioneCategorieJpa entity = new VersioneCategorieJpa();
        entity.id = id;
        entity.tracciato = tracciato.codice();
        entity.codiceVersione = codiceVersione.trim();
        entity.stato = StatoVersioneCategorie.BOZZA;
        entity.descrizione = descrizione.trim();
        entity.creataIl = creataIl;
        entity.pubblicataIl = null;
        entity.sostituisciVoci(vociDominio);
        return entity;
    }

    void aggiornaBozza(String nuovaDescrizione, List<VoceCategoriaVersione> nuoveVoci) {
        if (stato != StatoVersioneCategorie.BOZZA) {
            throw new VersioneCategorieImmutabileException("Solo una versione in BOZZA può essere modificata.");
        }
        this.descrizione = nuovaDescrizione.trim();
        sostituisciVoci(nuoveVoci);
    }

    void pubblica(Instant pubblicataIl) {
        if (stato != StatoVersioneCategorie.BOZZA) {
            throw new VersioneCategorieImmutabileException("Solo una versione in BOZZA può essere pubblicata.");
        }
        if (voci.isEmpty()) {
            throw new ConflittoMonitoraggioException("Impossibile pubblicare una versione priva di categorie.");
        }
        this.stato = StatoVersioneCategorie.PUBBLICATA;
        this.pubblicataIl = pubblicataIl;
    }

    private void sostituisciVoci(List<VoceCategoriaVersione> vociDominio) {
        Map<String, VoceVersioneCategorieJpa> esistenti = new LinkedHashMap<>();
        for (VoceVersioneCategorieJpa esistente : this.voci) {
            esistenti.put(esistente.aDominio().codice(), esistente);
        }
        Set<String> nuoviCodici = new HashSet<>();
        for (VoceCategoriaVersione v : vociDominio) {
            nuoviCodici.add(v.codice());
            VoceVersioneCategorieJpa esistente = esistenti.get(v.codice());
            if (esistente != null) {
                esistente.aggiorna(v);
            } else {
                this.voci.add(new VoceVersioneCategorieJpa(this, v));
            }
        }
        this.voci.removeIf(v -> !nuoviCodici.contains(v.aDominio().codice()));
    }

    UUID id() {
        return id;
    }

    String tracciato() {
        return tracciato;
    }

    StatoVersioneCategorie stato() {
        return stato;
    }

    long versioneRecord() {
        return versioneRecord;
    }

    VersioneCategorie aDominio() {
        List<VoceCategoriaVersione> vociDominio = voci.stream()
                .map(VoceVersioneCategorieJpa::aDominio)
                .toList();
        return new VersioneCategorie(
                id,
                TracciatoMonitoraggio.daCodice(tracciato),
                codiceVersione,
                stato,
                descrizione,
                creataIl,
                pubblicataIl,
                versioneRecord,
                vociDominio);
    }
}
