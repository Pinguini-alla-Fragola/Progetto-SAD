package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Una figura professionale dichiarata nella scheda di un operatore, con le ore prestate in quella figura.
 *
 * @param figura identificativo della figura
 * @param nome nome della figura com'è oggi nell'elenco del Banco
 * @param ore ore del trimestre in questa figura, con due decimali
 */
public record OreFigura(UUID figura, String nome, BigDecimal ore) {}
