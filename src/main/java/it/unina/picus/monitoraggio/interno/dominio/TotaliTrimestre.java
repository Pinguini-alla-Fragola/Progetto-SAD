package it.unina.picus.monitoraggio.interno.dominio;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Somme delle schede in vigore in un trimestre: per una scheda rettificata conta solo l'ultima versione. Le somme sono
 * sempre complete, con zero dove non ci sono schede, così chi le mostra o le scrive non deve completarle.
 *
 * @param perTipo schede e somma di ogni voce, per ogni tipo di scheda
 * @param perFigura ore e costo degli operatori per figura professionale, nell'ordine dell'elenco del Banco: le figure
 *        attive, anche senza schede, e quelle disattivate che una scheda del trimestre dichiara
 */
public record TotaliTrimestre(Map<TipoScheda, Somme> perTipo, List<TotaleFigura> perFigura) {

    /**
     * @param perTipo schede e somme per tipo
     * @param perFigura ore e costo per figura professionale, già in ordine
     */
    public TotaliTrimestre {
        Map<TipoScheda, Somme> tipi = new EnumMap<>(TipoScheda.class);
        for (TipoScheda tipo : TipoScheda.values()) {
            tipi.put(tipo, perTipo.getOrDefault(tipo, Somme.NESSUNA));
        }
        perTipo = Collections.unmodifiableMap(tipi);
        perFigura = List.copyOf(perFigura);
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

    /**
     * Schede, ore e costo di tutte le figure professionali insieme. Una scheda che dichiara due figure conta in
     * entrambe le righe ma una volta sola qui: ogni scheda di un operatore dichiara almeno una figura, quindi le schede
     * sono quelle degli operatori.
     *
     * @return le somme di tutte le figure
     */
    public Complessive complessive() {
        BigDecimal ore = BigDecimal.ZERO;
        BigDecimal costo = BigDecimal.ZERO;
        for (TotaleFigura riga : perFigura) {
            ore = ore.add(riga.ore());
            costo = costo.add(riga.costo());
        }
        return new Complessive(perTipo.get(TipoScheda.OPERATORE).schede(), ore, costo);
    }

    /**
     * @param figura identificativo della figura professionale
     * @param nome nome della figura com'è oggi nell'elenco del Banco
     * @param schede schede di operatori che dichiarano questa figura
     * @param ore ore prestate nel trimestre in questa figura
     * @param costo somma di ore per costo orario lordo di ogni scheda, in euro arrotondati al centesimo
     */
    public record TotaleFigura(UUID figura, String nome, long schede, BigDecimal ore, BigDecimal costo) {

        /**
         * @param figura figura professionale senza schede nel trimestre
         * @return la figura con ore e costo a zero
         */
        public static TotaleFigura nessuna(FiguraProfessionale figura) {
            return new TotaleFigura(figura.id(), figura.nome(), 0, BigDecimal.ZERO, BigDecimal.ZERO);
        }
    }

    /**
     * Somma di tutte le figure professionali.
     *
     * @param schede schede degli operatori, ognuna contata una volta
     * @param ore ore prestate nel trimestre
     * @param costo costo lordo in euro
     */
    public record Complessive(long schede, BigDecimal ore, BigDecimal costo) {}
}
