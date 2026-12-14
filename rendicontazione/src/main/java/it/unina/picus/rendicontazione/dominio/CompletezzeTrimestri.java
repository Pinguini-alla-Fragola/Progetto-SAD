package it.unina.picus.rendicontazione.dominio;

import java.util.List;
import java.util.Optional;

/** Completezza registrata dei trimestri, una riga per trimestre verificato. */
public interface CompletezzeTrimestri {

    /**
     * Blocca la riga del trimestre fino al termine della transazione, creandola se manca: due verifiche dello stesso
     * trimestre si susseguono e un invio concorrente attende la verifica in corso.
     *
     * @param trimestre trimestre da verificare
     * @return la completezza registrata, o quella iniziale se il trimestre non era mai stato verificato
     */
    Completezza blocca(Trimestre trimestre);

    /**
     * Salva la completezza di un trimestre già bloccato con {@link #blocca}.
     *
     * @param completezza completezza da registrare
     */
    void salva(Completezza completezza);

    /**
     * @param trimestre trimestre cercato
     * @return la completezza registrata, se il trimestre è stato verificato
     */
    Optional<Completezza> di(Trimestre trimestre);

    /** {@return i trimestri registrati, dal più recente} */
    List<Trimestre> registrati();

    /** {@return i trimestri in attesa di verifica, dal più recente} */
    List<Trimestre> inAttesa();
}
