package it.unina.picus.monitoraggio.interno.dominio;

import java.util.UUID;

/**
 * Figura professionale che gli operatori dichiarano nella scheda, con le sue ore. L'elenco lo decide il Banco: parte
 * dalle tre del modello del committente e le altre si aggiungono dopo.
 *
 * @param id identificativo, lo stesso finché la figura esiste
 * @param nome nome mostrato nella scheda e nei file, senza spazi ai bordi
 * @param attiva se gli operatori la possono ancora scegliere; una figura disattivata resta nelle schede che la
 *        dichiarano e nei totali
 */
public record FiguraProfessionale(UUID id, String nome, boolean attiva) {}
