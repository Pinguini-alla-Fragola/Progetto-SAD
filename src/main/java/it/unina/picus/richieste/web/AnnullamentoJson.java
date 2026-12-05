package it.unina.picus.richieste.web;

import it.unina.picus.shared.FormatoJson;
import it.unina.picus.shared.JsonRigoroso;

/**
 * Corpo facoltativo dell'annullamento.
 *
 * @param motivo motivo testuale, facoltativo
 */
@JsonRigoroso(campo = "comando", messaggio = "Indica soltanto il campo motivo")
record AnnullamentoJson(@FormatoJson("Il motivo deve essere un testo") String motivo) {
}
