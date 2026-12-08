package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Somme delle schede in vigore in un trimestre: per una scheda rettificata conta solo l'ultima versione.
 *
 * @param perTipo schede e somma di ogni voce, per tipo di scheda; un tipo senza schede ha zero
 * @param perTipologia ore e costo degli operatori per figura professionale, solo per le figure con schede
 */
public record TotaliTrimestre(Map<TipoScheda, Somme> perTipo, List<OreTipologia> perTipologia) {

    /**
     * @param perTipo schede e somme per tipo
     * @param perTipologia ore e costo per figura professionale
     */
    public TotaliTrimestre {
        perTipo = Map.copyOf(perTipo);
        perTipologia = List.copyOf(perTipologia);
    }

    /**
     * @param schede numero di schede
     * @param voci somma di ogni voce
     */
    public record Somme(long schede, Map<Voce, Long> voci) {

        /**
         * @param schede numero di schede
         * @param voci somma di ogni voce
         */
        public Somme {
            voci = Map.copyOf(voci);
        }

        /**
         * @param voce voce dell'attività
         * @return la somma della voce, zero se non ci sono schede
         */
        public long di(Voce voce) {
            return voci.getOrDefault(voce, 0L);
        }
    }

    /**
     * @param tipologia figura professionale
     * @param schede schede di operatori con questa figura
     * @param ore ore prestate nel trimestre
     * @param costo somma di ore per costo orario lordo di ogni scheda, in euro arrotondati al centesimo
     */
    public record OreTipologia(TipologiaOperatore tipologia, long schede, BigDecimal ore, BigDecimal costo) {}
}
