package it.unina.picus.comunicazioni.interno.dominio;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.OptionalInt;

/**
 * Riepilogo di un gruppo per il Banco. I conteggi ci sono solo quando il riepilogo è definitivo: un mese in corso e un
 * gruppo sotto la soglia non ne mostrano, neppure come totali.
 *
 * @param mese primo giorno del mese d'invio, ora di Roma
 * @param genere comunicazione o promemoria, solleciti compresi
 * @param stato in corso, dati insufficienti o definitivo
 * @param definitivoDal istante da cui il mese è chiuso, più la finestra dell'ultimo invio
 * @param invii invii riusciti con l'immagine, solo se definitivo
 * @param aperture invii con almeno un caricamento valido, solo se definitivo
 */
public record RiepilogoAperture(LocalDate mese, GenereComunicazione genere, Stato stato, Instant definitivoDal,
        OptionalInt invii, OptionalInt aperture) {

    public RiepilogoAperture {
        Objects.requireNonNull(mese, "mese");
        Objects.requireNonNull(genere, "genere");
        Objects.requireNonNull(stato, "stato");
        Objects.requireNonNull(definitivoDal, "definitivoDal");
        if ((stato == Stato.DEFINITIVO) != (invii.isPresent() && aperture.isPresent())) {
            throw new IllegalArgumentException("I conteggi ci sono solo nel riepilogo definitivo");
        }
    }

    /**
     * Riepilogo di un gruppo a un certo istante.
     *
     * @param conteggi conteggi salvati del gruppo
     * @param ora istante della consultazione
     * @return il riepilogo da mostrare, senza conteggi se il mese non è chiuso o il gruppo è sotto la soglia
     */
    public static RiepilogoAperture di(ConteggiAperture conteggi, Instant ora) {
        GruppoAperture gruppo = conteggi.gruppo();
        Instant definitivo = RegoleAperture.definitivoDal(gruppo.mese());
        if (ora.isBefore(definitivo)) {
            return new RiepilogoAperture(gruppo.mese(), gruppo.genere(), Stato.IN_CORSO, definitivo,
                    OptionalInt.empty(), OptionalInt.empty());
        }
        if (!conteggi.destinatariSufficienti()) {
            return new RiepilogoAperture(gruppo.mese(), gruppo.genere(), Stato.DATI_INSUFFICIENTI, definitivo,
                    OptionalInt.empty(), OptionalInt.empty());
        }
        return new RiepilogoAperture(gruppo.mese(), gruppo.genere(), Stato.DEFINITIVO, definitivo,
                OptionalInt.of(conteggi.invii()), OptionalInt.of(conteggi.aperture()));
    }

    /** Stato del riepilogo di un gruppo. */
    public enum Stato {
        /** Il mese non è chiuso o non sono passate le 168 ore dopo la chiusura: i conteggi possono ancora cambiare. */
        IN_CORSO,
        /** Sotto la soglia di account destinatari distinti: i conteggi restano nascosti. */
        DATI_INSUFFICIENTI,
        /** Conteggi definitivi, anche zero aperture. */
        DEFINITIVO
    }

    /**
     * Conteggi salvati di un gruppo.
     *
     * @param gruppo mese e genere
     * @param invii invii riusciti con l'immagine
     * @param aperture invii con almeno un caricamento valido
     * @param destinatariSufficienti vero se il gruppo ha raggiunto la soglia di account distinti
     */
    public record ConteggiAperture(GruppoAperture gruppo, int invii, int aperture, boolean destinatariSufficienti) {}
}
