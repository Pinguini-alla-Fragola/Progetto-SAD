package it.unina.picus.monitoraggio.interno.persistenza;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Riga unica con la revisione dell'elenco delle figure professionali (V89). Si blocca in lettura mentre una scheda si
 * salva e in scrittura mentre il Banco cambia l'elenco; la revisione cresce a ogni salvataggio del Banco.
 */
@Entity
@Table(name = "monitoraggio_elenco_figure")
class ElencoFigureJpa {

    /** Identificativo della sola riga. */
    static final short UNICO = 1;

    @Id
    private short id;
    @Column(name = "versione_record", nullable = false)
    private long versioneRecord;

    /** Costruttore riservato a JPA. */
    protected ElencoFigureJpa() {
    }

    long revisione() {
        return versioneRecord;
    }

    /** Segna un salvataggio dell'elenco: chi l'ha letto prima riceverà un conflitto. */
    void avanza() {
        versioneRecord++;
    }
}
