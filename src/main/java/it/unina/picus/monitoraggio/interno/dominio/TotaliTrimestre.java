package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Somme delle schede in vigore in un trimestre: per una scheda rettificata conta solo l'ultima versione. Le somme sono
 * sempre complete, con zero dove non ci sono schede, così chi le mostra o le scrive non deve completarle.
 *
 * @param perTipo schede e somma di ogni voce, per ogni tipo di scheda
 * @param perTipologia ore e costo degli operatori per ogni figura professionale, nell'ordine delle figure
 */
public record TotaliTrimestre(Map<TipoScheda, Somme> perTipo, List<OreTipologia> perTipologia) {

    /**
     * @param perTipo schede e somme per tipo
     * @param perTipologia ore e costo per figura professionale
     */
    public TotaliTrimestre {
        Map<TipoScheda, Somme> tipi = new EnumMap<>(TipoScheda.class);
        for (TipoScheda tipo : TipoScheda.values()) {
            tipi.put(tipo, perTipo.getOrDefault(tipo, Somme.NESSUNA));
        }
        perTipo = Collections.unmodifiableMap(tipi);
        Map<TipologiaOperatore, OreTipologia> lette = perTipologia.stream()
                .collect(Collectors.toMap(OreTipologia::tipologia, Function.identity()));
        perTipologia = Arrays.stream(TipologiaOperatore.values())
                .map(tipologia -> lette.getOrDefault(tipologia, OreTipologia.nessuna(tipologia)))
                .toList();
    }

    /**
     * @param schede numero di schede
     * @param voci somma di ogni voce, nell'ordine delle voci
     */
    public record Somme(long schede, Map<Voce, Long> voci) {

        /** Nessuna scheda: ogni voce vale zero. */
        public static final Somme NESSUNA = new Somme(0, Map.of());

        /**
         * @param schede numero di schede
         * @param voci somma delle voci; una voce assente vale zero
         */
        public Somme {
            Map<Voce, Long> complete = new EnumMap<>(Voce.class);
            for (Voce voce : Voce.values()) {
                complete.put(voce, voci.getOrDefault(voce, 0L));
            }
            voci = Collections.unmodifiableMap(complete);
        }

        /**
         * @param voce voce dell'attività
         * @return la somma della voce, zero se non ci sono schede
         */
        public long di(Voce voce) {
            return voci.get(voce);
        }

        /** {@return i destinatari finali, donne più uomini, come il totale del modello del committente} */
        public long destinatari() {
            return di(Voce.DONNE) + di(Voce.UOMINI);
        }
    }

    /** {@return schede, ore e costo di tutte le figure professionali insieme} */
    public OreTipologia.Complessive complessive() {
        long schede = 0;
        BigDecimal ore = BigDecimal.ZERO;
        BigDecimal costo = BigDecimal.ZERO;
        for (OreTipologia riga : perTipologia) {
            schede += riga.schede();
            ore = ore.add(riga.ore());
            costo = costo.add(riga.costo());
        }
        return new OreTipologia.Complessive(schede, ore, costo);
    }

    /**
     * @param tipologia figura professionale
     * @param schede schede di operatori con questa figura
     * @param ore ore prestate nel trimestre
     * @param costo somma di ore per costo orario lordo di ogni scheda, in euro arrotondati al centesimo
     */
    public record OreTipologia(TipologiaOperatore tipologia, long schede, BigDecimal ore, BigDecimal costo) {

        /**
         * @param tipologia figura professionale
         * @return la figura senza schede, con ore e costo a zero
         */
        public static OreTipologia nessuna(TipologiaOperatore tipologia) {
            return new OreTipologia(tipologia, 0, BigDecimal.ZERO, BigDecimal.ZERO);
        }

        /**
         * Somma di tutte le figure professionali.
         *
         * @param schede schede degli operatori
         * @param ore ore prestate nel trimestre
         * @param costo costo lordo in euro
         */
        public record Complessive(long schede, BigDecimal ore, BigDecimal costo) {}
    }
}
