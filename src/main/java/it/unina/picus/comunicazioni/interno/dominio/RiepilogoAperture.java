package it.unina.picus.comunicazioni.interno.dominio;

import java.time.LocalDate;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Riepilogo di un gruppo per il Banco, aggiornato a ogni lettura. I numeri vengono solo dalle campagne che hanno
 * raggiunto la soglia di email misurate; un gruppo senza campagne di quel tipo non ne mostra, neppure come zero.
 *
 * @param mese primo giorno del mese d'invio, ora di Roma
 * @param genere comunicazione o promemoria, solleciti compresi
 * @param stato disponibile o dati insufficienti
 * @param invii email misurate delle campagne sopra la soglia, solo se disponibile
 * @param aperture caricamenti dell'immagine di quelle campagne, anche ripetuti, solo se disponibile
 */
public record RiepilogoAperture(LocalDate mese, GenereComunicazione genere, Stato stato, OptionalInt invii,
        OptionalInt aperture) {

    public RiepilogoAperture {
        Objects.requireNonNull(mese, "mese");
        Objects.requireNonNull(genere, "genere");
        Objects.requireNonNull(stato, "stato");
        if ((stato == Stato.DISPONIBILE) != (invii.isPresent() && aperture.isPresent())) {
            throw new IllegalArgumentException("I numeri ci sono solo nel riepilogo disponibile");
        }
    }

    /**
     * Riepilogo di un gruppo.
     *
     * @param conteggi totali salvati del gruppo
     * @return il riepilogo da mostrare, senza numeri se nessuna campagna del gruppo ha raggiunto la soglia
     */
    public static RiepilogoAperture di(ConteggiAperture conteggi) {
        GruppoAperture gruppo = conteggi.gruppo();
        if (!conteggi.sufficienti()) {
            return new RiepilogoAperture(gruppo.mese(), gruppo.genere(), Stato.DATI_INSUFFICIENTI,
                    OptionalInt.empty(), OptionalInt.empty());
        }
        return new RiepilogoAperture(gruppo.mese(), gruppo.genere(), Stato.DISPONIBILE,
                OptionalInt.of(conteggi.invii()), OptionalInt.of(conteggi.aperture()));
    }

    /** Stato del riepilogo di un gruppo. */
    public enum Stato {
        /** Nessuna campagna del gruppo ha raggiunto la soglia di email misurate: i numeri restano nascosti. */
        DATI_INSUFFICIENTI,
        /** Numeri delle campagne sopra la soglia, anche zero aperture; possono crescere a ogni lettura. */
        DISPONIBILE
    }

    /**
     * Totali salvati di un gruppo, delle sole campagne sopra la soglia.
     *
     * @param gruppo mese e genere
     * @param invii email misurate
     * @param aperture caricamenti dell'immagine, anche ripetuti
     * @param sufficienti vero se almeno una campagna del gruppo ha raggiunto la soglia
     */
    public record ConteggiAperture(GruppoAperture gruppo, int invii, int aperture, boolean sufficienti) {}
}
