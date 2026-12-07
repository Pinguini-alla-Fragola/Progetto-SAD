package it.unina.picus.monitoraggio.interno.persistenza;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Unica riga delle regole sulle rettifiche delle schede degli operatori, inserita da V60. */
@Entity
@Table(name = "monitoraggio_rettifiche_schede")
public class RegoleRettificaSchedeJpa extends FinestraRettificaJpa {

    /** Identificativo dell'unica riga, imposto dal vincolo di V60. */
    public static final short ID_UNICO = 1;

    @Id
    @Column(name = "id")
    private Short id;

    /** Costruttore riservato a JPA. */
    protected RegoleRettificaSchedeJpa() {}
}
