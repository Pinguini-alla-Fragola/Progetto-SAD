package it.unina.picus.catalogo.interno.persistenza;

import it.unina.picus.catalogo.api.FasceOpt.DatiFascia;
import it.unina.picus.catalogo.api.FasceOpt.Fascia;
import it.unina.picus.catalogo.api.FasceOpt.Modalita;
import it.unina.picus.catalogo.api.FasceOpt.Ricorrenza;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Fascia di un'offerta OPT nella tabella {@code catalogo_fasce_offerta}. I giorni della cadenza settimanale sono
 * una maschera di bit in ordine ISO: il bit 0 è il lunedì, il bit 6 la domenica.
 */
@Entity
@Table(name = "catalogo_fasce_offerta")
class FasciaJpa {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private UUID optId;
    @Column(nullable = false)
    private long misuraId;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private Ricorrenza ricorrenza;
    @Column(name = "giorni_settimana", nullable = false)
    private short giorniSettimana;
    @Column(nullable = false)
    private LocalTime oraInizio;
    @Column(nullable = false)
    private LocalTime oraFine;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 11)
    private Modalita modalita;
    @Column(nullable = false)
    private LocalDate validaDal;
    private LocalDate validaAl;

    /** Costruttore richiesto da JPA. */
    protected FasciaJpa() {
    }

    private FasciaJpa(UUID optId, long misuraId, DatiFascia dati) {
        this.optId = optId;
        this.misuraId = misuraId;
        aggiorna(dati);
    }

    /**
     * Crea una nuova fascia da salvare.
     *
     * @param optId OPT titolare
     * @param misuraId misura offerta
     * @param dati dati validati
     * @return entità con identificativo ancora da assegnare
     */
    static FasciaJpa nuova(UUID optId, long misuraId, DatiFascia dati) {
        return new FasciaJpa(optId, misuraId, dati);
    }

    /**
     * Indica se la fascia è della OPT per la misura indicata.
     *
     * @param titolare OPT attesa
     * @param misura misura attesa
     * @return vero se OPT e misura coincidono
     */
    boolean appartieneA(UUID titolare, long misura) {
        return optId.equals(titolare) && misuraId == misura;
    }

    /**
     * Sostituisce i dati della fascia lasciando invariati identificativo, OPT e misura.
     *
     * @param dati dati validati
     */
    void aggiorna(DatiFascia dati) {
        this.ricorrenza = dati.ricorrenza();
        this.giorniSettimana = maschera(dati.giorni());
        this.oraInizio = dati.oraInizio();
        this.oraFine = dati.oraFine();
        this.modalita = dati.modalita();
        this.validaDal = dati.dal();
        this.validaAl = dati.al();
    }

    /** {@return fascia del contratto del catalogo} */
    Fascia fascia() {
        return new Fascia(id, misuraId,
                new DatiFascia(ricorrenza, giorni(giorniSettimana), oraInizio, oraFine, modalita, validaDal, validaAl));
    }

    private static short maschera(Set<DayOfWeek> giorni) {
        int maschera = 0;
        for (DayOfWeek giorno : giorni) {
            maschera |= bit(giorno);
        }
        return (short) maschera;
    }

    private static Set<DayOfWeek> giorni(short maschera) {
        return Arrays.stream(DayOfWeek.values()).filter(giorno -> (maschera & bit(giorno)) != 0)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }

    private static int bit(DayOfWeek giorno) {
        return 1 << (giorno.getValue() - 1);
    }
}
