package it.unina.picus.utenze.interno.dominio;

import java.util.Arrays;
import java.util.Optional;

import it.unina.picus.utenze.api.UtenzeApi.TipoErogatore;

/**
 * Le due tipologie di Operatore che il Banco può creare: il sottoinsieme di {@link TipoErogatore} valido per un
 * Operatore, che si salva e si pubblica sempre come {@link TipoErogatore}.
 */
public enum TipologiaOperatore {
    INTERNO_BANCO(TipoErogatore.INTERNO_BANCO),
    ESTERNO_PAGATO_BANCO(TipoErogatore.ESTERNO_PAGATO_BANCO);

    private final TipoErogatore tipo;

    TipologiaOperatore(TipoErogatore tipo) {
        this.tipo = tipo;
    }

    /**
     * @param valore testo ricevuto dal modulo
     * @return la tipologia corrispondente, oppure vuoto se il testo non è nel catalogo
     */
    public static Optional<TipologiaOperatore> da(String valore) {
        return Arrays.stream(values()).filter(tipologia -> tipologia.name().equals(valore)).findFirst();
    }

    /** {@return tipo di erogatore con cui l'Operatore si salva e si pubblica} */
    public TipoErogatore tipo() {
        return tipo;
    }

    /** Il Centro PICUS è composto solo da operatori interni del Banco. */
    public boolean consenteCentroPicus() {
        return this == INTERNO_BANCO;
    }
}
