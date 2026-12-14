package it.unina.picus.agenti.interno.dominio;

import java.time.Instant;

/**
 * Assistente ammesso dal Banco, riconosciuto dal dominio del documento che lo descrive.
 *
 * @param host dominio normalizzato
 * @param nome nome da mostrare, preso dal documento del client; {@code null} se il Banco ha scritto solo il sito
 * @param attivo se i suoi assistenti si collegano e ricevono risposte; spento li ferma senza scollegarli
 * @param aggiuntoIl istante in cui il Banco l'ha ammesso
 */
public record DominioAmmesso(String host, String nome, boolean attivo, Instant aggiuntoIl) {

    /** {@return il nome da mostrare: quello del documento, altrimenti il dominio} */
    public String nomeVisibile() {
        return nome == null || nome.isBlank() ? host : nome;
    }
}
