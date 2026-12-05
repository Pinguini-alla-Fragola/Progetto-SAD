package it.unina.picus.monitoraggio.interno.dominio;

/** Limiti dei campi della scheda personale, gli stessi delle colonne di {@code monitoraggio_schede_operatore} (V23). */
public final class LimitiScheda {

    /** Caratteri massimi dei campi di testo: le colonne {@code varchar(255)}. */
    public static final int MAX_TESTO = 255;
    /** Cifre totali di ore e costo orario: le colonne {@code numeric(19, 6)}. */
    public static final int PRECISIONE = 19;
    /** Cifre decimali di ore e costo orario: la scala di {@code numeric(19, 6)} e il massimo dei check {@code scala_*}. */
    public static final int CIFRE_DECIMALI = 6;
    /** Cifre intere di ore e costo orario che {@code numeric(19, 6)} conserva. */
    public static final int CIFRE_INTERE = PRECISIONE - CIFRE_DECIMALI;
    /** Scala minima conservata: il minimo dei check {@code scala_ore} e {@code scala_costo_orario_lordo}. */
    public static final int SCALA_MINIMA = -12;

    private LimitiScheda() {
    }
}
