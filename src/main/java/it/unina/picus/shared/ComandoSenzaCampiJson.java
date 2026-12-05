package it.unina.picus.shared;

/**
 * Corpo facoltativo dei comandi che non prevedono dati, per esempio una disattivazione o una presa in carico:
 * si accetta solo l'assenza del corpo o un oggetto JSON vuoto.
 */
@JsonRigoroso(campo = "comando", messaggio = "Questo comando non prevede campi aggiuntivi")
public record ComandoSenzaCampiJson() {
}
