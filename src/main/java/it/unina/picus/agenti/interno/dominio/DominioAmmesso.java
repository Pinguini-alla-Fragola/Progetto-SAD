package it.unina.picus.agenti.interno.dominio;

import java.time.Instant;

/**
 * Dominio da cui il Banco accetta i client degli assistenti.
 *
 * @param host dominio normalizzato
 * @param aggiuntoIl istante in cui il Banco l'ha aggiunto
 */
public record DominioAmmesso(String host, Instant aggiuntoIl) {}
