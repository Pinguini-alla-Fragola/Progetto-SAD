package it.unina.picus.agenti.interno.applicazione;

import java.time.Instant;
import java.util.List;

/** Chiavi di firma dei token degli assistenti, salvate cifrate. */
public interface ArchivioChiaviFirma {

    /** {@return le chiavi salvate, dalla più recente} */
    List<ChiaveSalvata> chiavi();

    /**
     * Salva una chiave nuova.
     *
     * @param chiave chiave cifrata
     */
    void salva(ChiaveSalvata chiave);

    /**
     * Una chiave salvata.
     *
     * @param id identificativo, anche nell'intestazione {@code kid} dei token
     * @param cifrata coppia di chiavi cifrata, in Base64
     * @param creataIl istante della creazione
     */
    record ChiaveSalvata(String id, String cifrata, Instant creataIl) {
    }
}
