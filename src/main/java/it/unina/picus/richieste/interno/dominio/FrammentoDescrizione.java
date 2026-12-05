package it.unina.picus.richieste.interno.dominio;

import java.util.Objects;

/**
 * Parte di una descrizione scomposta dal riconoscimento dei dati personali: testo da conservare così com'è, oppure un
 * dato personale da sostituire con un segnaposto. Il testo resta solo in memoria: {@code toString} non lo riporta mai,
 * così un frammento finito per errore in un log non espone la descrizione.
 */
public sealed interface FrammentoDescrizione {

    /**
     * Testo senza dati personali, conservato invariato.
     *
     * @param valore testo, non {@code null}
     */
    record Testo(String valore) implements FrammentoDescrizione {

        /**
         * Crea il frammento.
         *
         * @param valore testo, non {@code null}
         */
        public Testo {
            Objects.requireNonNull(valore, "valore");
        }

        @Override
        public String toString() {
            return "Testo[" + valore.length() + " caratteri]";
        }
    }

    /**
     * Dato personale da sostituire. Due dati con lo stesso riferimento sono lo stesso valore e ricevono lo stesso
     * segnaposto.
     *
     * @param categoria categoria del segnaposto
     * @param riferimento identità del valore nella descrizione, non {@code null}
     */
    record DatoPersonale(CategoriaDatoPersonale categoria, String riferimento) implements FrammentoDescrizione {

        /**
         * Crea il frammento.
         *
         * @param categoria categoria del segnaposto
         * @param riferimento identità del valore nella descrizione, non {@code null}
         */
        public DatoPersonale {
            Objects.requireNonNull(categoria, "categoria");
            Objects.requireNonNull(riferimento, "riferimento");
        }

        @Override
        public String toString() {
            return "DatoPersonale[" + categoria + "]";
        }
    }
}
