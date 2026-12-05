package it.unina.picus.richieste.interno.dominio;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.DatoPersonale;
import it.unina.picus.richieste.interno.dominio.FrammentoDescrizione.Testo;

/**
 * Descrizione da salvare al posto di quella scritta dalla OPT (#257): i dati personali diventano segnaposto numerati
 * per categoria nell'ordine in cui compaiono, lo stesso valore riceve sempre lo stesso numero e il testo intorno resta
 * invariato. Il testo lasciato in chiaro dal riconoscimento passa anche dai controlli di {@link DatiDellaCarta} e di
 * {@link FormatiIdentificativi}.
 */
public final class DescrizioneOscurata {

    private DescrizioneOscurata() {
    }

    /**
     * Compone la descrizione oscurata.
     *
     * @param frammenti descrizione scomposta dal riconoscimento dei dati personali
     * @return descrizione con i segnaposto, per esempio {@code La misura serve a [Persona 1] per il trasporto}
     */
    public static String componi(List<? extends FrammentoDescrizione> frammenti) {
        var segnaposti = new Segnaposti();
        var descrizione = new StringBuilder();
        DatiDellaCarta.scomponi(conTestiUniti(frammenti)).stream()
                .flatMap(DescrizioneOscurata::conControlliSuiFormati)
                .forEach(frammento -> descrizione.append(switch (frammento) {
                    case Testo testo -> testo.valore();
                    case DatoPersonale dato -> segnaposti.di(dato);
                }));
        return descrizione.toString();
    }

    /**
     * Controlla che una scomposizione conservi il testo originale: le parti di testo compaiono nell'ordine, senza
     * buchi tra due parti consecutive, e ogni dato personale copre almeno un carattere. Una scomposizione che non lo
     * rispetta non viene da un riconoscimento affidabile e non va salvata.
     *
     * @param originale descrizione scritta dalla OPT
     * @param frammenti scomposizione da controllare
     * @return {@code true} se la scomposizione è coerente con il testo
     */
    public static boolean conservaIlTesto(String originale, List<? extends FrammentoDescrizione> frammenti) {
        var copertura = new Copertura(originale);
        for (FrammentoDescrizione frammento : frammenti) {
            if (!copertura.avanza(frammento)) {
                return false;
            }
        }
        return copertura.completa();
    }

    /** Unisce le parti di testo consecutive, così un controllo vede il nome di un dato e il valore che lo segue. */
    private static List<FrammentoDescrizione> conTestiUniti(List<? extends FrammentoDescrizione> frammenti) {
        List<FrammentoDescrizione> uniti = new ArrayList<>(frammenti.size());
        for (FrammentoDescrizione frammento : frammenti) {
            if (frammento instanceof Testo testo && !uniti.isEmpty() && uniti.getLast() instanceof Testo prima) {
                uniti.set(uniti.size() - 1, new Testo(prima.valore() + testo.valore()));
            } else {
                uniti.add(frammento);
            }
        }
        return uniti;
    }

    private static Stream<FrammentoDescrizione> conControlliSuiFormati(FrammentoDescrizione frammento) {
        return frammento instanceof Testo testo
                ? FormatiIdentificativi.scomponi(testo.valore()).stream()
                : Stream.of(frammento);
    }

    /** Numera i valori distinti di ogni categoria nell'ordine in cui compaiono. */
    private static final class Segnaposti {
        private final Map<CategoriaDatoPersonale, Map<String, Integer>> numeri =
                new EnumMap<>(CategoriaDatoPersonale.class);

        String di(DatoPersonale dato) {
            Map<String, Integer> categoria = numeri.computeIfAbsent(dato.categoria(), nuova -> new HashMap<>());
            int numero = categoria.computeIfAbsent(dato.riferimento(), nuovo -> categoria.size() + 1);
            return dato.categoria().segnaposto(numero);
        }
    }

    /**
     * Scorre il testo originale seguendo i frammenti. Le parti di testo consecutive formano un unico tratto
     * letterale; i dati tra due tratti coprono almeno un carattere ciascuno. Un tratto in mezzo si colloca alla prima
     * occorrenza utile, che lascia più spazio al resto; l'ultimo tratto deve chiudere il testo, anche se compare già
     * dentro un dato (per esempio il punto finale dopo un indirizzo email).
     */
    private static final class Copertura {
        private final String originale;
        private final StringBuilder tratto = new StringBuilder();
        private int cursore;
        private int datiPrima;

        Copertura(String originale) {
            this.originale = originale;
        }

        boolean avanza(FrammentoDescrizione frammento) {
            return switch (frammento) {
                case Testo testo -> {
                    tratto.append(testo.valore());
                    yield true;
                }
                case DatoPersonale _ -> {
                    boolean collocato = tratto.isEmpty() || colloca(inMezzo());
                    datiPrima++;
                    yield collocato;
                }
            };
        }

        boolean completa() {
            int posizione = datiPrima == 0 ? cursore : originale.length() - tratto.length();
            return colloca(posizione) && cursore == originale.length();
        }

        private int inMezzo() {
            return datiPrima == 0 ? cursore : originale.indexOf(tratto.toString(), cursore + datiPrima);
        }

        private boolean colloca(int posizione) {
            if (posizione < cursore + datiPrima || !originale.startsWith(tratto.toString(), posizione)) {
                return false;
            }
            cursore = posizione + tratto.length();
            datiPrima = 0;
            tratto.setLength(0);
            return true;
        }
    }
}
