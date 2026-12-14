package it.unina.picus.shared;

import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Limite in byte del corpo di alcune richieste, dichiarato da un modulo quando le sue richieste ne vogliono uno
 * diverso da quello comune (vedi {@code LimiteCorpoRichiesteFilter}). Vale il primo limite che corrisponde.
 *
 * @param richieste richieste a cui si applica
 * @param massimoByte byte ammessi nel corpo
 */
public record LimiteCorpo(RequestMatcher richieste, int massimoByte) {
}
