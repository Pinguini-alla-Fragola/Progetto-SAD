package it.unina.picus.monitoraggio.interno.dominio;

import java.util.Objects;

import it.unina.picus.monitoraggio.api.DatiMonitoraggioNonValidiException;

/**
 * Singola voce di una versione di categorie del monitoraggio (#41, #181).
 *
 * @param codice codice sintatticamente valido della voce
 * @param descrizione etichetta leggibile esposta nei moduli e nei riepiloghi
 * @param definizione definizione operativa validata dal Banco prima della pubblicazione
 * @param ordine posizione ordinata nel modulo (non negativa)
 */
public record VoceCategoriaVersione(
        String codice,
        String descrizione,
        String definizione,
        int ordine) {

    public VoceCategoriaVersione {
        if (!CodiceMonitoraggio.valido(codice)) {
            throw new DatiMonitoraggioNonValidiException("Codice categoria non valido");
        }
        Objects.requireNonNull(descrizione, "descrizione");
        descrizione = descrizione.trim();
        if (descrizione.isEmpty() || descrizione.length() > LimitiCategorie.MAX_DESCRIZIONE) {
            throw new DatiMonitoraggioNonValidiException("Descrizione della categoria non valida");
        }
        Objects.requireNonNull(definizione, "definizione");
        definizione = definizione.trim();
        if (definizione.isEmpty() || definizione.length() > LimitiCategorie.MAX_DEFINIZIONE) {
            throw new DatiMonitoraggioNonValidiException("Definizione della categoria non valida");
        }
        if (ordine < 0) {
            throw new DatiMonitoraggioNonValidiException("Ordine della categoria non negativo richiesto");
        }
    }
}
