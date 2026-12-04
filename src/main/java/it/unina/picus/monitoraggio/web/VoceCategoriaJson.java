package it.unina.picus.monitoraggio.web;

import it.unina.picus.monitoraggio.interno.dominio.VoceCategoriaVersione;

import java.util.List;

/**
 * Voce di una versione di categorie come la ricevono le pagine del Banco e il modulo della scheda.
 *
 * @param codice codice della voce
 * @param descrizione descrizione mostrata
 * @param definizione definizione operativa
 * @param ordine posizione nell'elenco
 */
record VoceCategoriaJson(String codice, String descrizione, String definizione, int ordine) {

    /** {@return le voci nello stesso ordine} */
    static List<VoceCategoriaJson> di(List<VoceCategoriaVersione> voci) {
        return voci.stream()
                .map(v -> new VoceCategoriaJson(v.codice(), v.descrizione(), v.definizione(), v.ordine()))
                .toList();
    }
}
