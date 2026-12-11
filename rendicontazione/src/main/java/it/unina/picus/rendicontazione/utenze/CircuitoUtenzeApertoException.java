package it.unina.picus.rendicontazione.utenze;

import it.unina.picus.rendicontazione.dominio.UtenzeNonDisponibiliException;

/** Il circuito verso Utenze è aperto: la chiamata non parte e ripeterla subito non serve. */
final class CircuitoUtenzeApertoException extends UtenzeNonDisponibiliException {

    private static final long serialVersionUID = 1L;

    CircuitoUtenzeApertoException(Throwable causa) {
        super("Circuito verso Utenze aperto", causa);
    }
}
